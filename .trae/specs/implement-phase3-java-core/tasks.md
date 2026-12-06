# Tasks

- [ ] Task 1: 建立基础设施与横切能力（依赖、统一响应、MyBatis-Plus、安全骨架）
  - [ ] SubTask 1.1: `pom.xml` 增加 `spring-boot-starter-security`、`spring-boot-starter-aop`、`jjwt-api / jjwt-impl / jjwt-jackson`（0.12.x）
  - [ ] SubTask 1.2: `Result` 增加 `timestamp` 字段；新增 `common/api/PageResult.java`；同步调整 `ResultTest` / `HealthControllerTest`
  - [ ] SubTask 1.3: 新增 `common/mybatis/MybatisPlusConfig`（分页、乐观锁拦截器、`@MapperScan`）与 `common/mybatis` 分页参数校验
  - [ ] SubTask 1.4: 新增 `common/security` 基础：`JwtProperties`（`JWT_SECRET` 长度校验、access/refresh TTL）、`LoginUser`、`SecurityUtils`、`AuthEntryPoint`、`AccessDeniedHandler`
  - [ ] SubTask 1.5: 新增 `SecurityConfig`：无状态会话、白名单（`/api/v1/health`、`/api/v1/auth/login`、`/api/v1/auth/refresh`、`/swagger-ui/**`、`/v3/api-docs/**`、`/actuator/**`）、其余 `authenticated()`；`@EnableMethodSecurity`
  - [ ] SubTask 1.6: `GlobalExceptionHandler` 补齐 404、405、`AccessDeniedException`、`AuthenticationException`、绑定异常与唯一约束冲突，全部返回统一 `Result`
  - [ ] 验证：`mvn -q test` 通过（JDK 17）

- [ ] Task 2: 实现认证与 RBAC
  - [ ] SubTask 2.1: 实体与 Mapper：`SysUser`、`SysRole`、`SysPermission`、`SysUserRole`、`SysRolePermission`、`SysDepartment`
  - [ ] SubTask 2.2: `JwtTokenProvider`：签发/解析 access 与 refresh（携带 `jti`、`type`、`sub`），拒绝类型混用
  - [ ] SubTask 2.3: `PermissionService`：加载用户角色、权限码、数据范围，写入 Redis `northstar:user:perm:{userId}`（TTL 30 分钟），未命中回源；提供 `evictAfterCommit(userId)` / 批量失效
  - [ ] SubTask 2.4: `JwtAuthFilter`：解析 Bearer、查询黑名单、加载权限快照、校验账号启用状态，写入 `SecurityContext`；失败交给 `AuthEntryPoint`
  - [ ] SubTask 2.5: `AuthService` + `AuthController`：登录（BCrypt、失败不区分账号/密码、IP 失败限流 5 次/分钟）、刷新（一次性轮换）、注销（删除 refresh、拉黑 access）、`/auth/me`、修改密码（失效全部 refresh）
  - [ ] SubTask 2.6: 登录、注销、改密写审计事件（与 Task 8 对接）
  - [ ] 验证：单元测试覆盖登录成功/失败/禁用账号/刷新轮换；实际启动后用 `curl` 走通登录→me→刷新→注销

- [ ] Task 3: 实现组织与权限管理接口
  - [ ] SubTask 3.1: 用户管理：分页查询、创建、详情、修改、启停、覆盖式设置角色、重置密码、逻辑删除（禁止删除自己与最后一名 ADMIN）
  - [ ] SubTask 3.2: 部门管理：树查询、创建（维护 `path`/`depth`）、修改、删除（有子部门或用户时拒绝）
  - [ ] SubTask 3.3: 角色与权限：角色分页/创建/修改/删除（内置与有用户关联时拒绝）、角色详情、覆盖式授权、权限树
  - [ ] SubTask 3.4: 系统配置：`SysConfig` 读取服务（Redis `northstar:config:all`，TTL 10 分钟，空值占位防穿透）+ 列表/批量更新接口
  - [ ] SubTask 3.5: 用户/角色/部门变更后事务提交后失效相关缓存（`afterCommit`）
  - [ ] SubTask 3.6: Controller 统一返回 `Result`，DTO 参数校验，`LocalDateTime` 字段显式 `@JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")`
  - [ ] 验证：单元测试覆盖“删除最后一名管理员”“删除有子部门”“内置角色不可删”；`curl` 验证接口权限

