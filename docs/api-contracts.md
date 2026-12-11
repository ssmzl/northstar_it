# API 契约

> 阶段：Phase 1 设计；Java 侧 Phase 3 / Phase 4 已实现，Python 侧 Phase 4 已实现（实现范围与差异见第 17 节）
> 适用：Java REST API、Java ↔ Python 内部接口、RabbitMQ 异步事件
> 状态：已确认（知识库、AI 会话与 SSE、工单 AI 建议、Agent 工作流、内部 API 已在 Phase 4 落地）

## 1. 通用约定

### 1.1 基础信息

| 项目 | 约定 |
| --- | --- |
| Java REST 前缀 | `/api/v1` |
| Java 内部 API 前缀 | `/internal/v1`（仅容器网络内可达） |
| Python API 前缀 | `/api/v1` |
| 传输 | HTTPS（生产）/ HTTP（本地） |
| 编码 | UTF-8 |
| JSON 字段 | `camelCase` |
| 时间格式 | `yyyy-MM-dd HH:mm:ss`，时区 `Asia/Shanghai` |
| 文件上传 | `multipart/form-data` |
| 接口文档 | Springdoc OpenAPI，路径 `/swagger-ui.html`（仅本地开启） |

### 1.2 请求头

| 请求头 | 必填 | 说明 |
| --- | --- | --- |
| `Authorization` | 是（登录除外） | `Bearer {accessToken}` |
| `X-Trace-Id` | 否 | 客户端链路 ID；为空时服务端生成 |
| `X-Internal-Token` | 内部 API 必填 | 服务间共享令牌 |
| `X-Actor-User-Id` | 内部 API 必填 | 代表执行的操作人 ID，由 Java 重新鉴权 |

### 1.3 统一响应

```json
{
  "code": 0,
  "message": "success",
  "data": {},
  "traceId": "b1f0c7d2e9a34f5c",
  "timestamp": "2026-12-05 10:42:11"
}
```

- `code = 0` 表示成功；非 0 为业务错误码。
- HTTP 状态码与业务码同时表达结果：成功 200/201，参数错误 400，未认证 401，无权限 403，不存在 404，冲突 409，限流 429，依赖不可用 503，内部错误 500。
- 生产环境不返回堆栈、SQL、内部地址。

### 1.4 分页

请求参数：

| 参数 | 类型 | 默认 | 约束 |
| --- | --- | --- | --- |
| `pageNum` | int | 1 | ≥ 1 |
| `pageSize` | int | 20 | 1–100 |

响应 `data`：

```json
{
  "list": [],
  "total": 0,
  "pageNum": 1,
  "pageSize": 20
}
```

### 1.5 幂等

- `POST /api/v1/tickets` 支持可选请求头 `Idempotency-Key`（UUID）。服务端以 `northstar:idem:ticket:{userId}:{key}` 缓存 5 分钟，重复提交返回首次结果。
- MQ 消费幂等由 `sys_mq_consume_log` 保证，不依赖 HTTP 幂等键。

### 1.6 鉴权与权限

- 除 `POST /auth/login`、`POST /auth/refresh`、健康检查外，所有接口需要 JWT。
- 接口权限在方法上声明需要的权限码；数据范围在 Service 层拼装。
- 前端不传身份信息；服务端从令牌解析用户 ID。

## 2. 错误码

| 业务码 | HTTP | 含义 | 处理建议 |
| --- | --- | --- | --- |
| 0 | 200/201 | 成功 | — |
| 40001 | 400 | 参数校验失败（含上传超过服务端大小限制） | 返回字段级错误 |
| 40101 | 401 | 未登录或令牌无效 | 跳转登录 |
| 40102 | 401 | 令牌已过期 | 尝试刷新后重试 |
| 40301 | 403 | 无操作权限 | 提示无权限 |
| 40302 | 403 | 超出数据权限范围 | 提示无权限 |
| 40401 | 404 | 资源不存在 | 提示并返回列表 |
| 40501 | 405 | 请求方法不支持 | 前端修正 |
| 40901 | 409 | 状态冲突（非法流转/乐观锁失败） | 刷新后重试 |
| 40902 | 409 | 唯一约束冲突 | 提示已存在 |
| 42201 | 422 | 业务规则不满足 | 展示具体原因 |
| 42901 | 429 | 请求过于频繁 | 提示稍后再试 |
| 50000 | 500 | 系统内部错误 | 提示并上报 traceId |
| 50301 | 503 | AI/Agent 服务不可用 | 降级提示，不影响工单主流程 |
| 50302 | 503 | 其他依赖服务不可用 | 提示稍后再试 |

参数校验失败示例：

```json
{
  "code": 40001,
  "message": "参数校验失败",
  "data": {
    "title": "标题长度需在 10-200 之间"
  },
  "traceId": "b1f0c7d2e9a34f5c",
  "timestamp": "2026-12-05 10:42:11"
}
```

## 3. 认证

### 3.1 登录

`POST /api/v1/auth/login`

```json
{
  "username": "admin",
  "password": "********"
}
```

响应：

```json
{
  "code": 0,
  "message": "success",
  "data": {
    "accessToken": "eyJhbGciOi...",
    "refreshToken": "eyJhbGciOi...",
    "expiresIn": 1800,
    "user": {
      "id": 1,
      "username": "admin",
      "realName": "林知远",
      "avatarUrl": null,
      "departmentId": 1,
      "departmentName": "信息技术部",
      "roles": [{ "code": "ADMIN", "name": "系统管理员" }]
    }
  },
  "traceId": "b1f0c7d2e9a34f5c",
  "timestamp": "2026-12-05 10:42:11"
}
```

规则：账号不存在与密码错误返回同一提示；连续失败 5 次/分钟按 IP 限流；禁用账号返回 `42201`。

### 3.2 刷新令牌

`POST /api/v1/auth/refresh`

```json
{ "refreshToken": "eyJhbGciOi..." }
```

响应同登录（不返回用户信息可省略 `user`）。刷新令牌一次性轮换：旧 `jti` 立即失效。

### 3.3 注销

`POST /api/v1/auth/logout`，请求体 `{ "refreshToken": "..." }`。服务端删除刷新令牌并把当前访问令牌 `jti` 放入黑名单（TTL 为剩余有效期）。

### 3.4 当前用户

`GET /api/v1/auth/me`

```json
{
  "code": 0,
  "message": "success",
  "data": {
    "id": 2,
    "username": "zhouqm",
    "realName": "周启明",
    "avatarUrl": null,
    "department": { "id": 1, "name": "信息技术部" },
    "roles": [{ "code": "ENGINEER", "name": "IT 服务工程师" }],
    "permissions": ["ticket:read", "ticket:read:pool", "ticket:assign", "..."],
    "dataScope": "SELF"
  },
  "traceId": "...",
  "timestamp": "2026-12-05 10:42:11"
}
```

