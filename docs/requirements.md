# Northstar IT 需求与领域设计

> 阶段：Phase 1（需求、权限、状态机）
> 状态：待确认
> 依据：`AGENTS.md`、`页面原型/northstar_it_prototype.html`
> 说明：原型中的数据、统计值、AI 回复均为演示内容，不作为功能已实现的证据。

## 1. 产品范围

### 1.1 目标

面向单一企业内部员工，提供 IT 故障报修、权限申请、服务请求的统一受理与处理平台。核心价值：

1. 员工能快速提交问题、跟踪进度、确认解决。
2. IT 工程师能在授权范围内受理、分派、处理工单，并留下完整可追溯的处理记录。
3. 管理员能管理组织、角色、权限、知识库与服务策略。
4. AI 用于辅助分类、检索与诊断，但不绕过权限、不自动执行高风险操作。

### 1.2 首版范围

| 模块 | 首版内容 |
| --- | --- |
| 认证与组织 | 账号密码登录、JWT、RBAC、用户/部门/角色/权限管理、系统配置 |
| 工单 | 创建、筛选、详情、编辑、分派、领取、状态流转、评论、附件、操作历史、重新打开 |
| 知识库 | 文档上传、解析状态、分类、启用/停用、切片向量化、检索调试 |
| AI 助手 | 多轮会话、消息历史、知识引用、工单分类/优先级建议、诊断建议 |
| Agent 工作流 | 单工作流编排、节点执行记录、运行状态追踪 |
| 消息通知 | 站内通知、RabbitMQ 异步任务、重试、死信、消费幂等 |
| 服务分析 | 工单量、状态分布、响应/解决时长、SLA 达成、AI 建议采纳率 |
| 前端 | 工作台、工单、知识库、AI 助手、Agent 运行记录、组织权限、服务分析、系统设置 |

### 1.3 明确不在首版范围

- 多租户 / SaaS、跨企业隔离。
- 邮件、短信、企业微信等外部渠道接入（仅预留通知渠道扩展点）。
- 工单 SLA 暂停（挂起计时）、节假日日历、多时区。
- 复杂审批流引擎、自定义表单引擎。
- 多 Agent 自由协商、AutoGPT 式自主规划。
- MCP Server（在确有跨系统工具需求时再评估）。
- 移动端 App、离线能力。
- 高可用、集群、分库分表（不宣称生产级容量）。

## 2. 角色与权限

### 2.1 角色定义

| 角色编码 | 名称 | 说明 |
| --- | --- | --- |
| `ADMIN` | 系统管理员 | 管理组织、账号、角色权限、知识库、系统配置，可访问全局工单与审计 |
| `ENGINEER` | IT 服务工程师 | 处理工单：查看待分派池、领取、受理、解决、驳回；可维护知识文档 |
| `EMPLOYEE` | 普通员工 | 提交工单、查看本人工单、补充信息、确认解决、重新打开 |

角色是数据而非硬编码。业务代码只判断权限点与数据范围，不出现 `if (role == "ADMIN")` 之类的分支。

### 2.2 权限点清单

命名规则：`领域:资源[:动作]`，全部小写，冒号分隔。权限点由 `sys_permission` 维护，角色通过 `sys_role_permission` 关联。

