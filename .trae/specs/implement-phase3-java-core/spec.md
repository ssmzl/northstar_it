# Phase 3 Java 核心业务 Spec

## Why

Phase 2 已完成三端工程骨架与中间件连通性验证，但 Java 服务目前只有健康检查与统一响应骨架，没有任何业务能力。Phase 3 需要让 Java 成为可独立运行的业务事实来源（认证、RBAC、组织、工单、通知、审计、统计），为后续 Python RAG（Phase 4）与前端页面（Phase 5）提供真实接口。

## What Changes

- 引入 Spring Security + JJWT，实现登录、刷新、注销、当前用户、修改密码，以及基于权限码的方法级鉴权；权限快照缓存到 Redis，变更后事务提交后失效。
- 实现组织与权限管理：用户 CRUD/状态/角色/重置密码、部门树、角色 CRUD 与授权、权限树、系统配置读写。
- 实现工单中心：创建（业务编号、SLA 截止时间）、列表（数据范围 + 筛选 + 分页 + 排序）、详情（含 `allowedActions`）、编辑、可选处理人。
- 实现工单状态机与动作：分派、领取、受理、提交解决、确认、退回、驳回、关闭、撤销、重新打开；所有流转写操作历史，乐观锁冲突返回 `40901`；定时任务处理超时自动确认、自动归档与 SLA 预警。
- 实现评论（内部评论对普通员工强制过滤）与操作历史查询。
- 接入 RabbitMQ：topic 交换机 / 队列 / 死信拓扑，事务提交后发布事件，消费幂等（`sys_mq_consume_log`）、失败重试与死信记录；提供站内通知接口。
- 新增审计日志切面与查询接口。
- 新增工作台摘要与服务分析聚合接口（真实数据，不填充演示值）。
- 新增 Flyway `V2` 种子迁移：权限点、三个内置角色与授权矩阵、演示账号、SLA 策略、系统配置默认值。
- 统一响应补充 `timestamp` 字段，新增 `PageResult` 分页结构。
- 不在本阶段：工单附件上传/下载、知识库、AI/Agent 调用、Python 内部 API、SSE 流式问答。

**BREAKING**：除 `/api/v1/health`、登录、刷新、Swagger 与 actuator 外，所有接口默认要求 JWT；此前未定义鉴权策略的访问方式改变。

## Impact

- Affected specs：身份认证与会话、RBAC 与数据范围、组织管理、工单中心、消息通知、审计与统计。
- Affected code：
  - `backend-java/pom.xml`（Spring Security、JJWT、AOP）
  - `backend-java/src/main/java/com/northstar/it/**`（common/security、system、ticket、notification、analytics）
  - `backend-java/src/main/resources/application*.yml`（JWT、MQ 拓扑、上传与规则参数）
  - `backend-java/src/main/resources/db/migration/V2__seed_rbac.sql`
  - `README.md`、`docs/api-contracts.md`、`docs/decisions/0003-phase3-java-core.md`（阶段状态与契约同步）

## ADDED Requirements

### Requirement: 身份认证与会话

系统 SHALL 提供基于 JWT 的登录、刷新、注销、当前用户与修改密码能力；访问令牌 30 分钟、刷新令牌 7 天，令牌不得携带角色或权限码。

#### Scenario: 登录成功
- **WHEN** 使用正确账号密码调用 `POST /api/v1/auth/login`
- **THEN** 返回 `accessToken`、`refreshToken`、`expiresIn` 与用户信息（含角色、部门），并在 Redis 写入刷新令牌 `jti → userId`（TTL 7 天）

#### Scenario: 账号或密码错误
- **WHEN** 用户名不存在或密码错误
- **THEN** 两者返回同一提示与错误码 `40101`，不泄露账号是否存在；同一 IP 每分钟失败超过 5 次返回 `42901`

#### Scenario: 刷新令牌一次性轮换
- **WHEN** 使用有效 `refreshToken` 调用 `POST /api/v1/auth/refresh`
- **THEN** 旧 `jti` 立即失效并返回新的访问令牌与刷新令牌；重复使用旧刷新令牌返回 `40101`

#### Scenario: 注销与账号禁用
- **WHEN** 注销成功
- **THEN** 刷新令牌删除、访问令牌 `jti` 进入黑名单（TTL 为剩余有效期），后续携带该令牌返回 `40101`
- **WHEN** 管理员禁用某账号
- **THEN** 该用户权限缓存被清除，其后续请求即使令牌未过期也返回 `40101`

