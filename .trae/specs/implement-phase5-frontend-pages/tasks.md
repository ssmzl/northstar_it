# Tasks

- [x] Task 1: 前端类型、枚举字典与 API 层（共享基础，必须先完成）
  - [ ] SubTask 1.1: 重写 `frontend/src/api/types.ts`：`ApiEnvelope<T>`（code/message/data/traceId）、`PageResult<T>`（list/total/pageNum/pageSize）、`MessagePage<T>`（list/hasMore），以及与后端逐字段对应的接口：`LoginResponse`、`TokenResponse`、`CurrentUserVO`、`UserVO`、`RoleVO`、`DepartmentNodeVO`、`PermissionNodeVO`、`ConfigVO`、`AuditLogVO`、`TicketListItemVO`、`TicketDetailVO`、`TicketCommentVO`、`TicketHistoryVO`、`AssigneeVO`、`KnowledgeCategoryNodeVO`、`KnowledgeDocumentListItemVO`、`KnowledgeDocumentDetailVO`、`KnowledgeSearchItemVO`、`ConversationVO`、`AiMessageVO`、`SuggestionVO`、`SendMessageVO`、`WorkflowVO`、`WorkflowDetailVO`、`RunListItemVO`、`RunDetailVO`、`RunStepVO`、`DashboardSummaryVO`、`AnalyticsOverviewVO`、`TrendPointVO`、`DistributionItemVO`、`SlaMetricsVO`、`AiMetricsVO`、`NotificationVO`；所有时间字段为 `string`（后端已格式化为 `yyyy-MM-dd HH:mm:ss`）
  - [ ] SubTask 1.2: 新增 `frontend/src/constants/enums.ts`：工单状态 `PENDING_ASSIGN/PENDING_PROCESS/PROCESSING/PENDING_CONFIRM/RESOLVED/CLOSED/REJECTED/CANCELLED`、优先级 `LOW/MEDIUM/HIGH/URGENT`、类型 `INCIDENT/ACCESS_REQUEST/SERVICE_REQUEST`、SLA `NORMAL/AT_RISK/BREACHED`、工单动作 `ASSIGN/CLAIM/START/RESOLVE/CONFIRM/REOPEN/REJECT/CLOSE/CANCEL/EDIT/COMMENT`、解析状态 `UPLOADED/PARSING/PARSED/FAILED`、运行状态 `PENDING/RUNNING/SUCCESS/FAILED/TIMEOUT/CANCELED`、工作流状态 `DRAFT/PUBLISHED/DISABLED`、用户状态 `0/1`、数据范围 `ALL/DEPT/SELF`、配置类型 `STRING/NUMBER/BOOLEAN/JSON`、通知类型、AI 会话 mode、建议类型 `CLASSIFY/DIAGNOSIS`；每项含中文标签与 `el-tag` 类型；导出 `labelOf(dict, value)`，未知值原样返回
  - [ ] SubTask 1.3: 新增 `frontend/src/utils/token.ts`（`getAccessToken/getRefreshToken/setTokens/clearTokens`，localStorage key 前缀 `northstar.`）与 `frontend/src/utils/format.ts`（`formatFileSize`、`formatDurationMs`、`formatPercent`（null 返回 `—`）、`formatJson`（安全 pretty）、`todayRange`（审计时间范围默认值，格式 `yyyy-MM-dd HH:mm:ss`））
  - [ ] SubTask 1.4: 新增 `frontend/src/utils/sse.ts`：基于 `fetch` 的 `postSse(url, body, { onEvent, signal })`，手动设置 `Authorization`/`Accept: text/event-stream`，用 `TextDecoder` 按 `\n\n` 切分事件、解析 `event:`/`data:` 行并保留半个事件的缓冲；HTTP 非 2xx 时读取响应体解析 `Result` 并抛 `ApiError`；正常结束返回
  - [ ] SubTask 1.5: 重写 `frontend/src/api/http.ts`：`ApiError`（message/code/httpStatus/traceId）、请求拦截注入 `Authorization`、`get/post/put/del` 辅助函数（返回 `data`，支持 `params`/`FormData`）、响应拦截把非 0 业务码转为 `ApiError`；`40101/40102` 且存在 refreshToken 时用独立 axios 实例调用 `POST /auth/refresh`，模块级单飞 Promise 保证并发只刷新一次，成功后重放原请求一次，失败清空会话并跳转 `/login`
  - [ ] SubTask 1.6: 新增 `frontend/src/api/auth.ts`（`login/refresh/logout/fetchMe/changePassword`）、`api/dashboard.ts`（`fetchDashboardSummary(params?: { range?: string })`）、`api/notifications.ts`（`fetchNotifications({unreadOnly,pageNum,pageSize})/fetchUnreadCount/markNotificationRead/markAllNotificationsRead`）、`api/analytics.ts`（`fetchOverview/fetchTrend({range,granularity})/fetchDistribution({dimension,range})/fetchSla/fetchAiMetrics`）
  - [ ] SubTask 1.7: 新增 `frontend/src/api/tickets.ts`：`createTicket`、`fetchTickets(query)`（keyword/status/type/priority/assigneeId/applicantId/departmentId/slaStatus/createdFrom/createdTo/pageNum/pageSize/sortBy/sortOrder）、`fetchTicket`、`updateTicket`、`fetchAssignees`、`assignTicket/claimTicket/startTicket/resolveTicket/confirmTicket/reopenTicket/rejectTicket/closeTicket/cancelTicket`（均带 `expectedVersion`）、`fetchTicketComments({includeInternal,pageNum,pageSize})`、`addTicketComment`、`deleteTicketComment`、`fetchTicketHistory`、`analyzeTicket`、`fetchTicketSuggestions`、`adoptTicketSuggestion`
  - [ ] SubTask 1.8: 新增 `frontend/src/api/knowledge.ts`（分类树/增改删、上传 `FormData(file,title,categoryId)`、文档分页/详情/更新/启停/删除/重解析、`searchKnowledge`）、`api/ai.ts`（会话创建/分页/详情/删除、消息分页 `beforeId`、`sendMessage`、`streamMessage` 包装 `postSse` 并回传 `message/citation/done/error` 事件）、`api/agent.ts`（工作流列表/详情/创建/更新/状态、`triggerRun`、运行分页 `workflowCode/status/bizType/bizId/startTime/endTime`、运行详情/节点）、`api/system.ts`（用户增删改查/状态/角色/重置密码、部门树增改删、角色分页/options/详情/增改删/权限、权限树、配置列表/批量更新、审计日志分页）
  - [ ] 验证：`frontend` 下 `npm run type-check` 通过（此时页面尚未改动）