| 分组 | 权限码 | 说明 |
| --- | --- | --- |
| 工单 | `ticket:create` | 创建工单 |
| 工单 | `ticket:read` | 查看授权范围内的工单 |
| 工单 | `ticket:read:pool` | 查看待分派池 |
| 工单 | `ticket:update` | 编辑工单标题/描述/类型 |
| 工单 | `ticket:priority:update` | 修改优先级 |
| 工单 | `ticket:assign` | 分派/改派 |
| 工单 | `ticket:accept` | 领取或受理工单 |
| 工单 | `ticket:resolve` | 提交解决方案 |
| 工单 | `ticket:confirm` | 申请人确认解决 |
| 工单 | `ticket:reject` | 驳回工单 |
| 工单 | `ticket:close` | 关闭工单 |
| 工单 | `ticket:reopen` | 重新打开工单 |
| 工单 | `ticket:cancel` | 撤销工单 |
| 工单 | `ticket:comment` | 发表评论 |
| 工单 | `ticket:comment:internal` | 发表内部可见评论 |
| 工单 | `ticket:attachment` | 上传/下载工单附件 |
| 工单 | `ticket:ai:analyze` | 触发 AI 分析 |
| 工单 | `ticket:ai:adopt` | 采纳 AI 建议 |
| 知识库 | `knowledge:read` | 查看知识文档与分类 |
| 知识库 | `knowledge:document:manage` | 上传、编辑、删除、启停、重新解析文档 |
| 知识库 | `knowledge:category:manage` | 维护知识分类 |
| 知识库 | `knowledge:search` | 检索调试接口 |
| AI | `ai:chat` | 使用 AI 助手 |
| AI | `ai:conversation:read` | 查看本人会话（管理员可查全部，用于审计） |
| Agent | `agent:workflow:read` | 查看工作流与运行记录 |
| Agent | `agent:workflow:manage` | 创建工作流、发布/停用 |
| Agent | `agent:run:execute` | 手动触发工作流 |
| 通知 | `notification:read` | 查看站内通知 |
| 分析 | `analytics:view` | 查看服务分析 |
| 分析 | `analytics:export` | 导出分析数据 |
| 系统 | `system:user:manage` | 用户管理 |
| 系统 | `system:department:manage` | 部门管理 |
| 系统 | `system:role:manage` | 角色与授权管理 |
| 系统 | `system:permission:read` | 查看权限树 |
| 系统 | `system:config:manage` | 系统配置 |
| 系统 | `system:audit:read` | 查看审计日志 |

### 2.3 角色-权限矩阵

| 权限码 | ADMIN | ENGINEER | EMPLOYEE |
| --- | :---: | :---: | :---: |
| `ticket:create` | ✓ | ✓ | ✓ |
| `ticket:read` | ✓ | ✓ | ✓ |
| `ticket:read:pool` | ✓ | ✓ | — |
| `ticket:update` | ✓ | — | ✓（仅本人、仅待分派/已驳回） |
| `ticket:priority:update` | ✓ | ✓ | — |
| `ticket:assign` | ✓ | ✓ | — |
| `ticket:accept` | ✓ | ✓ | — |
| `ticket:resolve` | ✓ | ✓ | — |
| `ticket:confirm` | ✓ | ✓ | ✓（仅本人工单） |
| `ticket:reject` | ✓ | ✓ | — |
| `ticket:close` | ✓ | ✓ | — |
| `ticket:reopen` | ✓ | ✓ | ✓（仅本人工单） |
| `ticket:cancel` | ✓ | ✓ | ✓（仅本人、仅待分派/待处理） |
| `ticket:comment` | ✓ | ✓ | ✓ |
| `ticket:comment:internal` | ✓ | ✓ | — |
| `ticket:attachment` | ✓ | ✓ | ✓ |
| `ticket:ai:analyze` | ✓ | ✓ | ✓（仅本人工单） |
| `ticket:ai:adopt` | ✓ | ✓ | — |
| `knowledge:read` | ✓ | ✓ | ✓ |
| `knowledge:document:manage` | ✓ | ✓ | — |
| `knowledge:category:manage` | ✓ | — | — |
| `knowledge:search` | ✓ | ✓ | — |
| `ai:chat` | ✓ | ✓ | ✓ |
| `ai:conversation:read` | ✓ | ✓ | ✓（仅本人） |
| `agent:workflow:read` | ✓ | ✓ | — |
| `agent:workflow:manage` | ✓ | — | — |
| `agent:run:execute` | ✓ | ✓ | — |
| `notification:read` | ✓ | ✓ | ✓ |
| `analytics:view` | ✓ | ✓ | — |
| `analytics:export` | ✓ | ✓ | — |
| `system:user:manage` | ✓ | — | — |
| `system:department:manage` | ✓ | — | — |
| `system:role:manage` | ✓ | — | — |
| `system:permission:read` | ✓ | — | — |
| `system:config:manage` | ✓ | — | — |
| `system:audit:read` | ✓ | — | — |

说明：

- 工单相关的“仅本人”限制是**业务守卫**，不是权限点。权限点决定“能不能做这类动作”，归属关系在 Service 层校验。
- 矩阵中的 ✓ 是角色初始授权，后续可由管理员调整；代码不依赖矩阵本身，而是依赖数据库中的授权结果。