### Requirement: RBAC 与数据范围

系统 SHALL 以权限码进行接口授权（`@PreAuthorize("hasAuthority('...')")`），角色仅为授权载体；数据范围 `ALL > DEPT > SELF` 由服务端统一注入查询条件。

#### Scenario: 无权限访问管理接口
- **WHEN** 普通员工请求 `/api/v1/system/users`
- **THEN** 返回 `40301`，且不泄露用户列表

#### Scenario: 超出数据范围查看工单
- **WHEN** 员工 A 请求员工 B 提交的工单详情
- **THEN** 返回 `40302`

#### Scenario: 工程师查看待分派池
- **WHEN** 拥有 `ticket:read:pool` 的工程师查询工单列表
- **THEN** 结果包含无处理人的待分派工单，且不包含与其无关的其他员工工单

#### Scenario: 角色权限变更生效
- **WHEN** 管理员修改角色权限或用户角色
- **THEN** 受影响用户的权限缓存在事务提交后被删除，下一次请求重新加载

### Requirement: 组织与权限管理

系统 SHALL 提供用户、部门、角色、权限树与系统配置的管理接口，并保证删除与变更的安全约束。

#### Scenario: 用户管理
- **WHEN** 管理员创建用户并设置角色
- **THEN** 用户名唯一、密码 8–32 位且包含字母与数字、密码以 BCrypt 存储，响应不返回密码哈希

#### Scenario: 保护管理员账号
- **WHEN** 删除自己或最后一名启用状态的 `ADMIN` 用户
- **THEN** 返回 `42201` 并拒绝删除

#### Scenario: 部门删除约束
- **WHEN** 删除存在子部门或关联用户的部门
- **THEN** 返回 `42201`，不产生孤儿数据

#### Scenario: 内置角色保护
- **WHEN** 删除 `builtin = 1` 的角色或删除仍有关联用户的角色
- **THEN** 返回 `42201`

### Requirement: 工单创建与查询

系统 SHALL 提供工单创建、列表、详情、编辑与可选处理人查询；申请人、部门与编号由服务端生成，忽略请求体中的同名字段。

#### Scenario: 创建工单
- **WHEN** 员工提交合法的标题（10–200 字）、描述（10–5000 字）与类型
- **THEN** 返回 `201` 与 `ticketNo`（`INC/REQ/SRV-yyyyMM-0001`）、`status = PENDING_ASSIGN`、`priority`、`createdAt`；同事务写入 `CREATED` 历史，事务提交后发布 `ticket.created`

#### Scenario: 编号并发唯一
- **WHEN** 多请求并发创建同类型工单
- **THEN** Redis 自增产生的编号不重复；缓存未命中时从数据库最大序号初始化，唯一约束冲突最多重试 3 次

#### Scenario: 列表数据范围与筛选
- **WHEN** 员工查询工单列表
- **THEN** 只能看到本人申请、本人处理或符合数据范围的工单；`keyword`、`status`、`type`、`priority`、`slaStatus`、时间范围与分页参数生效

#### Scenario: 详情动作计算
- **WHEN** 请求工单详情
- **THEN** 返回按状态机、权限与归属计算出的 `allowedActions`，前端不得自行推断

#### Scenario: 编辑限制
- **WHEN** 非申请人尝试修改他人工单标题/描述/类型，或申请人在处理中状态修改
- **THEN** 返回 `40302` 或 `42201`；工程师只能修改优先级与问题分类

### Requirement: 工单状态流转

系统 SHALL 通过唯一状态机校验并执行流转，禁止直接更新状态字段；每次流转在同一事务内写历史与必要评论，并发布状态变更事件。

#### Scenario: 提交解决
- **WHEN** 当前处理人提交 10–5000 字的解决方案
- **THEN** 状态 `PROCESSING → PENDING_CONFIRM`，写入 `SOLUTION` 评论与历史，记录 `resolved_at`，发布 `ticket.status.changed`

#### Scenario: 非法流转
- **WHEN** 对 `PENDING_ASSIGN` 工单执行受理，或对已关闭工单执行分派
- **THEN** 返回 `40901`，数据库状态不变

#### Scenario: 乐观锁冲突
- **WHEN** 两个请求基于同一版本并发流转同一工单
- **THEN** 后到的请求返回 `40901`，前端提示刷新