### 3.5 修改密码

`PUT /api/v1/auth/password`

```json
{ "oldPassword": "********", "newPassword": "********" }
```

修改成功后该用户所有刷新令牌失效。

## 4. 组织与权限

### 4.1 用户

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/system/users` | `system:user:manage` | 分页查询，支持 `keyword`、`departmentId`、`status`、`roleId` |
| POST | `/system/users` | `system:user:manage` | 创建用户 |
| GET | `/system/users/{id}` | `system:user:manage` | 详情（含角色） |
| PUT | `/system/users/{id}` | `system:user:manage` | 修改姓名、邮箱、手机、部门、职位 |
| PUT | `/system/users/{id}/status` | `system:user:manage` | 启用/禁用 |
| PUT | `/system/users/{id}/roles` | `system:user:manage` | 覆盖式设置角色 |
| POST | `/system/users/{id}/reset-password` | `system:user:manage` | 重置密码，返回一次性初始密码 |
| DELETE | `/system/users/{id}` | `system:user:manage` | 逻辑删除；禁止删除自己与最后一名管理员 |

创建请求：

```json
{
  "username": "zhouqm",
  "realName": "周启明",
  "password": "********",
  "email": "zhouqm@example.com",
  "phone": "13800000000",
  "departmentId": 1,
  "jobTitle": "IT 服务工程师",
  "roleIds": [2]
}
```

规则：用户名唯一；密码 8–32 位且包含字母与数字；邮箱为空时存 NULL。

### 4.2 部门

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/system/departments/tree` | 登录即可 | 部门树 |
| POST | `/system/departments` | `system:department:manage` | 创建 |
| PUT | `/system/departments/{id}` | `system:department:manage` | 修改名称、排序、负责人 |
| DELETE | `/system/departments/{id}` | `system:department:manage` | 逻辑删除；有子部门或用户时返回 `42201` |

### 4.3 角色与权限

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/system/roles` | `system:role:manage` | 分页/全量角色 |
| POST | `/system/roles` | `system:role:manage` | 创建角色 |
| PUT | `/system/roles/{id}` | `system:role:manage` | 修改名称、描述、数据范围 |
| DELETE | `/system/roles/{id}` | `system:role:manage` | 内置角色不可删除；有用户关联时拒绝 |
| GET | `/system/roles/{id}` | `system:role:manage` | 详情含权限 ID |
| PUT | `/system/roles/{id}/permissions` | `system:role:manage` | 覆盖式设置权限 |
| GET | `/system/permissions/tree` | `system:permission:read` | 权限树 |

角色变更后，服务端在事务提交后删除受影响用户的权限缓存。

### 4.4 系统配置与审计

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/system/configs` | `system:config:manage` | 配置列表 |
| PUT | `/system/configs` | `system:config:manage` | 批量更新 |
| GET | `/system/audit-logs` | `system:audit:read` | 分页查询，支持操作人、动作、资源、时间范围 |
| GET | `/system/mq/dead-letters` | `system:mq:manage` | 死信消息分页，支持 `status` 与 `keyword` |
| POST | `/system/mq/dead-letters/{id}/replay` | `system:mq:manage` | 按原始路由键重放 |
| POST | `/system/mq/dead-letters/{id}/ignore` | `system:mq:manage` | 标记忽略 |

死信说明：

- 消费失败重试 3 次（1s/2s/4s）后由 `RepublishMessageRecoverer` 转入死信交换机，`DeadLetterConsumer` 把原始报文落库到 `sys_dead_letter_message`。
- 死信消费者使用原生 `MessageListener` 直接读取报文，不经过 Jackson 转换：进入死信的报文本身可能不是合法 JSON，转换失败会导致处理逻辑根本不被执行。
- 死信队列自身消费失败时不再转发到死信交换机（否则会形成 `dead.q → dlx → dead.q` 的无限重投），改为记录 ERROR 日志并把消息移出队列。
- 状态取值 `PENDING` / `REPLAYED` / `IGNORED` / `FAILED`；只允许对 `PENDING`、`FAILED` 重放。
- 重放使用原始交换机与路由键、原始报文投递；因为消费端幂等基于 `sys_mq_consume_log`，重复投递不会产生重复通知。
- 缺少原始路由键（消息不是经重试耗尽进入死信）时拒绝重放并提示人工排查。

批量更新请求：

```json
{
  "items": [
    { "configKey": "ai.auto_triage.enabled", "configValue": "true", "valueType": "BOOLEAN" },
    { "configKey": "ticket.default_priority", "configValue": "MEDIUM", "valueType": "STRING" }
  ]
}
```

## 5. 工单

### 5.1 创建工单

`POST /api/v1/tickets`，权限 `ticket:create`。

```json
{
  "title": "研发环境无法连接内部 Git 服务",
  "description": "浏览器访问代码仓库地址时连接超时，已切换网络并重新登录，问题仍然存在。",
  "type": "INCIDENT",
  "priority": "HIGH"
}
```

响应 `201`：

```json
{
  "code": 0,
  "message": "success",
  "data": {
    "id": 1001,
    "ticketNo": "INC-202612-0001",
    "status": "PENDING_ASSIGN",
    "priority": "HIGH",
    "createdAt": "2026-12-05 10:42:11"
  },
  "traceId": "...",
  "timestamp": "2026-12-05 10:42:11"
}
```

规则：

- `type`、`priority` 必须是枚举值；缺省优先级取系统配置。
- 申请人、部门由服务端从当前用户注入，忽略请求体中的同名字段。
- 附件需在工单创建后单独上传。

### 5.2 工单列表

`GET /api/v1/tickets`，权限 `ticket:read`，自动叠加数据范围。

| 参数 | 类型 | 说明 |
| --- | --- | --- |
| `keyword` | string | 工单号或标题模糊匹配 |
| `status` | string | 单个状态 |
| `type` | string | 工单类型 |
| `priority` | string | 优先级 |
| `assigneeId` | long | 处理人（管理端） |
| `applicantId` | long | 申请人（管理端筛选，不代表身份） |
| `departmentId` | long | 部门 |
| `slaStatus` | string | `NORMAL` / `AT_RISK` / `BREACHED` |
| `createdFrom` / `createdTo` | datetime | 创建时间范围 |
| `pageNum` / `pageSize` | int | 分页 |
| `sortBy` | string | `createdAt` / `priority` / `updatedAt`，默认 `createdAt` |
| `sortOrder` | string | `asc` / `desc`，默认 `desc` |

列表项：