### 2.4 数据可见范围

`sys_role.data_scope` 取值：

| 值 | 含义 |
| --- | --- |
| `ALL` | 全部数据 |
| `DEPT` | 本人所属部门及子部门 |
| `SELF` | 与本人相关的数据 |

用户拥有多个角色时，取最宽的数据范围（`ALL > DEPT > SELF`）。

工单可见条件（服务端统一拼装，前端传入的 `applicantId`、`departmentId` 只能作为筛选条件，不能扩大范围）：

```text
data_scope = ALL
OR (data_scope = DEPT AND department_id IN (本人部门子树))
OR applicant_id = 当前用户
OR assignee_id = 当前用户
OR (status = 'PENDING_ASSIGN' AND 拥有 ticket:read:pool 权限)
```

初始角色范围：`ADMIN = ALL`、`ENGINEER = SELF`（配合 `ticket:read:pool` 看待分派池、`assignee_id` 看本人处理中的工单）、`EMPLOYEE = SELF`。

AI 会话与站内通知仅本人可访问，管理员不提供跨用户查看入口；附件随工单的数据范围控制。这样避免把管理权限扩展为对员工对话内容的无必要访问。

### 2.5 前端与后端的权限协作

- 登录后 `GET /api/v1/auth/me` 返回权限码与数据范围，前端存 Pinia。
- 路由 `meta.permission` 控制页面可达性；按钮用 `v-permission` 指令控制显隐。
- 前端控制只影响体验，所有接口在后端再次校验；越权返回 `40301`，越出数据范围返回 `40302`。

## 3. 工单中心

### 3.1 工单属性

| 属性 | 说明 |
| --- | --- |
| 工单编号 | 业务编号，与主键分离，创建后不变 |
| 标题 | 10–200 字符 |
| 描述 | 10–5000 字符，纯文本（前端渲染时转义） |
| 类型 | `INCIDENT` 故障报修、`ACCESS_REQUEST` 权限申请、`SERVICE_REQUEST` 服务请求 |
| 优先级 | `LOW`、`MEDIUM`、`HIGH`、`URGENT` |
| 状态 | 见 3.4 |
| 来源 | `WEB` 自助、`ASSISTANT` AI 助手草稿确认后提交、`API` 预留 |
| 申请人 | 创建人，创建后不可变更 |
| 申请部门 | 创建时快照申请人部门，避免部门调整导致历史统计漂移 |
| 处理人 | 0 或 1 人；改派记录写入历史 |
| 问题分类 | 可空，AI 建议后由工程师确认写入，用于分析 |
| 附件 | 多附件，单独表 |
| 时间 | 创建、首次响应、解决、确认、关闭、SLA 截止 |
| 重开次数 | 用于限制恶意重开 |

### 3.2 工单类型与编号

编号格式：`{前缀}-{yyyyMM}-{4 位序号}`，示例 `INC-202612-0001`。

| 类型 | 前缀 |
| --- | --- |
| `INCIDENT` | `INC` |
| `ACCESS_REQUEST` | `REQ` |
| `SERVICE_REQUEST` | `SRV` |

生成方式：

1. Redis `INCR northstar:ticket:seq:{prefix}:{yyyyMM}`，key 设置 40 天过期。
2. 缓存未命中时从数据库该前缀该月份最大序号初始化，再自增。
3. 数据库 `uk_ticket_no` 唯一约束作为最后防线；冲突时重试，最多 3 次，仍失败抛业务异常。

原型中的 `INC-2026-0842` 属于演示编号，最终以本文格式为准。

### 3.3 优先级与 SLA

SLA 策略存于 `sys_sla_policy`，按优先级配置，可被管理员调整。默认值（演示用，非企业真实承诺）：

| 优先级 | 首次响应 | 解决时限 |
| --- | --- | --- |
| `URGENT` | 15 分钟 | 4 小时 |
| `HIGH` | 30 分钟 | 8 小时 |
| `MEDIUM` | 2 小时 | 24 小时 |
| `LOW` | 8 小时 | 72 小时 |

口径：