- [x] Task 2: 鉴权状态、路由守卫、布局、共享组件与登录页
  - [ ] SubTask 2.1: `frontend/src/stores/auth.ts`（Pinia）：state `user/tokens/profileLoaded`，actions `login/logout/ensureProfile/refreshProfile/changePassword`，getters `isLoggedIn/permissions/has(permission)`；登录后拉取 `/auth/me`，失败清理本地状态
  - [ ] SubTask 2.2: 重写 `frontend/src/router/index.ts`：`/login`（public）、`/`（工作台）、`/tickets`、`/tickets/:id`（name `ticket-detail`）、`/knowledge`、`/assistant`、`/agent`、`/analytics`、`/team`、`/settings`，全部懒加载并带 `meta.title` 与 `meta.permissions`（任一命中即可）；全局守卫在未登录时跳 `login?redirect=`，已登录访问 `/login` 回 `/`，权限不足回工作台并提示；路由标题写入 `document.title`
  - [ ] SubTask 2.3: 重写 `frontend/src/layouts/DefaultLayout.vue`：按权限过滤的分组菜单（工单管理/知识库/AI 助手/Agent 工作流/组织与权限/服务分析/系统设置）、面包屑、顶栏通知铃铛（未读角标、下拉最新 5 条未读、全部已读、点击跳转工单）、用户下拉（姓名+角色、修改密码弹窗、退出登录确认）、窗口宽度 < 960px 时侧边栏折叠为抽屉
  - [ ] SubTask 2.4: 新增共享组件：`components/common/PageHeader.vue`（props: eyebrow/title/sub，slot actions）、`components/common/EnumTag.vue`（props: kind/value，按字典渲染标签与颜色，未知值原样展示）、`components/common/MetricCard.vue`（props: label/value/hint/tone，value 为 `null` 时显示 `—`）、`components/common/JsonBlock.vue`（props: value，安全格式化并限制高度滚动）
  - [ ] SubTask 2.5: 新增 `frontend/src/views/LoginView.vue`：品牌区 + 表单（用户名、密码、回车提交、加载态、错误提示、redirect 回跳），登录成功后跳转
  - [ ] SubTask 2.6: `frontend/package.json` 显式声明 `@element-plus/icons-vue`（已存在于 node_modules）并新增 `echarts@^6.1.0`，执行 `npm install` 更新 lock；`main.ts` 全局注册 Element Plus 图标，保持现有样式引入顺序
  - [ ] SubTask 2.7: 创建占位视图（随后续任务替换，仅保证路由可编译）：`views/tickets/TicketListView.vue`、`views/tickets/TicketDetailView.vue`、`views/knowledge/KnowledgeView.vue`、`views/ai/AssistantView.vue`、`views/agent/AgentView.vue`、`views/analytics/AnalyticsView.vue`、`views/system/TeamView.vue`、`views/system/SettingsView.vue`
  - [ ] 验证：`npm run type-check` 与 `npm run build` 通过；`npm run dev` 打开 `/` 未登录时跳转 `/login`，登录 `admin` 后可进入工作台且菜单按权限显示

