# Phase 5 前端业务页面 Spec

## Why

Phase 2 只建立了可联通的 Vue 骨架（单一工作台 + 健康检查），Phase 3 / Phase 4 已经把认证、RBAC、工单、知识库、AI 会话、Agent 工作流、分析、通知等真实接口做完，但前端仍停留在原型和“服务在建设中”的状态。Phase 5 要让员工、IT 工程师和管理员可以真正通过浏览器完成日常工作，并把前端从演示原型升级为连接真实 API 的业务界面。

## What Changes

- 新增登录页与完整鉴权链路：JWT 存取、`/auth/me` 权限加载、访问令牌过期单飞刷新、退出登录、修改密码；路由守卫与菜单按权限码过滤（仅影响体验，安全仍由后端保证）。
- 重写 `DefaultLayout`：分组侧边栏、面包屑、通知入口（未读角标 / 列表 / 已读）、用户菜单、窄屏折叠。
- 建立前端工程分层：集中式 `api/*.ts`（每个接口一个类型化函数）、`types.ts`（与后端 VO/DTO 逐字段对应）、`constants/enums.ts`（枚举字典与标签/颜色）、`utils/`（SSE 解析、格式化、token）、`stores/auth.ts`。
- 新增 9 个业务页面：工作台、工单列表、工单详情/处理、知识库、AI 助手（含 POST SSE 流式）、Agent 工作流与运行记录、组织与权限、服务分析（ECharts）、系统设置（配置 + 审计日志）。
- 工单详情严格使用后端 `allowedActions` 渲染状态动作，AI 分析与采纳按权限码显示；AI 建议轮询、文档解析状态轮询均带超时与卸载清理。
- 服务分析接入 ECharts（6.x，按需注册），展示趋势、分布、SLA 与 AI 指标，无数据时不渲染假数据。
- 修复知识库上传的后端 multipart 上限：`spring.servlet.multipart` 默认 1MB，与知识库 20MB 限制不一致，超过 1MB 的文件会在进入业务校验前失败。
- 同步 `README.md` 与新增 `docs/decisions/0005-phase5-frontend.md`，记录页面范围、关键决策、联调结果与遗留问题。

## Non-Goals

- 不改动任何后端业务逻辑与接口契约（唯一后端改动是 multipart 大小配置）。
- 不实现工单附件上传/下载（Phase 4 已明确后端未实现，`allowedActions` 不含 `UPLOAD_ATTACHMENT`）。
- 不实现 `analytics:export` 导出、SSE 之外的 WebSocket、暗色主题、国际化、移动端原生适配。
- 不引入 Vitest / Playwright 等前端测试框架；本阶段验收以 `vue-tsc` 类型检查、`vite build` 与真实浏览器联调为准。
- 不新增演示工单/文档种子数据，页面空态必须真实反映“当前无数据”。
- 不重构 Element Plus 引入方式（仍全量引入），按需引入留到 Phase 6 评估。

## Impact

- 受影响能力：认证体验、工单中心、知识库、AI 助手、Agent 工作流、组织与权限、服务分析、通知、系统设置。
- 受影响代码：
  - `frontend/src/api/*`（新增 9 个模块，重写 `http.ts`、`types.ts`）
  - `frontend/src/stores/auth.ts`、`frontend/src/utils/*`、`frontend/src/constants/enums.ts`
  - `frontend/src/router/index.ts`、`frontend/src/layouts/DefaultLayout.vue`、`frontend/src/main.ts`
  - `frontend/src/components/common/*`、`frontend/src/views/**`
  - `frontend/package.json`（新增 `echarts`，显式声明 `@element-plus/icons-vue`）
  - `backend-java/src/main/resources/application.yml`（multipart 上限）
  - `README.md`、`docs/decisions/0005-phase5-frontend.md`
- 依赖：Phase 3 / Phase 4 已实现的 Java 与 Python 接口；本地容器（MySQL/Redis/RabbitMQ/Qdrant）用于联调。