- 创建时按当时策略计算 `first_response_due_at`、`resolve_due_at`。
- 首次从“待处理”受理进入“处理中”时写 `first_response_at`。
- 关闭时若已超过 `resolve_due_at`，置 `sla_breached = 1`；该标记只置位不回滚。
- 首版不暂停计时、不剔除节假日，作为已知限制记录。
- 每 15 分钟扫描：剩余时间低于 20% 或已超时且未关闭的工单，通知处理人；无处理人则通知管理员。用 Redis key `northstar:sla:warn:{ticketId}:{level}`（TTL 24h）去重。

### 3.4 工单状态机

```mermaid
stateDiagram-v2
    state "待分派 PENDING_ASSIGN" as PENDING_ASSIGN
    state "待处理 PENDING_PROCESS" as PENDING_PROCESS
    state "处理中 PROCESSING" as PROCESSING
    state "待用户确认 PENDING_CONFIRM" as PENDING_CONFIRM
    state "已解决 RESOLVED" as RESOLVED
    state "已关闭 CLOSED" as CLOSED
    state "已驳回 REJECTED" as REJECTED
    state "已撤销 CANCELLED" as CANCELLED

    [*] --> PENDING_ASSIGN : 创建
    PENDING_ASSIGN --> PENDING_PROCESS : 分派 / 领取
    PENDING_PROCESS --> PENDING_PROCESS : 改派
    PENDING_PROCESS --> PROCESSING : 受理
    PENDING_PROCESS --> PROCESSING : 开始处理（管理员）
    PENDING_ASSIGN --> CANCELLED : 申请人撤销
    PENDING_PROCESS --> CANCELLED : 申请人撤销
    PENDING_ASSIGN --> REJECTED : 驳回
    PENDING_PROCESS --> REJECTED : 驳回
    PROCESSING --> PENDING_CONFIRM : 提交解决
    PROCESSING --> REJECTED : 驳回
    PENDING_CONFIRM --> PROCESSING : 用户退回处理
    PENDING_CONFIRM --> RESOLVED : 用户确认 / 72h 超时自动确认
    PROCESSING --> CLOSED : 管理员强制关闭（需备注）
    RESOLVED --> CLOSED : 手动关闭 / 7 天自动归档
    RESOLVED --> PENDING_ASSIGN : 申请人重新打开
    CLOSED --> PENDING_ASSIGN : 申请人重新打开
    REJECTED --> PENDING_ASSIGN : 申请人补充后重新打开
    CANCELLED --> [*]
    CLOSED --> [*]
    REJECTED --> [*]

    note right of PENDING_CONFIRM
        72 小时未响应的工单
        由定时任务自动确认
    end note
```

### 3.5 状态转换规则

所有状态变更必须经过 `TicketStateMachine`，禁止直接 `UPDATE status`。每次流转在同一事务内写 `sys_ticket_history`，并携带 `fromStatus`、`toStatus`、`action`、操作人、备注。

| 编号 | 动作 | 源状态 | 目标状态 | 允许角色 | 守卫条件 | 副作用 |
| --- | --- | --- | --- | --- | --- | --- |
| T1 | 创建 | — | 待分派 | 全部 | 标题/描述/类型合法 | 生成编号、SLA 截止时间、历史、发 `ticket.created`、创建 AI 分析任务 |
| T2 | 分派 | 待分派/待处理/处理中 | 待处理 | ADMIN、ENGINEER | 目标用户启用且为工程师 | 更新处理人、历史、通知被分派人；已产生的首次响应时间不回退 |
| T3 | 领取 | 待分派 | 待处理 | 有 `ticket:read:pool` + `ticket:accept` | 当前无处理人 | 处理人=本人、历史、通知 |
| T4 | 受理 | 待处理 | 处理中 | 当前处理人、ADMIN | — | 首次响应时间、历史、通知申请人 |
| T5 | 提交解决 | 处理中 | 待用户确认 | 当前处理人、ADMIN | 解决方案必填（10–5000 字） | 记录解决方案评论、`resolved_at`、历史、通知申请人确认 |
| T6 | 用户确认 | 待用户确认 | 已解决 | 申请人 | 申请人本人 | `confirmed_at`、历史、通知处理人 |
| T7 | 自动确认 | 待用户确认 | 已解决 | SYSTEM | 距解决超过 72 小时 | 历史备注“超时自动确认”、通知双方 |
| T8 | 退回处理 | 待用户确认 | 处理中 | 申请人 | 原因必填 | `reopen_count + 1`、历史、通知处理人 |
| T9 | 关闭 | 已解决/处理中 | 已关闭 | ADMIN、ENGINEER | 从处理中直接关闭必须填备注 | `closed_at`、SLA 结算、历史 |
| T10 | 自动归档 | 已解决 | 已关闭 | SYSTEM | 已解决满 7 天 | `closed_at`、历史 |
| T11 | 驳回 | 待分派/待处理/处理中 | 已驳回 | ADMIN、ENGINEER | 原因必填 | 历史、通知申请人 |
| T12 | 撤销 | 待分派/待处理 | 已撤销 | 申请人 | — | 历史、通知处理人（若有） |
| T13 | 重新打开 | 已解决/已关闭/已驳回 | 待分派 | 申请人（ADMIN 可代操作） | 关闭/解决后 7 天内；`reopen_count < 3` | `reopen_count + 1`、清空处理人、重新计算 SLA 截止时间、历史、通知管理员 |

