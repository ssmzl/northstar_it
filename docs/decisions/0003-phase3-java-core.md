# ADR-0003：Phase 3 Java 核心业务实现

> 状态：Accepted
> 日期：2026-12-06
> 关联：`docs/requirements.md`、`docs/architecture.md`、`docs/api-contracts.md`、`.trae/specs/implement-phase3-java-core/`

## 1. 范围

本阶段实现 Java 服务的业务主体，使工单流程可在没有 Python 服务的条件下独立运行：

- 认证与 RBAC：JWT 登录、刷新、注销、改密、`/auth/me`。
- 组织与权限：用户、部门、角色、权限树、系统配置。
- 工单：创建、列表、详情、编辑、分派、领取、受理、提交解决、确认、退回重开、驳回、关闭、撤销。
- 工单评论（含内部评论隔离）、只追加操作历史。
- 站内通知与 RabbitMQ 异步链路（含消费幂等、重试、死信）。
- 审计日志、工作台摘要与服务分析聚合。
- Flyway V2 种子数据：权限点、内置角色、演示账号、SLA 策略、系统配置。

不在本阶段：附件上传下载、知识库、AI 分析与会话、Agent 工作流、Python 内部 API、SSE。

## 2. 关键决策

| 决策 | 理由 | 代价 |
| --- | --- | --- |
| JWT 只承载用户标识与令牌类型，不写权限 | 角色/权限变更后无需等待令牌过期；权限每次请求从服务端加载 | 每次请求需要读取权限快照，依赖 Redis 与数据库 |
| 权限快照缓存在 Redis（30 分钟）+ 事务提交后失效 | 减少重复 join 查询；避免「删缓存 → 提交」窗口内读到旧权限 | 缓存异常时需保证回源；变更路径必须调用失效方法 |
| 数据范围在 Service 层拼装查询条件 | 前端传入的 `applicantId`、`departmentId` 只能收窄，不能扩大范围 | 每条工单查询都要显式使用 `TicketDataScopeResolver` |
| 工单状态只经 `TicketStateMachine` 与统一流转方法修改 | 非法流转与并发冲突可集中处理，历史与事件不会遗漏 | 动作接口不提供通用 `status` 更新入口 |
| 乐观锁使用 `id + status + version` 条件更新 | 与状态机条件天然一致，冲突直接返回 `40901` | 前端需刷新后重试 |
| 历史表只追加，操作人名称存快照 | 用户改名或离职后历史仍可读 | 历史表增长快，依赖 `(ticket_id, id)` 索引 |
| 事件在事务提交后发送（`afterCommit`） | 避免消费者读到未提交数据 | 单机无 Outbox，极端情况下可能丢失消息（记录日志，Phase 6 评估） |
| 消费幂等使用 `sys_mq_consume_log(message_id, consumer_group)` | 数据库唯一约束即可保证重复投递不重复执行业务 | 消费逻辑需在失败时标记 `FAILED`，否则会被误判为重复 |
| 名单类数据（SLA、配置、权限）走数据库并缓存 | 管理员可运行时调整，无需改代码 | 增加缓存失效路径 |
| 演示账号放在 Flyway V2 并由 README 标注 | 本地开箱可用，测试与演示可复现 | 仅在空库执行一次；生产必须删除或改密 |
| 定时任务使用 Spring `@Scheduled` 固定延迟 | 单实例部署，状态条件驱动即可保证幂等 | 多实例部署需补分布式锁 |

## 3. 与 API 契约的差异

- 统一响应在 `code / message / data / traceId` 基础上增加 `timestamp`（与契约 1.3 一致）。
- `/api/v1/auth/login` 的禁用账号返回 `42201`，不区分账号不存在与密码错误（`40101`）。
- `/api/v1/tickets/{id}/reopen` 同时接受 `PENDING_CONFIRM`（用户退回处理），其余终态受「7 天内、最多 3 次」约束。
- `allowedActions` 当前返回 `ASSIGN / CLAIM / START / RESOLVE / CONFIRM / REOPEN / REJECT / CLOSE / CANCEL / EDIT / COMMENT`；附件与 AI 相关动作在后续阶段加入。
- 新增 `GET /api/v1/system/roles/options`（启用角色下拉）。
- 评论通知在评论接口内同步写站内通知（契约事件清单未包含评论事件）；工单创建/分派/状态变更仍走 MQ。
- `/api/v1/analytics/*` 的 AI 指标返回真实查询结果（当前为 0），不填充演示值。

## 4. 验证记录

验证环境：Windows + Docker（MySQL 8.0.46、Redis 7.4.12、RabbitMQ 4.3.5、Qdrant v1.20.2），Java 17，Spring Boot 3.5.16。

| 项目 | 结果 |
| --- | --- |
| `mvn test` | 24 个用例通过 |
| Flyway | V1、V2 顺序执行成功，二次启动无重复迁移 |
| 端到端 | 登录 → 组织管理 → 工单全生命周期 → 通知 → 审计 → 统计全部通过（curl 脚本，见下） |
| 权限 | 员工访问管理接口 403；非处理人查看工单 403；角色变更后权限快照立即变化 |
| 并发/状态 | 非法流转 409；错误 `expectedVersion` 409；重开超限 422 |
| MQ | 重复 `messageId` 只产生 1 条通知；失败消息进入 `northstar.dlx`，消费日志 `DEAD` |
| 定时任务 | 加速调度下自动确认、自动归档、SLA 预警均按预期写入 SYSTEM 历史与通知 |
| 审计 | 成功与失败操作均有记录，未记录密码或令牌 |

验证脚本为临时 PowerShell 脚本（未提交仓库），关键断言与输出已在本 ADR 与 README 中如实记录。

## 5. 后续演进

1. Phase 4：文档解析与 RAG、AI 建议写回、内部 API 令牌校验、事件触发 AI 分类。
2. Phase 5：前端接入真实接口，补齐附件上传下载。
3. Phase 6：死信管理端重放、Outbox 评估、MySQL 8.0 真机验证、Compose 应用容器。