## ADDED Requirements

### Requirement: 登录与鉴权体验

系统 SHALL 提供独立登录页，并在令牌过期时自动续期；所有业务页面在未登录时跳转登录页并保留原始路径。

#### Scenario: 登录成功进入工作台

- **WHEN** 用户在 `/login` 输入有效账号密码并提交
- **THEN** 前端保存 `accessToken` / `refreshToken`，调用 `GET /auth/me` 加载用户与权限，跳转到 `redirect` 参数或 `/`

#### Scenario: 访问令牌过期自动刷新

- **WHEN** 任意请求返回 HTTP 401 且业务码为 `40102`（或 `40101`）且本地存在 `refreshToken`
- **THEN** 前端只发起一次 `POST /auth/refresh`，成功后重放原请求一次；刷新失败则清空会话并跳转 `/login`

#### Scenario: 无权限菜单不可见

- **WHEN** 当前用户缺少某页面要求的权限码（如普通员工无 `analytics:view`）
- **THEN** 侧边栏不显示该菜单，直接访问对应路由时被重定向回工作台并提示无权限

#### Scenario: 退出登录

- **WHEN** 用户点击“退出登录”并确认
- **THEN** 调用 `POST /auth/logout`，无论成功失败都清空本地令牌与用户状态并回到登录页

### Requirement: 工作台

工作台 SHALL 展示当前用户可见的工单概览与最近工单，数值全部来自 `GET /dashboard/summary`。

#### Scenario: 工程师查看工作台

- **WHEN** 拥有 `ticket:read:pool` / `ticket:accept` 的用户打开工作台
- **THEN** 显示“我的未关闭工单”“待确认”“待分派池”“分配给我”“SLA 临期/超时”等指标卡，点击指标卡跳转到带对应筛选条件的工单列表

#### Scenario: 字段为 null 时不渲染假数据

- **WHEN** `poolTickets`、`assignedToMe`、`slaAtRisk` 或 `global` 为 `null`
- **THEN** 对应指标卡/概览区域不显示数字，也不显示 0 冒充真实值（可显示“无权限”或直接隐藏）

#### Scenario: 最近工单为空

- **WHEN** `recentTickets` 为空数组
- **THEN** 表格显示空状态并可跳转创建工单

### Requirement: 工单列表与创建

工单列表 SHALL 支持关键字、状态、类型、优先级、SLA、处理人、创建时间与分页筛选，并支持按权限创建工单。

#### Scenario: 按状态筛选

- **WHEN** 用户选择“处理中”并触发查询
- **THEN** 请求 `GET /tickets` 携带 `status=PROCESSING` 与分页参数，表格渲染 `list/total/pageNum/pageSize`

#### Scenario: 创建工单校验

- **WHEN** 用户提交标题少于 10 字、描述少于 10 字或未选类型
- **THEN** 前端表单校验阻止提交；提交成功后关闭弹窗、提示工单号并刷新列表

#### Scenario: 无数据与错误

- **WHEN** 接口返回空列表或网络错误
- **THEN** 分别显示空状态与可重试的错误提示，不显示占位假数据

### Requirement: 工单详情与处理

工单详情 SHALL 按后端 `allowedActions` 渲染可执行动作，动作提交必须携带 `expectedVersion`，成功后刷新详情。

#### Scenario: 状态动作与表单匹配

- **WHEN** 详情返回 `allowedActions = ["ASSIGN","COMMENT","EDIT"]`
- **THEN** 只显示“分派”“评论”“编辑”入口；分派弹窗要求选择处理人（`GET /tickets/assignees`），提交 `POST /tickets/{id}/assign` 携带 `assigneeId`、`remark`、`expectedVersion`

#### Scenario: 乐观锁冲突

- **WHEN** 动作接口返回 `40901`
- **THEN** 提示“工单已被他人更新”，自动重新加载详情，不覆盖服务端数据

#### Scenario: 评论可见性