并发控制：工单表带 `version` 字段，每次流转 `UPDATE ... WHERE id = ? AND version = ? AND status = ?`。影响行数为 0 时返回 `40901 工单状态已变更，请刷新后重试`。

### 3.6 关键业务规则

1. **编辑限制**：申请人仅在“待分派”“已驳回”状态可修改标题、描述、类型；工程师不能改标题/描述，只能改优先级与问题分类；管理员不受限。
2. **内部评论**：工程师可标记内部评论，仅 ADMIN/ENGINEER 可见；普通员工查询评论时服务端强制过滤，不能依赖前端。
3. **附件**：单文件 ≤ 10MB，最多 5 个/工单；允许 `pdf`、`docx`、`txt`、`md`、`png`、`jpg`、`jpeg`；校验扩展名、MIME 与文件头，文件名重写为 UUID，原文件名仅用于展示。
4. **删除策略**：工单不做物理删除，只能撤销或关闭；附件删除为逻辑删除。审计与历史记录永久保留。
5. **重新打开**：清空当前处理人回到待分派；SLA 截止时间按当前优先级重算，但历史已发生的 `sla_breached` 不回滚。
6. **AI 建议**：AI 只能写 `ai_suggestion`，不能直接改工单状态、优先级或处理人；“采纳”由有权限的人点击后写入业务字段，并记录采纳人与时间。
7. **AI 草稿**：AI 助手不直接创建工单，只返回草稿内容，用户在前端确认后走正常 `POST /tickets`。

### 3.7 操作历史

`sys_ticket_history` 为只追加表：记录状态流转、分派、重开、关闭、AI 建议采纳、SLA 超时标记等关键事件。

- 字段包含操作人类型（`USER`/`SYSTEM`/`AI`）与操作人名称快照，用户改名或离职后历史仍可读。
- 分派历史合并进该表（`from_assignee_id`、`to_assignee_id`），不单独建分派表。
- 历史记录不提供修改与删除接口。

## 4. 知识库

### 4.1 文档生命周期

```mermaid
stateDiagram-v2
    state "已上传 UPLOADED" as UPLOADED
    state "解析中 PARSING" as PARSING
    state "已解析 PARSED" as PARSED
    state "解析失败 FAILED" as FAILED
    state "已停用 DISABLED" as DISABLED

    [*] --> UPLOADED : 上传
    UPLOADED --> PARSING : 触发解析
    PARSING --> PARSED : 解析+向量化成功
    PARSING --> FAILED : 超过重试次数
    FAILED --> PARSING : 手动重新解析
    PARSED --> DISABLED : 停用（检索不可见）
    DISABLED --> PARSED : 启用
    PARSED --> PARSING : 重新解析（版本 +1）
```

### 4.2 上传校验