```json
{
  "id": 1001,
  "ticketNo": "INC-202612-0001",
  "title": "研发环境无法连接内部 Git 服务",
  "type": "INCIDENT",
  "priority": "HIGH",
  "status": "PROCESSING",
  "applicantName": "陈思远",
  "assigneeName": "周启明",
  "departmentName": "研发中心",
  "slaStatus": "AT_RISK",
  "createdAt": "2026-12-05 10:42:11",
  "updatedAt": "2026-12-05 11:03:20"
}
```

### 5.3 工单详情

`GET /api/v1/tickets/{id}`，权限 `ticket:read` + 数据范围校验。

```json
{
  "id": 1001,
  "ticketNo": "INC-202612-0001",
  "title": "研发环境无法连接内部 Git 服务",
  "description": "...",
  "type": "INCIDENT",
  "priority": "HIGH",
  "status": "PROCESSING",
  "source": "WEB",
  "issueCategory": "研发工具",
  "applicant": { "id": 5, "name": "陈思远", "departmentId": 3, "departmentName": "研发中心" },
  "assignee": { "id": 2, "name": "周启明" },
  "firstResponseAt": "2026-12-05 10:50:00",
  "firstResponseDueAt": "2026-12-05 11:42:11",
  "resolvedAt": null,
  "confirmedAt": null,
  "closedAt": null,
  "resolveDueAt": "2026-12-05 22:42:11",
  "slaStatus": "AT_RISK",
  "reopenCount": 0,
  "attachments": [
    { "id": 31, "fileName": "error.png", "fileSize": 20480, "contentType": "image/png" }
  ],
  "allowedActions": ["RESOLVE", "COMMENT", "UPLOAD_ATTACHMENT", "AI_ANALYZE"],
  "version": 2,
  "createdAt": "2026-12-05 10:42:11",
  "updatedAt": "2026-12-05 11:03:20"
}
```

`allowedActions` 由服务端根据状态机、权限与归属计算，前端据此渲染按钮；前端不得自行推断。

取值：`ASSIGN`、`CLAIM`、`START`、`RESOLVE`、`CONFIRM`、`REOPEN`、`REJECT`、`CLOSE`、`CANCEL`、`EDIT`、`COMMENT`、`UPLOAD_ATTACHMENT`、`AI_ANALYZE`、`AI_ADOPT`。

### 5.4 编辑工单

`PUT /api/v1/tickets/{id}`，权限 `ticket:update`（申请人）或 `ticket:priority:update`（工程师）。

```json
{
  "title": "研发环境无法连接内部 Git 服务",
  "description": "补充：已确认 VPN 正常。",
  "type": "INCIDENT",
  "priority": "URGENT"
}
```

规则：申请人仅可在 `PENDING_ASSIGN`、`REJECTED` 修改标题/描述/类型；工程师只能修改优先级与问题分类；每次修改写历史。

### 5.5 状态动作

所有动作成功返回最新的工单详情（结构同 5.3）。请求体可选 `expectedVersion`：传入时与数据库版本比对，不一致直接返回 `40901`；不传时由服务端按数据库当前版本执行乐观锁，冲突同样返回 `40901`。

| 方法 | 路径 | 权限 | 请求体 | 说明 |
| --- | --- | --- | --- | --- |
| POST | `/tickets/{id}/assign` | `ticket:assign` | `{ "assigneeId": 2, "remark": "转研发工具支持" }` | 分派/改派，目标状态待处理 |
| POST | `/tickets/{id}/claim` | `ticket:read:pool` + `ticket:accept` | `{}` | 从待分派池领取 |
| POST | `/tickets/{id}/start` | `ticket:accept` | `{}` | 受理，记录首次响应 |
| POST | `/tickets/{id}/resolve` | `ticket:resolve` | `{ "solution": "已重置 DNS 配置并验证恢复。" }` | 提交解决方案 |
| POST | `/tickets/{id}/confirm` | `ticket:confirm` | `{ "comment": "已恢复，谢谢" }` | 申请人确认解决 |
| POST | `/tickets/{id}/reopen` | `ticket:reopen` | `{ "reason": "问题再次出现" }` | 退回到待分派 |
| POST | `/tickets/{id}/reject` | `ticket:reject` | `{ "reason": "不属于 IT 支持范围" }` | 驳回 |
| POST | `/tickets/{id}/close` | `ticket:close` | `{ "remark": "用户长期未响应，归档" }` | 关闭 |
| POST | `/tickets/{id}/cancel` | `ticket:cancel` | `{ "reason": "已自行解决" }` | 申请人撤销 |

非法流转返回 `40901`；无归属权限返回 `40302`；原因类字段为空返回 `40001`。

不提供通用 `PATCH /tickets/{id}/status`，避免绕过状态机与守卫条件。

### 5.6 评论

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/tickets/{id}/comments` | `ticket:read` | 分页；普通员工自动过滤内部评论 |
| POST | `/tickets/{id}/comments` | `ticket:comment` | `{ "content": "…", "internal": false }`，内部评论需 `ticket:comment:internal` |
| DELETE | `/tickets/comments/{commentId}` | 评论作者或 `ticket:close` | 逻辑删除，写历史 |

### 5.7 操作历史

`GET /api/v1/tickets/{id}/history?pageNum=1&pageSize=50`，按时间正序或倒序由 `sortOrder` 控制，默认正序。

```json
{
  "id": 9001,
  "action": "ASSIGN",
  "fromStatus": "PENDING_ASSIGN",
  "toStatus": "PENDING_PROCESS",
  "operatorId": 1,
  "operatorType": "USER",
  "operatorName": "林知远",
  "fromAssigneeId": null,
  "toAssigneeId": 2,
  "remark": "转研发工具支持",
  "createdAt": "2026-12-05 10:45:00"
}
```

### 5.8 附件

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/tickets/{id}/attachments` | `ticket:attachment` + 工单可见 | multipart，字段名 `file`，单文件 ≤ 10MB，单工单 ≤ 5 个 |
| GET | `/tickets/attachments/{attachmentId}/download` | `ticket:read` + 工单可见 | 以 `Content-Disposition: attachment` 流式下载 |
| DELETE | `/tickets/attachments/{attachmentId}` | `ticket:attachment` + 上传者或全局数据范围 | 逻辑删除，物理文件保留 |

工单进入终态（`CLOSED` / `CANCELLED`）后不再允许上传或删除附件。允许的扩展名：
`pdf / docx / xlsx / pptx / zip / png / jpg / jpeg / gif / txt / md / csv / log`，
服务端会校验 MIME 一致性与文件头魔数，服务端文件名统一用 UUID，存储路径不含用户输入。

上传失败统一返回 `40001`：扩展名不支持、MIME 与扩展名不一致、文件头魔数不匹配、
超过业务上限 10MB，以及超过 Spring multipart 上限（20MB，`MaxUploadSizeExceededException`）
都会给出可读原因，不会落到 `50000`。单工单第 6 个附件返回 `42201`，工单终态返回 `40301`。