- **WHEN** 用户拥有 `ticket:comment:internal`
- **THEN** 可勾选“内部评论”并查询 `includeInternal=true`；无该权限时不显示相关开关，请求固定 `includeInternal=false`

#### Scenario: AI 建议轮询与采纳

- **WHEN** 拥有 `ticket:ai:analyze` 的用户点击“AI 分析”
- **THEN** 调用 `POST /tickets/{id}/ai/analyze`（202），每 2 秒轮询 `GET /tickets/{id}/ai/suggestions`，最多 30 秒；有结果后展示分类/优先级建议、置信度与理由；拥有 `ticket:ai:adopt` 时可采纳，采纳后刷新详情与历史

### Requirement: 知识库

知识库页面 SHALL 支持分类树管理、文档上传与解析状态跟踪、启停、重解析、删除以及检索调试。

#### Scenario: 上传并跟踪解析状态

- **WHEN** 用户上传 PDF/DOCX/TXT/Markdown 且大小不超过 20MB
- **THEN** 提交 `multipart/form-data` 到 `POST /knowledge/documents`（202），前端每 2 秒轮询文档详情，直到 `PARSED` 或 `FAILED`（最多 60 秒），并展示 `chunkCount` 或 `parseError`

#### Scenario: 非法文件

- **WHEN** 用户选择不支持的扩展名或超过 20MB 的文件
- **THEN** 上传前即拒绝并提示允许的类型与大小，不发起请求

#### Scenario: 分类删除受限

- **WHEN** 删除仍有子分类或文档的分类返回 `42201`
- **THEN** 展示后端返回的原因并保持列表不变

#### Scenario: 检索调试

- **WHEN** 用户输入检索词、topK、分类与阈值并查询
- **THEN** 调用 `POST /knowledge/search`，按分数展示 `documentTitle`、`chunkIndex`、`score` 与 `snippet`；无命中显示空状态

### Requirement: AI 助手流式问答

AI 助手 SHALL 通过 `fetch` + `ReadableStream` 消费 `POST /ai/conversations/{id}/messages/stream`，不能使用原生 `EventSource`（无法携带 `Authorization` 头）。

#### Scenario: 流式回答

- **WHEN** 用户发送问题且拥有 `ai:chat`
- **THEN** 对话框立即显示用户消息，助手气泡按 `message` 事件增量渲染；`citation` 事件渲染引用来源；`done` 事件后停止加载并刷新消息列表

#### Scenario: 流中错误

- **WHEN** 收到 `error` 事件（如 `50301`）
- **THEN** 在气泡内展示错误信息，随后按 `done` 关闭流，输入框恢复可用；不得静默停止

#### Scenario: 中断与切换会话

- **WHEN** 用户点击“停止”或切换到其他会话/离开页面
- **THEN** 通过 `AbortController` 中断请求，不写入半截回复，不产生未捕获异常

#### Scenario: 降级提示

- **WHEN** `done.degraded = true` 或非流式响应 `degraded = true`
- **THEN** 明确提示“本次回答为降级结果（知识库无命中或模型不可用）”，不把建议表述为已执行操作

### Requirement: Agent 工作流与运行记录

Agent 页面 SHALL 展示工作流定义、触发运行，并可按条件查询运行记录与节点步骤。

#### Scenario: 触发运行

- **WHEN** 拥有 `agent:run:execute` 的用户在工作流上点击“运行”并提交合法 JSON 输入
- **THEN** 调用 `POST /agent/workflows/{id}/run`（202），提示运行编号并刷新运行列表；非法 JSON 在提交前被拦截

#### Scenario: 查看运行详情

- **WHEN** 用户打开某次运行
- **THEN** 展示状态、耗时、触发类型、`traceId`、错误摘要与输入/输出 JSON，并按 `seq` 升序展示节点列表（节点类型、状态、耗时、token 用量）

#### Scenario: 状态与权限