- [x] Task 3: 后端 multipart 上限对齐知识库 20MB 限制
  - [ ] SubTask 3.1: `backend-java/src/main/resources/application.yml` 在 `spring` 下新增 `servlet.multipart.max-file-size: 20MB` 与 `max-request-size: 25MB`（与 `northstar.upload.max-knowledge-size` 对齐），不修改任何业务逻辑
  - [ ] 验证：`mvn -q -DskipTests compile` 通过；联调阶段上传 > 1MB 的 PDF/DOCX 不再因 `MaxUploadSizeExceededException` 失败

- [ ] Task 4: 工作台与通知
  - [ ] SubTask 4.1: 重写 `views/DashboardView.vue`：欢迎区（当前用户/角色/部门）、指标卡（`myOpenTickets`、`myPendingConfirm`、`poolTickets`、`assignedToMe`、`slaAtRisk`，`null` 不渲染）、最近工单表格（工单号/标题/状态/优先级/创建时间，点击进入详情）、`global` 概览区（有权限时显示并链接服务分析）
  - [ ] SubTask 4.2: 指标卡点击跳转工单列表并带上对应筛选（待确认 → `status=PENDING_CONFIRM`；待分派池 → `status=PENDING_ASSIGN`；分配给我 → `assigneeId=当前用户`）
  - [ ] SubTask 4.3: 删除已无用的 `src/api/health.ts`，移除健康检查占位内容
  - [ ] 验证：`npm run type-check`；真实登录后工作台数据与 `/dashboard/summary` 一致，空数据时展示空状态

- [ ] Task 5: 工单列表与创建
  - [ ] SubTask 5.1: `views/tickets/TicketListView.vue`：筛选区（关键字、状态、类型、优先级、SLA、处理人、创建时间范围）、分页表格（工单号/标题/类型/优先级/状态/申请人/处理人/部门/SLA/创建时间）、排序切换、每页条数；从路由 query 初始化筛选并双向同步
  - [ ] SubTask 5.2: 创建工单弹窗：标题（10–200）、描述（10–5000）、类型、优先级（可空，后端取默认），提交 `POST /tickets`，成功后提示工单号、关闭并刷新列表
  - [ ] SubTask 5.3: 处理人下拉仅对有 `ticket:assign` 的用户显示，数据来自 `GET /tickets/assignees`（展示姓名/部门/在办数）
  - [ ] SubTask 5.4: 加载态（表格 loading）、空态、错误重试；无 `ticket:create` 权限时不显示创建按钮
  - [ ] 验证：`npm run type-check`；真实创建 > 筛选 > 分页 > 进入详情链路可用

- [ ] Task 6: 工单详情与处理
  - [ ] SubTask 6.1: `views/tickets/TicketDetailView.vue` 基本信息区：工单号、标题、状态/优先级/类型标签、申请人/部门、处理人、问题分类、创建/更新时间、SLA 截止与状态、重开次数
  - [ ] SubTask 6.2: 动作区仅渲染 `allowedActions`：分派（处理人+备注）、领取/受理（确认）、提交解决方案（10–5000）、确认解决（备注可选）、重新打开（原因必填）、驳回（原因必填）、关闭（备注可选）、撤销（原因必填）；统一携带 `expectedVersion`，`40901` 时提示并重新加载
  - [ ] SubTask 6.3: 编辑弹窗：有 `ticket:update` 且 `allowedActions` 含 `EDIT` 时展示标题/描述/类型；有 `ticket:priority:update` 时展示优先级/问题分类；提交 `PUT /tickets/{id}`
  - [ ] SubTask 6.4: 评论区分页加载、发表评论（内部评论开关仅 `ticket:comment:internal` 可见）、删除本人评论（或 `ticket:close`）、`includeInternal` 查询开关仅对内部评论权限可见
  - [ ] SubTask 6.5: 操作历史时间线（动作、状态变化、操作人、备注、时间）
  - [ ] SubTask 6.6: AI 建议区：有 `ticket:ai:analyze` 时显示“AI 分析”按钮（202 后 2 秒轮询、最多 30 秒、卸载清理定时器）；展示 `CLASSIFY/DIAGNOSIS` 建议、置信度与理由；有 `ticket:ai:adopt` 时可采纳并在成功后刷新详情/历史/建议
  - [ ] 验证：`npm run type-check`；用工程师账号走通受理→提交方案，用员工账号走通确认/重开