上传响应即单条附件对象（`201`）：

```json
{
  "id": 71,
  "fileName": "error-screenshot.png",
  "fileSize": 148230,
  "contentType": "image/png",
  "uploaderId": 3,
  "uploaderName": "陈思远",
  "createdAt": "2026-12-05 10:40:00",
  "canDelete": true
}
```

工单详情中的 `attachments` 使用同一结构，`canDelete` 由服务端按“上传者本人或全局数据范围 + 工单未结束”计算。

### 5.9 AI 分析

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/tickets/{id}/ai/analyze` | `ticket:ai:analyze` | 提交异步分析，返回 `202 { "taskId": 501, "taskNo": "TASK-20261205-000001" }` |
| GET | `/tickets/{id}/ai/suggestions` | `ticket:read` | 建议列表（分类、优先级、诊断） |
| POST | `/tickets/{id}/ai/suggestions/{suggestionId}/adopt` | `ticket:ai:adopt` | 采纳建议，写入 `issueCategory` / `priority` 或处理记录 |

建议对象：

```json
{
  "id": 601,
  "type": "CLASSIFY",
  "content": {
    "suggestedType": "INCIDENT",
    "suggestedPriority": "HIGH",
    "issueCategory": "研发工具",
    "reason": "影响研发代码提交，涉及内部 Git 服务不可达"
  },
  "confidence": 0.87,
  "adopted": false,
  "createdAt": "2026-12-05 10:44:00"
}
```

前端轮询 `GET /tickets/{id}/ai/suggestions`（2 秒一次，最多 30 秒）；也可由 `ticket.created` 异步预生成。采纳 `DIAGNOSIS` 类型建议时，服务端写入一条内部评论（`type = COMMENT`、`internal = true`），不直接修改工单描述。

去重与降级规则：

- `ticket.created` 自动预生成前会检查 1 小时内未采纳的 `CLASSIFY` 建议，避免重复生成。
- `POST /tickets/{id}/ai/analyze` 属于显式请求，**不受上述去重限制**，只要任务处于可执行状态就会执行，避免任务永久停留在 `PENDING`。
- 模型不可用或输出未通过枚举校验时，分诊结果回退为关键词规则，`content.reason` 以「规则建议」开头；此时任务仍为 `SUCCESS`，工单主流程不受影响。

### 5.10 可选处理人

`GET /api/v1/tickets/assignees`，权限 `ticket:assign`。返回启用且拥有 `ENGINEER` 角色的用户，按当前未关闭工单数升序，供分派下拉使用。

```json
{
  "code": 0,
  "message": "success",
  "data": {
    "list": [
      { "id": 2, "name": "周启明", "departmentName": "信息技术部", "activeTicketCount": 3 }
    ]
  },
  "traceId": "...",
  "timestamp": "2026-12-05 10:42:11"
}
```

不返回邮箱、手机号等敏感字段。

## 6. 知识库

### 6.1 文档

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/knowledge/documents` | `knowledge:document:manage` | multipart：`file`、`title`、`categoryId` |
| GET | `/knowledge/documents` | `knowledge:read` | 分页，支持 `keyword`、`categoryId`、`parseStatus`、`enabled` |
| GET | `/knowledge/documents/{id}` | `knowledge:read` | 详情 |
| PUT | `/knowledge/documents/{id}` | `knowledge:document:manage` | 修改标题、分类 |
| DELETE | `/knowledge/documents/{id}` | `knowledge:document:manage` | 逻辑删除并清理向量 |
| PUT | `/knowledge/documents/{id}/enabled` | `knowledge:document:manage` | `{ "enabled": false }` |
| POST | `/knowledge/documents/{id}/reparse` | `knowledge:document:manage` | 重新解析，版本 +1 |

上传响应 `202`：

```json
{ "code": 0, "message": "success", "data": { "id": 21, "parseStatus": "UPLOADED" } }
```

文档详情包含 `chunkCount`、`parseStatus`、`parseError`、`parsedAt`、`enabled`，不返回切片正文。

### 6.2 分类

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/knowledge/categories/tree` | `knowledge:read` |
| POST | `/knowledge/categories` | `knowledge:category:manage` |
| PUT | `/knowledge/categories/{id}` | `knowledge:category:manage` |
| DELETE | `/knowledge/categories/{id}` | `knowledge:category:manage` |

### 6.3 检索调试

`POST /api/v1/knowledge/search`，权限 `knowledge:search`。

```json
{ "query": "VPN 连接不上", "topK": 5, "categoryIds": [2], "scoreThreshold": 0.3 }
```

响应：

```json
{
  "list": [
    {
      "documentId": 21,
      "documentTitle": "企业 VPN 使用与故障排查",
      "chunkIndex": 3,
      "score": 0.82,
      "snippet": "检查客户端版本与账号状态……"
    }
  ]
}
```

## 7. AI 会话

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/ai/conversations` | `ai:chat` | 创建会话 `{ "title": null, "mode": "AUTO" }` |
| GET | `/ai/conversations` | `ai:conversation:read` | 本人会话列表 |
| GET | `/ai/conversations/{id}` | `ai:conversation:read` | 会话详情 |
| GET | `/ai/conversations/{id}/messages` | `ai:conversation:read` | 分页，`beforeId` 向前翻页 |
| POST | `/ai/conversations/{id}/messages` | `ai:chat` | 发送消息并同步返回回答 |
| DELETE | `/ai/conversations/{id}` | `ai:chat` | 逻辑删除 |

发送消息请求：

```json
{ "content": "公司 VPN 连接不上，应该怎么处理？", "ticketId": null }
```

响应：

```json
{
  "code": 0,
  "message": "success",
  "data": {
    "userMessageId": 3001,
    "assistantMessageId": 3002,
    "content": "根据《企业 VPN 使用与故障排查》，建议先确认……",
    "citations": [
      { "documentId": 21, "documentTitle": "企业 VPN 使用与故障排查", "chunkIndex": 3, "score": 0.82 }
    ],
    "modelName": "deepseek-flash",
    "latencyMs": 2350,
    "runNo": "RUN-20261205-000001",
    "degraded": false
  },
  "traceId": "...",
  "timestamp": "2026-12-05 10:42:11"
}
```

规则：

- 会话归属校验；操作他人会话返回 `40302`。
- AI 服务不可用时返回 `50301`，不写入 assistant 消息。
- `degraded = true` 表示使用了降级回复（无知识命中或模型失败），前端需明确提示。
  - 无知识命中但模型正常：`modelName` 仍为真实模型，回答基于模型自身知识。
  - 模型调用失败回退模板回答：`modelName` 返回 `mock`，不冒用真实模型名。