- [ ] Task 4: 实现工单创建、列表、详情与编辑
  - [ ] SubTask 4.1: 实体与 Mapper：`SysTicket`、`SysSlaPolicy`；枚举 `TicketType`、`TicketPriority`、`TicketStatus`、`TicketAction`、`TicketSource`
  - [ ] SubTask 4.2: `TicketNoGenerator`：Redis `INCR northstar:ticket:seq:{prefix}:{yyyyMM}`（TTL 40 天）、未命中从 DB 最大序号初始化、唯一冲突重试 3 次
  - [ ] SubTask 4.3: `SlaCalculator`：按 `sys_sla_policy` 计算 `first_response_due_at`、`resolve_due_at`，缺失策略时回退默认值
  - [ ] SubTask 4.4: `TicketDataScopeResolver`：按权限快照生成可见条件（ALL / DEPT 子树 / 本人 / 待分派池），列表查询必须使用
  - [ ] SubTask 4.5: 创建接口 `POST /api/v1/tickets`：服务端注入申请人/部门、写 `CREATED` 历史、`afterCommit` 发布 `ticket.created`
  - [ ] SubTask 4.6: 列表接口 `GET /api/v1/tickets`：筛选、排序白名单、分页、`slaStatus` 计算
  - [ ] SubTask 4.7: 详情接口 `GET /api/v1/tickets/{id}`：数据范围校验、`allowedActions`（状态机 + 权限 + 归属）、`slaStatus`
  - [ ] SubTask 4.8: 编辑接口 `PUT /api/v1/tickets/{id}`：申请人（待分派/已驳回）与工程师（优先级/分类）字段级限制，写历史
  - [ ] SubTask 4.9: 可选处理人接口 `GET /api/v1/tickets/assignees`：启用且拥有 `ENGINEER` 角色的用户，按未关闭工单数升序
  - [ ] 验证：单元测试覆盖编号生成（含 Redis 未命中与冲突重试）、SLA 计算、数据范围条件；`curl` 创建并查询工单

- [ ] Task 5: 实现工单状态机与全部流转动作
  - [ ] SubTask 5.1: `TicketStateMachine`：动作 × 源状态 → 目标状态表、守卫定义（必填原因、归属、重开窗口与次数），非法流转抛 `40901`
  - [ ] SubTask 5.2: `TicketTransitionService`：统一执行权限 + 归属 + 状态机校验、乐观锁更新（`id + version + status`）、写历史、评论副作用、`afterCommit` 发布 `ticket.status.changed`
  - [ ] SubTask 5.3: 动作接口：`assign`、`claim`、`start`、`resolve`、`confirm`、`reopen`、`reject`、`close`、`cancel`，均返回最新详情
  - [ ] SubTask 5.4: 首次响应时间、`resolved_at` / `confirmed_at` / `closed_at`、`sla_breached` 结算、`reopen_count` 递增
  - [ ] SubTask 5.5: 定时任务：待确认 72 小时自动确认、已解决 7 天自动归档、SLA 预警扫描（Redis 去重 24 小时），均以数据库状态驱动且可重复执行
  - [ ] 验证：单元测试覆盖全部合法/非法流转、守卫条件、乐观锁冲突、重开限制；`curl` 走通完整生命周期

- [ ] Task 6: 实现工单评论与操作历史
  - [ ] SubTask 6.1: 评论分页查询：普通员工强制过滤 `internal = 1`，`includeInternal` 仅在具备 `ticket:comment:internal` 时生效
  - [ ] SubTask 6.2: 发表评论：内容校验、内部评论权限、工单可见性校验
  - [ ] SubTask 6.3: 删除评论：作者或 `ticket:close`，逻辑删除并写历史
  - [ ] SubTask 6.4: 操作历史分页查询（`sortOrder` 控制正倒序），可见性校验
  - [ ] 验证：单元测试覆盖内部评论过滤与越权删除；`curl` 验证