- [ ] Task 7: 知识库
  - [ ] SubTask 7.1: `views/knowledge/KnowledgeView.vue` 左右布局：左侧分类树（含“全部”节点、文档数不展示假值），右侧文档列表（标题/分类/docType/大小/解析状态/切片数/启用/版本/上传时间）
  - [ ] SubTask 7.2: 分类管理（`knowledge:category:manage`）：新增根分类/子分类、编辑、删除确认；删除失败展示后端原因
  - [ ] SubTask 7.3: 文档上传弹窗：标题、分类、文件（accept `.pdf,.docx,.txt,.md`，前端校验 20MB 与扩展名）；202 后每 2 秒轮询详情直到 `PARSED/FAILED`（最多 60 秒），展示 `chunkCount` 或 `parseError`
  - [ ] SubTask 7.4: 文档操作：详情抽屉（含解析错误与时间）、编辑标题/分类、启停开关（失败提示且回滚开关）、重新解析（确认，版本 +1）、删除（确认，提示清理向量）
  - [ ] SubTask 7.5: 检索调试面板：query、topK（1–20）、分类多选、scoreThreshold（0–1），结果按分数展示标题/切片序号/片段，空结果显示空态
  - [ ] 验证：`npm run type-check`；真实上传 Markdown/TXT 后状态从 `UPLOADED` → `PARSING` → `PARSED`，检索能命中

- [ ] Task 8: AI 助手（流式问答）
  - [ ] SubTask 8.1: `views/ai/AssistantView.vue` 左侧会话列表（分页、“新建会话”、删除确认、当前高亮），右侧消息区（用户/助手气泡、时间、模型名与耗时、`degraded` 提示）与输入区（多行、Enter 发送/Shift+Enter 换行、发送中禁用、停止按钮）
  - [ ] SubTask 8.2: 新建会话后自动进入；打开会话加载最近消息（`GET /ai/conversations/{id}/messages`，`hasMore` 时支持加载更早消息）
  - [ ] SubTask 8.3: 发送使用 SSE：先本地追加用户消息，助手气泡按 `message.delta` 增量更新，`citation` 渲染引用（文档标题+切片序号+分数），`done` 后刷新消息列表并更新会话标题/列表，`error` 显示错误并恢复输入
  - [ ] SubTask 8.4: `AbortController` 中断：停止按钮、切换会话、路由离开均取消请求；避免未捕获异常与控制台报错
  - [ ] 验证：`npm run type-check`；真实发送问题可见增量输出与引用；停止/切换会话不产生半截消息

- [ ] Task 9: Agent 工作流与运行记录
  - [ ] SubTask 9.1: `views/agent/AgentView.vue` 工作流区域：列表（code/name/status/version/超时/重试/更新时间）、详情抽屉（含 `graphSpec` JSON）、创建弹窗（code/name/description/template=CHAT|TRIAGE，仅 `agent:workflow:manage`）、编辑（名称/描述/超时 10–600/重试 0–3）、发布/停用
  - [ ] SubTask 9.2: 触发运行：输入 JSON 文本框（可空，提交前校验 JSON）、`POST /agent/workflows/{id}/run` 返回 202，提示 `runNo` 并刷新运行列表
  - [ ] SubTask 9.3: 运行记录表：按工作流、状态、业务 ID、时间范围筛选并分页；详情抽屉展示状态/耗时/触发类型/`traceId`/错误摘要/输入输出 JSON；节点表按 `seq` 展示节点名、类型、状态、耗时、token
  - [ ] SubTask 9.4: 权限控制：无 `agent:run:execute` 不显示运行按钮，无 `agent:workflow:manage` 不显示写操作
  - [ ] 验证：`npm run type-check`；真实触发一次运行后列表出现 `PENDING/RUNNING` 并最终变为终态，节点可见