- 回答中的“建议”不得表述为已执行操作。

## 8. Agent 工作流

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/agent/workflows` | `agent:workflow:read` | 工作流列表 |
| GET | `/agent/workflows/{id}` | `agent:workflow:read` | 详情（含图结构与版本） |
| POST | `/agent/workflows` | `agent:workflow:manage` | 创建（首版仅支持内置模板） |
| PUT | `/agent/workflows/{id}` | `agent:workflow:manage` | 修改名称、超时、重试 |
| PUT | `/agent/workflows/{id}/status` | `agent:workflow:manage` | `{ "status": "PUBLISHED" }` |
| POST | `/agent/workflows/{id}/run` | `agent:run:execute` | 触发运行，返回 `202 { "runNo": "..." }` |
| GET | `/agent/runs` | `agent:workflow:read` | 运行记录分页，支持工作流、状态、业务 ID、时间 |
| GET | `/agent/runs/{runNo}` | `agent:workflow:read` | 运行详情 |
| GET | `/agent/runs/{runNo}/steps` | `agent:workflow:read` | 节点列表，按 `seq` 升序 |

运行详情包含输入输出摘要、状态、耗时、`traceId`、错误摘要；节点记录包含节点类型、耗时、token 用量。敏感内容（完整提示词、密钥）不返回。

## 9. 通知

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/notifications?unreadOnly=false` | 本人通知分页 |
| GET | `/notifications/unread-count` | 未读数 `{ "count": 3 }` |
| POST | `/notifications/{id}/read` | 标记已读，非本人返回 `40302` |
| POST | `/notifications/read-all` | 全部已读 |

## 10. 工作台

`GET /api/v1/dashboard/summary`，登录即可访问。服务端按当前用户权限返回可用字段，无权限的字段返回 `null` 或空数组，前端不做权限推断。

```json
{
  "myOpenTickets": 3,
  "myPendingConfirm": 1,
  "poolTickets": null,
  "assignedToMe": null,
  "slaAtRisk": null,
  "recentTickets": [
    {
      "id": 1001,
      "ticketNo": "INC-202612-0001",
      "title": "研发环境无法连接内部 Git 服务",
      "status": "PROCESSING",
      "priority": "HIGH",
      "createdAt": "2026-12-05 10:42:11"
    }
  ],
  "global": null
}
```

| 字段 | 说明 | 所需权限 |
| --- | --- | --- |
| `myOpenTickets` | 本人申请且未关闭/未撤销的工单数 | 登录 |
| `myPendingConfirm` | 本人申请且待确认的工单数 | 登录 |
| `poolTickets` | 待分派池数量 | `ticket:read:pool` |
| `assignedToMe` | 本人待处理与处理中的工单数 | `ticket:accept` |
| `slaAtRisk` | 可见范围内临期或已超时的工单数 | `analytics:view` 或 `ticket:assign` |
| `recentTickets` | 最近 5 条可见工单 | 登录 |
| `global` | 全局概览，结构同 `/analytics/overview` | `analytics:view` |

所有数值来自实时聚合，无数据时返回 0，不使用演示数据填充。

## 11. 服务分析

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/analytics/overview?range=7d` | `analytics:view` | 概览指标 |
| GET | `/analytics/tickets/trend?range=30d&granularity=day` | `analytics:view` | 趋势 |
| GET | `/analytics/tickets/distribution?dimension=status&range=30d` | `analytics:view` | 分布：`status`/`type`/`priority`/`department` |
| GET | `/analytics/sla?range=30d` | `analytics:view` | SLA 达成与超时 |
| GET | `/analytics/ai?range=30d` | `analytics:view` | AI 建议、采纳率、工作流成功率 |
| GET | `/analytics/export?range=30d` | `analytics:export` | 导出聚合指标 CSV |

导出说明：

- 只导出聚合指标（元数据、概览、SLA、状态/类型/优先级分布、按日趋势），不含工单明细，避免通过导出绕过列表的数据范围限制。
- 响应为 `text/csv;charset=UTF-8`，内容带 UTF-8 BOM，`Content-Disposition` 提供 RFC 5987 文件名，如 `northstar-analytics-近30天-20261208143000.csv`。
- 以 `=`、`+`、`-`、`@` 开头的取值会补前导单引号，防止在表格软件中被当成公式执行。
- 方法级 `@PreAuthorize` 覆盖类级 `analytics:view`：只有 `analytics:view` 没有 `analytics:export` 时返回 `40301`。

`range` 取值 `7d`、`30d`、`90d`，最大 90 天。数据为真实聚合；无数据时返回 0 或空数组，`slaRate` 允许为 `null`。

概览响应示例：

```json
{
  "totalTickets": 128,
  "openTickets": 24,
  "avgFirstResponseMinutes": 18.5,
  "avgResolveHours": 3.6,
  "slaRate": 0.964,
  "slaBreachedCount": 5,
  "aiSuggestionCount": 76,
  "aiAdoptionRate": 0.736
}
```

## 12. 内部 API（Python → Java）

前缀 `/internal/v1`，必须携带 `X-Internal-Token` 与 `X-Actor-User-Id`；不对外网暴露。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/internal/v1/health` | 内部健康检查 |
| GET | `/internal/v1/tickets/{ticketId}` | 按操作人权限返回工单摘要与描述 |
| GET | `/internal/v1/tickets/{ticketId}/history?limit=20` | 最近历史 |
| GET | `/internal/v1/tickets/{ticketId}/comments?includeInternal=false` | 评论摘要 |
| GET | `/internal/v1/users/{userId}/brief` | 姓名、部门、角色编码（不含联系方式） |
| POST | `/internal/v1/knowledge/documents/{documentId}/parse-result` | Python 回写解析结果 |
| POST | `/internal/v1/agent/runs` | Python 回写工作流运行与节点记录 |

权限规则：内部 API 不代表“超级权限”。Java 按 `X-Actor-User-Id` 重新加载权限与数据范围，越权返回 `40302`；`X-Internal-Token` 错误返回 `40101`。

回写接口的身份约定（Phase 4 补充）：

- `POST /internal/v1/knowledge/documents/{documentId}/parse-result` 与 `POST /internal/v1/agent/runs` 同样必须携带 `X-Internal-Token` 与 `X-Actor-User-Id`：解析回写使用**文档上传人 ID**（即索引 metadata 中的 `uploadedBy`），运行回写使用**触发人 ID**（Python 从 `userContext.userId` 取值）。Java 以该用户重新加载权限快照，仅用于身份校验与审计留痕，不额外授予业务权限。
- `/internal/v1/**` 的**全部路径**（含 `/internal/v1/health`）都要求这两个请求头，缺失或非法一律 `40101`，不会执行业务查询。
- 这些回调接口只供 Python 服务调用，不是用户接口：前端与外部客户端不应直接访问；生产环境必须通过内网或网关限制来源。
- 解析回写按 `version` 幂等：版本与当前文档一致才更新解析状态，版本过期时返回成功但忽略写入，避免旧任务覆盖新版本。