- **WHEN** 用户无 `agent:workflow:manage`
- **THEN** 不显示创建/编辑/发布/停用按钮；有权限时可创建内置模板（CHAT/TRIAGE）、修改名称/超时/重试并切换状态

### Requirement: 服务分析

服务分析 SHALL 基于真实聚合接口绘制图表，支持 7d/30d/90d 时间范围与 day/week 粒度。

#### Scenario: 切换范围

- **WHEN** 用户切换 `7d` / `30d` / `90d`
- **THEN** 概览、趋势、分布、SLA、AI 指标同时按新范围重新请求并重绘

#### Scenario: 比例为 null

- **WHEN** `slaRate`、`aiAdoptionRate`、`taskSuccessRate`、`runSuccessRate` 为 `null`（无分母）
- **THEN** 显示“—”，不得显示 0% 或编造数值

#### Scenario: 无数据

- **WHEN** 趋势或分布返回空数组
- **THEN** 图表区域显示空状态文案，仍保留范围切换

### Requirement: 组织与权限

组织与权限页面 SHALL 提供用户、部门、角色三个标签页，所有写操作需二次确认并刷新受影响列表。

#### Scenario: 用户管理

- **WHEN** 管理员创建/编辑/启用禁用/分配角色/重置密码
- **THEN** 调用对应 `/system/users` 接口；重置密码弹窗展示一次性初始密码并提示只显示一次；操作成功后刷新用户列表

#### Scenario: 部门树

- **WHEN** 管理员新增子部门或删除部门
- **THEN** 部门树按层级展示并刷新；删除返回 `42201` 时展示原因

#### Scenario: 角色权限分配

- **WHEN** 管理员为角色勾选权限并保存
- **THEN** 调用 `PUT /system/roles/{id}/permissions` 提交勾选与半选的权限 ID，成功后刷新角色列表；内置角色不可删除

### Requirement: 系统设置

系统设置 SHALL 提供系统配置编辑与审计日志查询。

#### Scenario: 按类型编辑配置

- **WHEN** 管理员修改 `BOOLEAN` / `NUMBER` / `STRING` / `JSON` 配置
- **THEN** 分别渲染开关、数字输入、文本框与多行文本；保存时只提交变更项（`items[]`），成功后重新加载配置

#### Scenario: 审计日志筛选

- **WHEN** 管理员按动作、资源类型、操作人与时间范围筛选
- **THEN** 调用 `GET /system/audit-logs`，时间参数格式为 `yyyy-MM-dd HH:mm:ss`；详情抽屉展示请求路径、IP、`traceId`、成败与错误信息（JSON 详情格式化展示）

### Requirement: 通知

布局顶栏 SHALL 展示未读通知数并提供最近通知列表。

#### Scenario: 未读角标

- **WHEN** 用户登录后进入任意页面
- **THEN** 调用 `GET /notifications/unread-count` 显示未读数（0 时不显示角标），打开通知面板时加载最新未读通知

#### Scenario: 通知跳转

- **WHEN** 用户点击 `bizType = TICKET` 的通知
- **THEN** 标记该通知已读并跳转到 `/tickets/{bizId}`，未读数同步刷新

### Requirement: 前端工程约束

前端 SHALL 保证类型安全、错误可见、状态完整，并且不伪造业务数据。

#### Scenario: 类型与构建

- **WHEN** 执行 `npm run type-check` 与 `npm run build`
- **THEN** 均通过，无 TypeScript 错误

#### Scenario: 统一错误处理

- **WHEN** 接口返回业务错误或网络异常
- **THEN** 通过统一提示展示后端 `message`；`40101/40102` 触发重新登录，`40301/40302` 提示无权限，`40901` 提示刷新重试，`42901` 提示稍后再试，`50301/50302` 提示依赖不可用，`50000` 附带 `traceId` 便于排查

#### Scenario: 未知枚举值

- **WHEN** 后端返回前端字典中不存在的状态值
- **THEN** 原样展示该值而不是空白，保证契约扩展时页面不塌陷