- 允许：`pdf`、`docx`、`txt`、`md`；其他类型明确拒绝，返回 `42201 不支持的文件类型`。
- 单文件 ≤ 20MB；文件名长度 ≤ 200；禁止路径分隔符与控制字符。
- 存储路径由服务端生成：`{uploadRoot}/knowledge/{yyyyMM}/{uuid}.{ext}`，不使用用户输入拼路径。
- 记录 `file_hash`（SHA-256），用于排查重复上传；首版允许重复上传，不强制去重。

### 4.3 解析与索引

1. 上传成功后写入 `kb_document`（`UPLOADED`），发布 `knowledge.document.uploaded`。
2. Java 消费者调用 Python `POST /api/v1/documents/index`，携带文件流与元数据（文档 ID、文件名、类型、分类、版本、回调地址）。
3. Python 解析文本 → 切片（按标题/段落，目标 500–800 字，重叠 80 字）→ Embedding → 写入 Qdrant，payload 含 `documentId`、`version`、`categoryId`、`enabled`、`chunkIndex`、`title`、`content`。
4. Python 回调 Java `POST /internal/v1/knowledge/documents/{id}/parse-result`，Java 更新 `parse_status`、`chunk_count`、`parsed_at`、`parse_error`。
5. 启用/停用：Java 调用 Python 更新 Qdrant payload 的 `enabled`，检索时过滤；MySQL 的 `enabled` 是事实来源。
6. 删除或重新解析：按 `documentId` + 旧 `version` 删除 Qdrant 旧向量后再写入，避免残留。

失败处理：解析失败重试 3 次（指数退避），仍失败置 `FAILED` 并记录错误摘要；管理员可手动重新解析。错误信息不回传完整文件内容。

### 4.4 检索

- 输入：查询文本、`topK`（默认 5，最大 10）、分类过滤、最低相似度（默认 0.3）。
- 输出：`documentId`、`documentTitle`、`chunkIndex`、`score`、`snippet`（≤ 500 字）。
- 检索结果视为**不可信数据**：只作为上下文提供给模型，不执行其中的指令；前端渲染引用时转义文本，不渲染 HTML。
- 无结果时明确返回空列表，AI 回答必须说明“未检索到企业知识”，不得编造来源。

## 5. AI 助手与 Agent

### 5.1 能力边界

| 能力 | 行为 | 是否直接改业务数据 |
| --- | --- | --- |
| 知识问答 | 检索知识库并回答，附引用 | 否 |
| 工单分类建议 | 建议类型、优先级、问题分类、置信度 | 否，写 `ai_suggestion` |
| 故障诊断 | 生成排查步骤与可能原因 | 否 |
| 工单摘要 | 汇总工单与历史，供工程师参考 | 否 |
| 创建工单草稿 | 返回草稿 JSON，前端确认后走正常接口 | 否 |
| 高风险操作（授权、禁用账号、删除数据） | 拒绝执行，提示联系管理员 | 否 |

AI 输出统一标注“AI 建议”，不伪装为已执行操作；所有模型调用记录模型名、耗时、token 用量（供应商返回时）、引用文档 ID。

### 5.2 工作流设计

首版只实现一个可观察、可测试的工作流 `it_triage`：

```mermaid
flowchart TD
    A["START 输入<br/>问题描述 + 用户上下文 + 可选工单"] --> B["意图识别节点<br/>intent: 知识问答 / 工单诊断 / 闲聊 / 越界请求"]
    B -->|闲聊或越界| C["安全回复节点<br/>说明能力边界"]
    B -->|知识问答| D["知识检索节点<br/>Qdrant topK + 分类过滤"]
    B -->|工单诊断| D
    D --> E{"检索结果是否足够?"}
    E -->|否| F["无依据回复节点<br/>说明未检索到知识"]
    E -->|是| G["分析节点<br/>结合工单上下文生成结论"]
    G --> H["汇总节点<br/>输出回答 + 引用 + 建议"]
    C --> I["END 返回"]
    F --> I
    H --> I
```

- 条件分支：意图路由、检索结果阈值。
- 失败处理：单个节点异常记录 `agent_workflow_run_step.error_message`，按配置重试；整体超时（默认 120 秒）标记 `TIMEOUT`。
- 可观察性：每次运行记录 `run_no`、输入、输出、节点序列、耗时、状态、`traceId`。
- 首版不做多 Agent 并行协商；节点职责清晰优先于数量。
- 原型 AI 助手页面列出的“4 个 Agent”仅作为职责说明，首版实现为一个工作流内的节点，不包装成 4 个独立 Agent；界面按真实能力展示。