工单摘要响应示例：

```json
{
  "id": 1001,
  "ticketNo": "INC-202612-0001",
  "title": "研发环境无法连接内部 Git 服务",
  "description": "...",
  "type": "INCIDENT",
  "priority": "HIGH",
  "status": "PROCESSING",
  "applicantName": "陈思远",
  "assigneeName": "周启明",
  "createdAt": "2026-12-05 10:42:11"
}
```

解析结果回写：

```json
{
  "documentId": 21,
  "version": 1,
  "status": "PARSED",
  "chunkCount": 18,
  "parseError": null
}
```

工作流运行回写：

```json
{
  "runNo": "RUN-20261205-000001",
  "workflowCode": "it_triage",
  "workflowVersion": 1,
  "status": "SUCCESS",
  "traceId": "b1f0c7d2e9a34f5c",
  "input": { "question": "VPN 连接不上" },
  "output": { "answer": "...", "citations": [] },
  "startedAt": "2026-12-05 10:42:11",
  "finishedAt": "2026-12-05 10:42:14",
  "durationMs": 3100,
  "steps": [
    { "nodeName": "intent", "nodeType": "LLM", "seq": 1, "status": "SUCCESS", "durationMs": 800, "tokenUsage": 320 }
  ]
}
```

## 13. Python 服务 API（Java → Python）