#### Scenario: 重新打开限制
- **WHEN** 申请人对关闭/解决超过 7 天、或已重开 3 次的工单执行重新打开
- **THEN** 返回 `42201`；成功时清空处理人、`reopen_count + 1`、按当前优先级重算 SLA 截止时间

#### Scenario: 自动确认与自动归档
- **WHEN** 工单处于 `PENDING_CONFIRM` 超过 72 小时，或 `RESOLVED` 超过 7 天
- **THEN** 定时任务分别置为 `RESOLVED`、`CLOSED`，写入 `SYSTEM` 操作历史；任务可重复执行且不重复处理

#### Scenario: SLA 预警去重
- **WHEN** 工单剩余时间低于 20% 或已超时且未关闭
- **THEN** 通知处理人（无处理人时通知管理员），同一工单同一级别 24 小时内只通知一次

### Requirement: 评论与操作历史

系统 SHALL 提供工单评论与只追加的操作历史；评论可见性由服务端强制控制。

#### Scenario: 内部评论隔离
- **WHEN** 普通员工查询工单评论
- **THEN** 结果不包含 `internal = 1` 的评论，即使请求显式传参也不能越权

#### Scenario: 评论删除
- **WHEN** 评论作者或拥有 `ticket:close` 的用户删除评论
- **THEN** 逻辑删除并写历史；其他用户返回 `40301`

#### Scenario: 历史查询
- **WHEN** 查询工单历史
- **THEN** 按时间返回动作、前后状态、前后处理人、操作人类型与名称快照、备注；不提供修改与删除接口

### Requirement: 站内通知与异步消息

系统 SHALL 通过 RabbitMQ 异步产生站内通知，保证消费幂等、失败重试与死信记录。

#### Scenario: 工单创建后通知
- **WHEN** 工单创建事务提交
- **THEN** `ticket.created` 事件发出，消费端为申请人写入一条站内通知；重复投递不产生第二条通知

#### Scenario: 分派与状态变更通知
- **WHEN** 工单被分派或状态变更
- **THEN** 被分派工程师/申请人收到对应通知；内部评论只通知工程师

#### Scenario: 消费失败进入死信
- **WHEN** 消费连续失败超过 3 次
- **THEN** 消息进入死信交换机与 `northstar.dead.q`，`sys_mq_consume_log` 标记 `DEAD` 并记录错误摘要

#### Scenario: 通知仅本人可见
- **WHEN** 用户 A 标记用户 B 的通知为已读
- **THEN** 返回 `40302`

#### Scenario: 消息发送失败不影响业务
- **WHEN** RabbitMQ 不可用
- **THEN** 工单创建与状态流转仍然成功，仅记录发送失败日志

### Requirement: 审计日志

系统 SHALL 对关键操作记录审计日志，并通过独立接口按权限查询。

#### Scenario: 关键操作被记录
- **WHEN** 登录、用户/角色/部门变更、角色授权、工单状态流转、文档删除等操作发生
- **THEN** 写入 `sys_audit_log`（操作人、动作、资源、结果、`traceId`、IP、UA），失败操作也记录原因；不记录密码、令牌等敏感字段

#### Scenario: 审计查询权限
- **WHEN** 非管理员请求 `/api/v1/system/audit-logs`
- **THEN** 返回 `40301`

### Requirement: 工作台与服务统计

系统 SHALL 提供工作台摘要与只读聚合统计接口，数据来自真实业务表。

#### Scenario: 工作台按权限返回
- **WHEN** 普通员工请求 `GET /api/v1/dashboard/summary`
- **THEN** 返回本人未关闭工单数、待确认数与最近工单；`poolTickets`、`assignedToMe`、`global` 返回 `null`

#### Scenario: 统计口径与空数据
- **WHEN** 查询最近 7/30/90 天概览、趋势、分布与 SLA 指标
- **THEN** 数值由数据库聚合得出；无数据时返回 0 或空数组，`slaRate` 返回 `null`，不用演示数据填充

## MODIFIED Requirements

### Requirement: 统一响应结构

在既有 `code / message / data / traceId` 基础上增加 `timestamp`（`yyyy-MM-dd HH:mm:ss`），与 `docs/api-contracts.md` 1.3 保持一致；新增分页结构 `PageResult`（`list / total / pageNum / pageSize`）。既有健康检查响应保持可用。

## REMOVED Requirements

无。