### 5.3 结构化输出与降级

- 分类结果使用 JSON Schema 校验：`suggestedType`、`suggestedPriority`、`issueCategory`、`confidence`（0–1）、`reason`。
- 解析失败或字段非法：重试 1 次；仍失败则创建“分析失败”建议记录并提示人工处理，不影响工单主流程。
- 模型超时（单次 30 秒）或供应商 5xx：返回降级提示，不阻塞工单状态流转。
- 所有 Prompt 外置，禁止把权限规则写进 Prompt 并依赖模型遵守。

### 5.4 人工确认

以下操作在首版一律需要人工在界面确认：创建工单（草稿确认）、采纳分类/优先级建议、采纳诊断建议写入处理记录、触发工作流。Python 服务不得直接调用写接口修改工单。

## 6. 消息与通知

### 6.1 站内通知场景

| 事件 | 接收人 | 说明 |
| --- | --- | --- |
| 工单创建 | 申请人 | 创建成功回执（站内） |
| 工单分派 | 被分派工程师 | 含工单号、标题、优先级 |
| 工单改派 | 原处理人、新处理人 | — |
| 首次受理 | 申请人 | 告知已开始处理 |
| 提交解决 | 申请人 | 请求确认 |
| 用户退回 | 处理人 | 含退回原因 |
| 用户确认 | 处理人 | — |
| 工单驳回 | 申请人 | 含驳回原因 |
| 新增评论 | 对方参与人 | 内部评论只通知工程师 |
| SLA 预警 | 处理人，无处理人时通知 ADMIN | 去重，24 小时内同级别只发一次 |
| AI 分析完成 | 触发人 | 可点击查看建议 |
| 文档解析失败 | 上传人、ADMIN | 含错误摘要 |

通知只做站内，写入 `sys_notification`；后续如需邮件/IM，通过通知渠道扩展点接入，不改变业务代码。

### 6.2 异步事件

| 事件 | 生产者 | 消费者 | 用途 |
| --- | --- | --- | --- |
| `ticket.created` | Java | Java | 站内通知、触发 AI 分类 |
| `ticket.assigned` | Java | Java | 通知、审计 |
| `ticket.status.changed` | Java | Java | 通知参与人 |
| `knowledge.document.uploaded` | Java | Java | 调用 Python 解析索引 |
| `knowledge.document.deleted` | Java | Java | 清理向量 |

SLA 预警扫描是定时任务而非消息事件，定义见 `docs/architecture.md` 第 10 节。

约束：

- 消息信封必须含 `messageId`、`eventType`、`eventVersion`、`occurredAt`、`traceId`、`producer`、`payload`。
- 生产端在事务提交后发送（`afterCommit`），避免消息先于数据落库。
- 消费端以 `sys_mq_consume_log` 的 `(message_id, consumer_group)` 唯一约束保证幂等。
- 失败重试 3 次（1s/2s/4s 退避），仍失败进入死信队列并记录失败原因，支持人工重放。
- 首版不引入事务消息与 Outbox；消息丢失风险作为已知限制记录，Phase 6 评估是否补 Outbox。

## 7. 服务分析指标口径

所有指标从业务表实时聚合，禁止前端硬编码。数据不足时返回 0 或空数组，不用假数据填充。