前缀 `/api/v1`。所有请求携带 `X-Trace-Id`；Python 不需理解 JWT。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/health` | 健康状态：`ok` / `degraded`，含 Qdrant 与模型配置状态 |
| POST | `/documents/index` | multipart：`file`、`metadata`（JSON 字符串） |
| POST | `/documents/{documentId}/metadata` | `{ "enabled": true }` 同步 Qdrant payload |
| DELETE | `/documents/{documentId}?version=1` | 删除指定版本向量 |
| POST | `/rag/search` | `{ "query": "...", "topK": 5, "categoryIds": [], "scoreThreshold": 0.3 }` |
| POST | `/triage` | `{ "ticketId": 1001, "title": "...", "description": "...", "type": "INCIDENT" }` |
| POST | `/chat` | `{ "conversationId": 1, "messages": [], "userContext": {}, "ticketId": null, "traceId": "..." }` |
| POST | `/chat/stream` | 与 `/chat` 同请求体，返回 SSE 流；事件见 13.1 |
| POST | `/agent/runs` | `{ "workflowCode": "it_triage", "input": {}, "userContext": {}, "traceId": "...", "callbackUrl": "..." }` |

`metadata` 字段：

```json
{
  "documentId": 21,
  "title": "企业 VPN 使用与故障排查",
  "docType": "PDF",
  "categoryId": 2,
  "version": 1,
  "callbackUrl": "http://backend-java:8080/internal/v1/knowledge/documents/21/parse-result"
}
```

检索响应：

```json
{
  "code": 0,
  "data": {
    "chunks": [
      { "documentId": 21, "documentTitle": "企业 VPN 使用与故障排查", "chunkIndex": 3, "score": 0.82, "content": "……" }
    ]
  },
  "traceId": "..."
}
```

Triage 响应：

```json
{
  "code": 0,
  "data": {
    "suggestedType": "INCIDENT",
    "suggestedPriority": "HIGH",
    "issueCategory": "研发工具",
    "confidence": 0.87,
    "reason": "影响代码提交，涉及内部服务不可达",
    "modelName": "deepseek-flash",
    "latencyMs": 1200,
    "degraded": false
  },
  "traceId": "..."
}
```

约定：

- Python 统一响应 `{code, message, data, traceId}`；`code = 0` 成功。
- 模型 Key 缺失时 `/health` 返回 `degraded`，`/chat` 返回可读的降级回复，不返回 500。
- `/documents/index` 是**同步**接口：解析、切片、向量写入在请求内完成，成功时返回 **HTTP 200**，`data` 为 `{documentId, version, status, chunkCount, parseError}`（`status` 取值 `PARSED` / `FAILED`）。解析失败（文件内容不可读）同样返回 200 并由 `status=FAILED` 表达；Qdrant 等依赖不可用返回 `503`（`50302`），由 Java 侧重试。索引完成后 Python 另行调用 Java 内部回调写入解析状态，因此 HTTP 状态不代表回调已成功。
- `/agent/runs` 立即返回 **202**（`data = {runNo, status: "PENDING"}`），实际执行与回写由后台任务完成。

### 13.1 `/api/v1/chat/stream` SSE 事件

响应头 `Content-Type: text/event-stream`，事件顺序固定为 `message`* → `citation`* → `done`；发生异常时**先** `error` 再 `done`。

| event | data | 说明 |
| --- | --- | --- |
| `message` | `{ "delta": "根据" }` | 回答增量文本 |
| `citation` | `{ "documentId": 21, "documentTitle": "...", "chunkIndex": 3, "score": 0.82 }` | 引用来源 |
| `done` | `{ "assistantMessageId": null, "runNo": "RUN-...", "degraded": false }` | 结束；Python 侧 `assistantMessageId` 恒为 `null`，由 Java 转发时替换为真实消息 ID |
| `error` | `{ "code": 50301, "message": "AI 服务暂时不可用，请稍后重试" }` | 执行失败，随后必然紧跟 `done` |

`message` 事件在模型生成过程中逐 token 下发（LangGraph `stream_mode=messages`）；模板回答或降级回答没有 token 流时，按 16 字符切分最终回答后补发，事件顺序不变。

Python 的 `done` 事件还可能携带 `modelName`、`tokenUsage {prompt, completion}`、`content` 与 `citations` 等可选字段，Java 端按需解析并忽略缺失字段。

## 14. 异步事件

### 14.1 信封

```json
{
  "messageId": "8c1f0b9e-3a4d-4c2b-9f1e-2d7a6b5c4e3f",
  "eventType": "ticket.created",
  "eventVersion": 1,
  "occurredAt": "2026-12-05T10:42:11+08:00",
  "traceId": "b1f0c7d2e9a34f5c",
  "producer": "backend-java",
  "payload": {}
}
```

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| messageId | string | 是 | 全局唯一，消费幂等键 |
| eventType | string | 是 | 事件类型，同时作为 routing key |
| eventVersion | int | 是 | 事件版本，结构变更时递增 |
| occurredAt | string | 是 | ISO-8601 带时区 |
| traceId | string | 是 | 链路 ID |
| producer | string | 是 | 生产方标识 |
| payload | object | 是 | 业务负载 |

### 14.2 事件清单

| eventType | 触发时机 | payload 关键字段 |
| --- | --- | --- |
| `ticket.created` | 工单创建事务提交后 | ticketId、ticketNo、title、description、type、priority、applicantId、departmentId、createdAt |
| `ticket.assigned` | 分派成功 | ticketId、ticketNo、fromAssigneeId、toAssigneeId、operatorId、remark |
| `ticket.status.changed` | 状态流转成功 | ticketId、ticketNo、fromStatus、toStatus、action、operatorId、operatorType、remark |
| `knowledge.document.uploaded` | 文档上传成功 | documentId、title、docType、categoryId、version、uploadedBy |
| `knowledge.document.deleted` | 文档删除或重新解析 | documentId、version、reason |

### 14.3 消费约定

- 消费组命名：`northstar-{模块}-{用途}`，写入 `sys_mq_consume_log.consumer_group`。
- 消息处理必须幂等，重复消息不能产生重复通知或重复 AI 建议。
- 失败重试 3 次后进入死信；死信保留原消息体，管理端可查看。
- 事件结构变更必须递增 `eventVersion`，消费端兼容旧版本至少一个迭代。

## 15. SSE 流式问答（Phase 4，已实现）

`POST /api/v1/ai/conversations/{id}/messages/stream`，`Accept: text/event-stream`。已实现：请求线程只做归属校验、参数校验与限流，读取 Python 流在独立线程池执行，`SseEmitter` 超时 60 秒。

| event | data | 说明 |
| --- | --- | --- |
| `message` | `{ "delta": "根据" }` | 增量文本 |
| `citation` | `{ "documentId": 21, "documentTitle": "...", "chunkIndex": 3 }` | 引用 |
| `done` | `{ "assistantMessageId": 3002, "runNo": "...", "degraded": false }` | 完成 |
| `error` | `{ "code": 50301, "message": "AI 服务暂不可用" }` | 错误，必须随后发送 `done` 并关闭连接 |

实现约束：异常必须先发送 `error` 事件再结束；客户端断开时服务端中断上游调用并记录日志；不得只关闭连接不发事件。

实现细节（与上文事件表一致，仅补充字段）：

- Java 原样转发 Python 的 `message` / `citation`；收到 Python `done` 后落库 assistant 消息，再发送带真实 `assistantMessageId` 的 `done`（同时带 `runNo` 与 `degraded`）。
- Python `done` 携带最终完整回答 `content` 时，Java 以终态内容覆盖已转发的增量后落库：模型中途失败被降级替换时，避免把半截回答写入数据库。
- 失败路径的 `done` 中 `assistantMessageId` 为 `null`，且不写入 assistant 消息；`runNo` 对应的运行记录置 `FAILED`。
- 客户端断开时不会补发 `error`，仅取消上游调用并把运行标记为取消原因，避免向已断开的连接写事件。
- 限流（42901）、越权（40302）等在建立流之前同步返回 JSON 错误，不会先开流再报错。

## 16. 版本与兼容

- URL 主版本 `/api/v1`，破坏性变更升级到 `/api/v2`。
- 新增响应字段视为兼容；删除字段、改变语义、收紧校验视为破坏性变更。
- 枚举新增值时，前端必须能展示未知值而不是渲染空白。
- OpenAPI 文档与实现同步更新，接口变更需在同一提交中修改本文档。

## 17. 实现状态（Phase 3 / Phase 4）

### 17.1 Phase 3 已实现（Java，`/api/v1`）

| 模块 | 已实现接口 |
| --- | --- |
| 认证 | `POST /auth/login`、`POST /auth/refresh`、`POST /auth/logout`、`GET /auth/me`、`PUT /auth/password` |
| 用户 | `GET/POST /system/users`、`GET/PUT/DELETE /system/users/{id}`、`PUT /{id}/status`、`PUT /{id}/roles`、`POST /{id}/reset-password` |
| 部门 | `GET /system/departments/tree`、`POST /system/departments`、`PUT/DELETE /system/departments/{id}` |
| 角色权限 | `GET/POST /system/roles`、`GET/PUT/DELETE /system/roles/{id}`、`PUT /{id}/permissions`、`GET /system/roles/options`、`GET /system/permissions/tree` |
| 配置审计 | `GET/PUT /system/configs`、`GET /system/audit-logs` |
| 工单 | `GET/POST /tickets`、`GET/PUT /tickets/{id}`、`GET /tickets/assignees`、9 个状态动作、`GET /tickets/{id}/history`、评论增删查 |
| 通知 | `GET /notifications`、`GET /notifications/unread-count`、`POST /notifications/{id}/read`、`POST /notifications/read-all` |
| 工作台统计 | `GET /dashboard/summary`、`GET /analytics/overview`、`/tickets/trend`、`/tickets/distribution`、`/sla` |

### 17.2 Phase 4 已实现

Java（`/api/v1`）：

| 模块 | 实际路径 | 备注 |
| --- | --- | --- |
| 知识分类 | `GET /knowledge/categories/tree`、`POST /knowledge/categories`、`PUT/DELETE /knowledge/categories/{id}` | 权限 `knowledge:read` / `knowledge:category:manage`；树结果走 Redis `northstar:kb:category:tree` |
| 知识文档 | `POST /knowledge/documents`（multipart `file`/`title`/`categoryId`，**202**）、`GET /knowledge/documents`、`GET /knowledge/documents/{id}`、`PUT /knowledge/documents/{id}`、`PUT /knowledge/documents/{id}/enabled`、`DELETE /knowledge/documents/{id}`、`POST /knowledge/documents/{id}/reparse` | 上传响应 `{id, parseStatus}`；重新解析与删除返回 `data=null` |
| 知识检索 | `POST /knowledge/search` | 权限 `knowledge:search`；5 秒超时调用 Python，依赖失败 `50302` |
| AI 会话 | `POST /ai/conversations`（**201**）、`GET /ai/conversations`、`GET /ai/conversations/{id}`、`DELETE /ai/conversations/{id}`、`GET /ai/conversations/{id}/messages`、`POST /ai/conversations/{id}/messages`、`POST /ai/conversations/{id}/messages/stream`（SSE） | 消息分页为 `{list, hasMore}`，见 17.3 “Phase 4 差异”第 1 条 |
| 工单 AI | `POST /tickets/{id}/ai/analyze`（**202**，`{taskId, taskNo}`）、`GET /tickets/{id}/ai/suggestions`、`POST /tickets/{id}/ai/suggestions/{suggestionId}/adopt` | 分析为异步任务，`ticket.created` 也会自动预生成；采纳 `CLASSIFY` 更新优先级/分类并写 `EDIT` 历史，采纳 `DIAGNOSIS` 写内部评论 |
| Agent 工作流 | `GET /agent/workflows`、`GET /agent/workflows/{id}`、`POST /agent/workflows`（**201**）、`PUT /agent/workflows/{id}`、`PUT /agent/workflows/{id}/status`、`POST /agent/workflows/{id}/run`（**202**，`{runNo}`）、`GET /agent/runs`、`GET /agent/runs/{runNo}`、`GET /agent/runs/{runNo}/steps` | 创建仅支持内置模板 `CHAT` / `TRIAGE`；运行状态 `PENDING/RUNNING/SUCCESS/FAILED/TIMEOUT/CANCELED` |
| AI 统计 | `GET /analytics/ai?range=7d\|30d\|90d` | 字段以 `AiMetricsVO` 为准，见 17.3 “Phase 4 差异”第 3 条 |

Java 内部 API（`/internal/v1`，需 `X-Internal-Token` + `X-Actor-User-Id`）：

| 实际路径 | 说明 |
| --- | --- |
| `GET /internal/v1/health` | 内部存活探针，不访问数据库；同样要求两个请求头 |
| `GET /internal/v1/tickets/{ticketId}` | 工单摘要，按 `X-Actor-User-Id` 重新判定可见性，越权 `40302` |
| `GET /internal/v1/tickets/{ticketId}/history?limit=20` | 最近历史 |
| `GET /internal/v1/tickets/{ticketId}/comments?includeInternal=false` | 评论摘要 |
| `GET /internal/v1/users/{userId}/brief` | `userId / name / departmentId / departmentName / roleCodes`，不含联系方式 |
| `POST /internal/v1/knowledge/documents/{documentId}/parse-result` | 解析结果回写，按 `version` 幂等 |
| `POST /internal/v1/agent/runs` | 运行与节点回写，按 `runNo` 幂等，终态不覆盖 |

Python（`/api/v1` 与 `/health`）：

| 实际路径 | 说明 |
| --- | --- |
| `GET /health` | `ok` / `degraded`，含 `embeddingProvider`、`embeddingModelConfigured`、`qdrantReachable` |
| `POST /documents/index` | **200**，同步解析并写入 Qdrant（见 13 节） |
| `POST /documents/{documentId}/metadata` | 同步启停到 Qdrant payload |
| `DELETE /documents/{documentId}?version=` | 删除向量（省略 `version` 时删除该文档全部版本） |
| `POST /rag/search` | 语义检索 |
| `POST /triage` | 分诊建议 |
| `POST /chat`、`POST /chat/stream` | 同步问答 / SSE 问答（事件见 13.1） |
| `POST /agent/runs` | 触发工作流，**202**，执行完成后回调 Java |

### 17.3 与本文档的差异

Phase 3 差异（沿用）：

1. 统一响应新增 `timestamp`（`yyyy-MM-dd HH:mm:ss`），与 1.3 节一致；分页 `data` 由 `PageResult` 输出 `list / total / pageNum / pageSize`。
2. `POST /tickets/{id}/reopen` 额外接受 `PENDING_CONFIRM`（用户退回处理），终态受 7 天 / 3 次限制。
3. `allowedActions` 包含状态动作与 `EDIT`、`COMMENT`、`UPLOAD_ATTACHMENT`；`AI_ANALYZE`、`AI_ADOPT` 由独立接口与前端权限码控制，不出现在 `allowedActions` 中。
4. 新增 `GET /system/roles/options`，供用户表单下拉使用。
5. 评论通知在评论接口内同步写站内通知；工单创建、分派、状态变更仍通过 MQ 异步处理。

Phase 4 差异（实际实现）：

1. `GET /ai/conversations/{id}/messages` 返回 `{ "list": [...], "hasMore": true }`，不是 `PageResult`：按 `id` 倒序取数后反转为正序，`hasMore` 表示是否还有更早的消息；参数为 `beforeId` 与 `pageSize`（无 `pageNum`）。
2. 消息对象字段为 `id / role / content / citations / modelName / promptTokens / completionTokens / latencyMs / createdAt`，`citations` 是存库时的 JSON 数组，不含 `snippet`。
3. `GET /analytics/ai` 的响应字段以 `AiMetricsVO` 为准：`suggestionCount / adoptedCount / adoptionRate / taskCount / taskSuccessRate / runCount / runSuccessRate`；比例在无分母时为 `null`（不是 0）。
4. 工单 AI 建议的 `content` 为**结构化 JSON 对象**（`suggestedType / suggestedPriority / issueCategory / reason`），`confidence` 为 `DECIMAL(4,3)`；建议 VO 只含 `id / type / content / confidence / adopted / createdAt`，不含 `adoptedBy`、`adoptedAt`。
5. `POST /ai/conversations` 返回 `201`，`POST /knowledge/documents`、`POST /tickets/{id}/ai/analyze`、`POST /agent/workflows/{id}/run` 返回 `202`；上传成功不代表已解析完成，需轮询文档详情。
6. `/knowledge/search` 响应为 `{ "list": [{documentId, documentTitle, chunkIndex, score, snippet}] }`，`snippet` 为切片正文截断，不返回文件路径。
7. `POST /agent/workflows` 只接受内置模板（`CHAT` / `TRIAGE`），`graph_spec` 由 Java 常量复制，不接受前端上传图定义。
8. 内部 API 的 `/internal/v1/health` 也要求 `X-Internal-Token` 与 `X-Actor-User-Id`，未配置内部令牌时一律 `40101`（生产需通过内网/网关限制来源）。
9. 工单附件已实现（见 5.8）；`allowedActions` 中的 `UPLOAD_ATTACHMENT` 已返回，`AI_ANALYZE`、`AI_ADOPT` 仍由独立权限码控制而不进入 `allowedActions`。

Phase 5 补齐（实际实现）：

1. `GET /analytics/export` 导出聚合指标 CSV，只校验 `analytics:export`，不随类级 `analytics:view` 放行。
2. `/system/mq/dead-letters` 系列接口与 `sys_dead_letter_message` 表见 4.4。
3. 工单列表 `slaStatus` 增加 `ATTENTION`（未关闭且临期或已超时），与工作台 `slaAtRisk` 使用同一套 SQL 条件（`TicketSlaCriteria`），保证卡片数字与点进去的列表条数一致。
4. `slaStatus` 各取值的判定口径统一为：`BREACHED` = `sla_breached=1` 或未关闭且已过 `resolve_due_at`；`AT_RISK` = 未关闭、未超时且剩余时间低于总时长 20%；`NORMAL` = 其余（含已关闭未超时）；`ATTENTION` = 未关闭且（超时或临期）。

详细决策与验证记录见 `docs/decisions/0003-phase3-java-core.md`（Phase 3）与 `docs/decisions/0004-phase4-python-rag-agent.md`（Phase 4）。