- [ ] Task 7: 实现站内通知与 MQ 异步链路
  - [ ] SubTask 7.1: RabbitMQ 拓扑配置：`northstar.topic`（durable）、`northstar.ticket.created.q`、`northstar.ticket.notify.q`、`northstar.knowledge.index.q`、`northstar.dlx`、`northstar.dead.q`；生产端 publisher confirm
  - [ ] SubTask 7.2: 事件信封与发布器（`messageId`、`eventType`、`eventVersion`、`occurredAt`、`traceId`、`producer`、`payload`），仅允许在 `afterCommit` 发送，发送失败只记录日志
  - [ ] SubTask 7.3: 消费幂等：`sys_mq_consume_log(message_id, consumer_group)` 唯一约束；`SUCCESS` 跳过、`PROCESSING` 5 分钟内跳过、超时可重跑
  - [ ] SubTask 7.4: 消费端：`ticket.created`、`ticket.assigned`、`ticket.status.changed` 写站内通知；内部评论通知仅发给工程师
  - [ ] SubTask 7.5: 失败重试 3 次（1s/2s/4s 退避），超限转死信并记录 `DEAD`；死信消费者记录错误摘要
  - [ ] SubTask 7.6: 通知接口：本人分页列表、未读数、标记已读、全部已读，非本人 `40302`
  - [ ] 验证：单元测试覆盖幂等三种状态与通知接收人计算；实际启动后创建工单，确认通知落库且重复投递不重复

- [ ] Task 8: 实现审计日志
  - [ ] SubTask 8.1: `@AuditLog` 注解 + AOP 切面：动作编码、资源类型/ID、请求上下文、`traceId`、耗时、成功/失败原因，独立事务（`REQUIRES_NEW`）写入
  - [ ] SubTask 8.2: 脱敏：不记录密码、令牌、请求体敏感字段；失败异常只记录摘要
  - [ ] SubTask 8.3: 在登录、注销、改密、用户/角色/部门变更、角色授权、工单流转、配置更新上标注
  - [ ] SubTask 8.4: 审计查询接口 `GET /api/v1/system/audit-logs`（`system:audit:read`，支持操作人、动作、资源类型、时间范围）
  - [ ] 验证：单元测试验证失败操作也落库、敏感字段不落库；`curl` 查询审计记录

- [ ] Task 9: 实现工作台摘要与服务统计
  - [ ] SubTask 9.1: `GET /api/v1/dashboard/summary`：按权限返回 `myOpenTickets`、`myPendingConfirm`、`poolTickets`、`assignedToMe`、`slaAtRisk`、`recentTickets`、`global`，无权限字段为 `null`
  - [ ] SubTask 9.2: `GET /api/v1/analytics/overview?range=7d|30d|90d`：工单总量、未关闭、平均首次响应/解决时长、SLA 达成率（无已关闭工单为 `null`）
  - [ ] SubTask 9.3: `GET /api/v1/analytics/tickets/trend`、`/tickets/distribution?dimension=status|type|priority|department`、`/analytics/sla`
  - [ ] SubTask 9.4: 只读统计 Mapper（允许手写聚合 SQL），区间上限 90 天，参数校验
  - [ ] 验证：单元测试覆盖区间解析与空数据口径；`curl` 校验聚合值与数据库计数一致

- [ ] Task 10: 种子数据、文档同步与整体验证
  - [ ] SubTask 10.1: `V2__seed_rbac.sql`：权限点、`ADMIN/ENGINEER/EMPLOYEE` 角色与授权矩阵、演示账号（BCrypt）、SLA 策略、系统配置默认值；脚本可重复执行于空库（Flyway 单次执行）
  - [ ] SubTask 10.2: `application.yml` 增加 `northstar.security.jwt`、MQ 拓扑与业务规则参数，全部来自环境变量
  - [ ] SubTask 10.3: 更新 `README.md` 当前状态、演示账号、Phase 3 验证记录与已知遗留；新增 `docs/decisions/0003-phase3-java-core.md`
  - [ ] SubTask 10.4: 同步 `docs/api-contracts.md` 与实际实现的差异（若有）
  - [ ] SubTask 10.5: 全量 `mvn test` + 实际启动 Java 应用，用 `curl` 完成登录→组织管理→工单全生命周期→通知→审计→统计的端到端验证，并核对数据库与队列
  - [ ] 验证：测试与端到端脚本全部通过，结果如实记录

# Task Dependencies

- Task 2 依赖 Task 1
- Task 3 依赖 Task 2（鉴权、权限缓存）
- Task 4 依赖 Task 2、Task 3（用户/部门数据）
- Task 5 依赖 Task 4
- Task 6 依赖 Task 5（评论与流转共用历史/状态校验）
- Task 7 依赖 Task 2、Task 4（事件源）
- Task 8 依赖 Task 2（登录事件）与 Task 3（组织变更）
- Task 9 依赖 Task 4、Task 7（统计所需数据）
- Task 10 依赖全部；Task 7 与 Task 8 在 Task 5 完成后可并行推进