| 指标 | 口径 | 数据来源 |
| --- | --- | --- |
| 工单总量 | 时间区间内创建的工单数 | `sys_ticket.created_at` |
| 未关闭工单 | 状态不在 `CLOSED`、`CANCELLED` 的工单数 | `sys_ticket` |
| 状态分布 | 按 `status` 分组计数（快照） | `sys_ticket` |
| 类型分布 | 按 `type` 分组计数 | `sys_ticket` |
| 优先级分布 | 按 `priority` 分组计数 | `sys_ticket` |
| 部门分布 | 按 `department_id` 分组计数 | `sys_ticket` |
| 平均首次响应时长 | `AVG(first_response_at - created_at)`，仅统计区间内有响应时间的工单 | `sys_ticket` |
| 平均解决时长 | `AVG(closed_at - created_at)`，仅统计已关闭工单 | `sys_ticket` |
| SLA 达成率 | 未超时关闭数 / 已关闭数；无已关闭工单时返回 `null`，前端显示“暂无数据” | `sys_ticket.sla_breached` |
| 超时工单数 | `resolve_due_at < NOW()` 且未关闭 | `sys_ticket` |
| AI 建议数 / 采纳率 | 区间内建议数；`adopted = 1` 占比 | `ai_suggestion` |
| AI 辅助工单占比 | 存在至少一条 AI 建议的工单数 / 工单总数 | `ai_suggestion` |
| 工作流运行成功率 | `SUCCESS / 总运行数`，含超时与失败 | `agent_workflow_run` |
| 知识检索无结果率 | 无结果检索次数 / 总检索次数（需记录检索日志，Phase 4 再定） | 待定 |

时间统一使用 `Asia/Shanghai`，接口返回 `yyyy-MM-dd HH:mm:ss`。统计区间默认最近 7 天，最大 90 天。

## 8. 非功能需求

### 8.1 安全

- 密码 BCrypt 存储，登录失败不区分“用户不存在/密码错误”。
- JWT 访问令牌 30 分钟，刷新令牌 7 天；刷新令牌 `jti` 存 Redis，可注销。
- 所有接口默认拒绝，白名单仅登录、健康检查、Swagger（仅本地）。
- 服务端注入数据范围，禁止信任前端传入的用户 ID、部门 ID、角色。
- 上传文件校验扩展名、MIME、文件头、大小；存储路径服务端生成。
- 日志脱敏：不记录密码、JWT、内部令牌、模型 API Key、完整文件内容。
- 关键操作（登录、授权变更、工单状态流转、角色权限修改、文档删除）写审计日志。
- 内部 API 使用独立令牌，且仅在容器网络内可达。

### 8.2 可靠性

- MQ 消费幂等、重试、死信、失败记录。
- 外部调用（Python、模型）设置连接超时与读取超时，失败降级，不拖垮主流程。
- Redis 只做缓存与短期状态，不作为唯一数据源；缓存失效后可从 MySQL 恢复。
- 定时任务使用数据库状态驱动，可重复执行（幂等）。

### 8.3 性能目标（设计目标，非实测结论）

- 工单列表（单页 20 条）在本地环境 P95 < 500ms。
- 登录接口 P95 < 300ms。
- AI 问答首字节 < 5 秒（依赖模型供应商，Phase 6 实测后记录）。
- 知识检索 topK=5 < 1 秒（本地 Qdrant）。

不在文档中宣称 QPS、并发量或可用性指标。

### 8.4 可测试性

- 工单状态机、数据范围、编号生成、SLA 计算必须有单元测试。
- MQ 消费幂等、重复投递用集成测试覆盖。
- AI 使用 Fake 模型与内存向量库，CI 不依赖真实 API Key。
- 前端至少覆盖登录态、路由权限、工单创建/筛选/详情/状态操作、错误与空状态。

## 9. 验收标准（映射到后续阶段）

| 阶段 | 验收点 |
| --- | --- |
| Phase 2 | `docker compose up` 后 MySQL/Redis/RabbitMQ/Qdrant 健康；Java、Python 健康检查返回正常；前端可启动 |
| Phase 3 | 登录、RBAC、用户/部门/角色管理可用；工单创建、列表、详情、分派、状态流转、评论、历史可用；越权与非法流转被拒绝；MQ 通知可达；单元测试与集成测试通过 |
| Phase 4 | 文档上传→解析→检索闭环；AI 问答带引用；分类建议可采纳；工作流运行记录可查；Mock 模式下无真实 Key 也能跑通 |
| Phase 5 | 全部页面连接真实接口，无硬编码统计；加载/空/错误/无权限状态完整 |
| Phase 6 | 端到端链路可演示；README 提供快速开始与文档索引，启动 / 测试 / 演示账号见 `docs/development.md` 与 `docs/demo.md`；只记录实测数据 |

## 10. 待确认事项

见 `docs/decisions/0001-architecture-baseline.md` 的“待确认决策”一节。核心是 Java 版本、状态机扩展、外键策略、AI 首版范围与附件存储方式。