- [ ] Task 10: 服务分析（ECharts）
  - [ ] SubTask 10.1: `views/analytics/AnalyticsView.vue`：范围切换（7d/30d/90d）、概览指标卡（工单总数/未关闭/平均首响/平均解决/`slaRate`/SLA 超时/AI 建议数/采纳率），比例 `null` 显示 `—`
  - [ ] SubTask 10.2: 趋势图（`bucket`/`total` 折线，日/周粒度切换）、分布图（状态/类型/优先级/部门切换）、SLA 卡（`closedCount/breachedCount/slaRate/avgFirstResponseMinutes/avgResolveHours`）、AI 指标卡（`suggestionCount/adoptedCount/adoptionRate/taskCount/taskSuccessRate/runCount/runSuccessRate`）
  - [ ] SubTask 10.3: ECharts 按需注册（`echarts/core` + Line/Bar/Pie + Grid/Tooltip/Legend + CanvasRenderer），`ResizeObserver` 自适应，`onUnmounted` 调用 `dispose`；空数组渲染空态而非空坐标轴假数据
  - [ ] 验证：`npm run type-check` 与 `npm run build`；真实数据下切换范围/维度图表联动更新

- [ ] Task 11: 组织与权限
  - [ ] SubTask 11.1: `views/system/TeamView.vue` 三个标签页（用户/部门/角色），按权限码分别启用；筛选条件与分页
  - [ ] SubTask 11.2: 用户：列表（用户名/姓名/部门/角色/状态/最后登录）、创建（用户名、姓名、密码 8–32 含字母数字、邮箱、手机、部门、职位、角色）、编辑、启用禁用确认、分配角色、重置密码（展示一次性密码并提示只显示一次）、删除确认（禁止删除自己）
  - [ ] SubTask 11.3: 部门：树形表格（名称/编码/负责人/排序/状态/创建子部门/编辑/删除），删除失败展示原因；负责人选择复用用户列表数据或允许为空
  - [ ] SubTask 11.4: 角色：列表（code/name/dataScope/内置/用户数）、创建/编辑/删除（内置不可删）、权限分配抽屉（权限树，勾选+半选一并提交，保存后刷新）
  - [ ] SubTask 11.5: 所有写操作二次确认；成功后刷新受影响列表（如修改用户角色后刷新角色用户数）
  - [ ] 验证：`npm run type-check`；用 admin 完成一次用户创建→改角色→禁用→重置密码链路

- [ ] Task 12: 系统设置
  - [ ] SubTask 12.1: `views/system/SettingsView.vue` 配置标签页：按 `valueType` 渲染控件（BOOLEAN 开关 / NUMBER 数字 / STRING 输入 / JSON 多行），显示描述与更新时间
  - [ ] SubTask 12.2: 保存仅提交变更项 `items[{configKey,configValue,valueType}]`，成功后重新加载；失败展示原因并保留编辑状态
  - [ ] SubTask 12.3: 审计日志标签页：按动作、资源类型、操作人 ID、时间范围筛选并分页；表格展示时间/操作人/动作/资源/路径/结果；详情抽屉格式化 `detail` JSON 并展示 IP、`traceId`、错误信息
  - [ ] 验证：`npm run type-check`；修改一个配置后重新加载生效；审计日志筛选与详情可用

- [ ] Task 13: 文档同步与端到端联调
  - [ ] SubTask 13.1: 新增 `docs/decisions/0005-phase5-frontend.md`：页面范围、API 层设计、SSE 实现方式、权限与 allowedActions 策略、ECharts 引入、multipart 修复、验证记录与已知限制
  - [ ] SubTask 13.2: 更新 `README.md`：Phase 5 完成状态、页面清单、演示账号与角色可见菜单、前端启动命令、联调步骤、已知遗留
  - [ ] SubTask 13.3: 运行 `npm run type-check` 与 `npm run build`（frontend）、`mvn -q test`（backend-java）确认无回归
  - [ ] SubTask 13.4: 启动 Java（8080）与 Python（8000，Mock 模式）并保持容器运行；用 admin / zhouqm / chensy 三个账号真实联调：登录与菜单权限、工作台、创建工单→分派→受理→解决→确认、知识库上传与解析→检索、AI 助手流式问答与引用、工单 AI 分析与采纳、Agent 触发运行与节点、服务分析图表、组织与权限写操作、系统设置、通知跳转；检查浏览器控制台无报错
  - [ ] SubTask 13.5: 记录联调中发现的缺陷并修复（限前端与本 spec 允许的后端配置改动），无法修复的写入已知遗留

# Task Dependencies

- Task 1 是全部页面的共享基础（类型、字典、API 模块），必须先完成。
- Task 2 依赖 Task 1（token、http、auth API），完成后其余页面任务才可并行。
- Task 3 与 Task 1/2 无文件交集，可并行执行。
- Task 4–12 依赖 Task 2，彼此文件独立（各自视图文件），可并行；页面任务不得修改 `api/*`、`router/index.ts`、`layouts/*`、`constants/*`、`components/common/*`，缺失的 API 能力统一在 Task 13 补齐。
- Task 13 依赖 Task 4–12 全部完成。
