# ADR-0005：Phase 5 前端业务页面实现

> 状态：已实现并验证
> 日期：2026-12-08
> 关联：`docs/requirements.md`、`docs/api-contracts.md`、`docs/decisions/0003-phase3-java-core.md`、`docs/decisions/0004-phase4-python-rag-agent.md`、`.trae/specs/implement-phase5-frontend-pages/`

## 1. 范围

本阶段把前端从“健康检查 + 原型页面”升级为连接真实 API 的业务界面，让员工、IT 工程师与管理员可以直接在浏览器完成日常工作。Java / Python 的业务逻辑与接口契约保持不变，唯一后端改动是 multipart 上限配置。

前端（`frontend`）：

- 技术栈：Vue 3.5、TypeScript 5.9、Vite 7.3、Vue Router 4.6、Pinia 3.0、axios 1.22、Element Plus 2.14（全量引入）、ECharts 6.1（按需注册）、`@element-plus/icons-vue` 2.3.2（全局注册）。
- 登录页与完整鉴权链路：JWT 存取、`/auth/me` 加载用户与权限、访问令牌过期单飞刷新、退出登录、修改密码。
- `DefaultLayout`：侧边栏菜单按 `/auth/me` 返回的 `permissions` 过滤，面包屑、通知面板（未读角标 / 列表 / 已读）、用户菜单、窄屏折叠。
- 工程分层：`api/*`（auth / tickets / knowledge / ai / agent / analytics / system / dashboard / notifications 共 9 个模块，每接口一个类型化函数）、`api/types.ts`（与后端 VO / DTO 逐字段对应）、`api/http.ts`（`ApiError`、统一错误码、401 刷新）、`api/error.ts`、`constants/enums.ts`（枚举字典与权限码 `PERMISSIONS`）、`utils/{token,format,sse}.ts`、`stores/auth.ts`、`components/common/*`、`views/**`。
- 9 个业务页面：工作台、工单列表、工单详情 / 处理、知识库、AI 助手（SSE 流式）、Agent 工作流与运行记录、组织与权限、服务分析（ECharts）、系统设置（配置 + 审计日志）。

Java（`backend-java`）：

- `application.yml` 新增 `spring.servlet.multipart.max-file-size=20MB`、`max-request-size=25MB`。Spring 默认 1MB，与知识库 20MB 的业务上限不一致，超过 1MB 的文件会在进入业务校验前直接失败。

不在本阶段：工单附件上传下载、`analytics:export` 导出、前端自动化测试框架、暗色主题、国际化、移动端原生适配、Element Plus 按需引入。不改动后端业务逻辑与接口契约。

## 2. 页面与路由

| 路由 | 页面 | 访问权限（后端仍二次校验） |
| --- | --- | --- |
| `/login` | 登录 | 无需登录，已登录时跳转工作台 |
| `/` | 工作台（概览指标、最近工单、通知入口） | 登录即可 |
| `/tickets` | 工单列表（关键字、状态、类型、优先级、SLA、处理人、时间、分页、创建） | `ticket:read` |
| `/tickets/:id` | 工单详情 / 处理（动作、评论、历史、AI 建议） | `ticket:read` |
| `/knowledge` | 知识库（分类树、文档上传与解析状态、启停、重解析、删除、检索调试） | `knowledge:read` |
| `/assistant` | AI 助手（会话列表、多轮问答、SSE 流式、引用来源） | `ai:chat` |
| `/agent` | Agent 工作流（定义、触发运行、运行与节点详情） | `agent:workflow:read` |
| `/team` | 组织与权限（用户 / 部门 / 角色三个标签页） | `system:user:manage`、`system:department:manage`、`system:role:manage` 任一 |
| `/analytics` | 服务分析（概览、趋势、分布、SLA、AI 指标） | `analytics:view` |
| `/settings` | 系统设置（系统配置、审计日志） | `system:config:manage`、`system:audit:read` 任一 |

路由守卫行为：无访问令牌 → 跳 `/login` 并携带 `redirect`；已有令牌 → `ensureProfile()` 加载 `/auth/me`，失败跳登录；权限码不足 → 提示「无访问权限」并回到工作台。菜单过滤与路由守卫只影响体验，真正的权限校验仍在 Java 侧完成。

## 3. 关键决策

| 决策 | 理由 | 代价 |
| --- | --- | --- |
| API 集中分层：`api/*.ts` 每个接口一个类型化函数，`http.ts` 只负责传输与错误归一 | 页面不直接写 URL 与 axios 细节，契约变更只改一处；`types.ts` 与后端 VO / DTO 逐字段对应，编译期即可发现字段错位 | 后端契约变更需要同步维护 `types.ts`，属预期成本 |
| 错误统一为 `ApiError`（`code` / `message` / `httpStatus` / `traceId`），拦截器内先判业务码再判 HTTP 状态 | 后端统一响应始终 HTTP 200 + 业务码，只看 HTTP 状态会漏判；`50000` 可带 `traceId` 便于对照日志 | 需要同时维护业务码与 HTTP 状态两套判断 |
| 访问令牌过期用「单飞刷新 + 重放一次」 | 并发请求同时 401 时只发一次 `POST /auth/refresh`，避免刷新风暴与令牌互相覆盖；`_retried` 标记防止无限重试 | 刷新请求走独立 axios 实例，需单独处理错误码与跳转 |
| SSE 用 `fetch` + `ReadableStream` 手写 `postSse`，不用原生 `EventSource` | `EventSource` 无法携带 `Authorization` 头，而后端流式接口需要 JWT | 需自行解析 `message` / `citation` / `done` / `error` 事件与分帧缓冲 |
| SSE 用 `AbortController` 支持停止、切换会话与离开页面 | 半截回答不写入消息列表，也不产生未捕获异常；清理放在 `onBeforeUnmount` | 中断属于正常路径，需与「失败」区分提示 |
| `degraded=true` 显式提示为降级结果 | 知识库无命中或模型不可用时，回答仍是建议而非已执行操作，必须让用户看到边界 | 降级原因依赖后端字段，前端不做二次推断 |
| 工单详情按钮完全由后端 `allowedActions` 驱动 | 状态机与权限规则只在 Java 维护，前端不做第二套判断，避免规则漂移 | 后端未返回的动作无法在前端补出来（例如附件动作未实现即无入口） |
| AI 分析与采纳按权限码 `ticket:ai:analyze` / `ticket:ai:adopt` 显示 | 与 `allowedActions` 互补：状态动作看状态机，AI 动作看权限码 | 需要同时理解两类来源，文档中明确分工 |
| AI 建议轮询 2 秒 / 最多 30 秒，文档解析轮询 2 秒 / 最多 60 秒，均清理定时器 | 异步任务（`202` + 后台回写）没有推送通道，轮询是最小实现；超时上限防止页面无限刷新 | 存在最长 30 / 60 秒的感知延迟，且有固定请求量 |
| 图表 ECharts 6.1 按需注册（只引入所用图表与组件） | 避免整包引入；服务分析只有趋势、分布、SLA 环形与 AI 指标四类图 | 新图类型需在注册处补模块，否则运行时报错 |
| 图表容器用 `ResizeObserver` 监听并在 `onBeforeUnmount` `dispose` | 侧边栏折叠与窗口缩放需要重绘；不释放实例会累积内存与监听 | 每个图表实例需要显式生命周期管理 |
| 比例为 `null` 显示「—」，空数组显示空态，不补 0、不造数据 | 无分母时 0% 是错误结论；空态必须真实反映「当前没有数据」 | 视觉上会出现较多「—」，需与真实 0 区分文案 |
| 修复后端 multipart 上限（20MB / 25MB） | 不修则 1MB 以上文件在进入业务校验前就失败，知识库 20MB 上限形同虚设 | 放宽了单请求体上限，仍需依赖业务层的扩展名 / MIME / 魔数校验 |
| 保持 Element Plus 全量引入 | 本阶段以页面交付为主，改按需引入会牵动所有页面的组件与样式断言 | 首屏包体偏大，构建出现 >500KB chunk 提示，留到 Phase 6 评估 |

## 4. 验证记录

以下结果均为 2026-12-08 实际执行，未使用演示数据；本地 `5173`（前端）/ `8080`（Java）/ `8000`（Python），LLM 与 Embedding 均为 mock，Qdrant 可达。

| 项目 | 结果 |
| --- | --- |
| `npm run type-check` | 通过（`vue-tsc --noEmit` 无错误） |
| `npm run build` | 通过（Vite 7.3.8）；主包约 1.27 MB、`AnalyticsView` chunk 约 570 KB，gzip 后分别约 412 KB / 195 KB，构建给出 >500 KB 体积提示 |
| `mvn -q test` | 通过；surefire 33 个测试类、171 个用例、0 失败 0 错误（本阶段后端仅新增 multipart 配置） |
| 工作台 | `admin` 登录后显示 5 张指标卡与最近工单；创建工单 `INC-202612-0012`，详情显示「领取 / 分派 / 驳回 / 撤销 / 编辑」动作按钮 |
| AI 助手 | 流式问答可见增量文本与引用标签（引用《企业 VPN 使用与故障排查》等）；`POST /ai/conversations/{id}/messages/stream` 返回 200 |
| 知识库 | 检索「VPN 连接不上」返回 4 条带分数与片段的结果 |
| Agent 工作流 | 触发 `it_chat` 运行 `RUN-20261208-0003` 成功，详情显示 4 条节点（`intent` / `retrieve` / `answer` / `finalize`） |
| 服务分析 | 趋势、分布、SLA 环形、AI 指标共 4 个图表 canvas 正常渲染 |
| 组织与权限 / 系统设置 | 用户 5、角色 3、部门 4 正常加载；系统设置 6 项配置、审计日志 20 条正常加载 |
| 权限体验 | `chensy`（普通员工）登录后侧边栏仅工作台 / 工单管理 / 知识库 / AI 助手；工单列表仅本人数据；详情无「内部评论」选项 |
| 工程师链路 | `zhouqm` 领取 `INC-202612-0012` → `PENDING_PROCESS`，受理 → `PROCESSING`，提交方案 → `PENDING_CONFIRM`（API 验证） |

未验证 / 未实现：工单附件上传下载（后端未实现）、`analytics:export` 导出、前端自动化测试框架、移动端真机适配、真实模型服务（本次全程 mock）。

## 5. 已知限制与后续

- 对话触发的 Agent 运行（`bizType=CONVERSATION`）后端不落节点步骤，运行详情显示「暂无节点步骤」；工作流触发的运行正常记录 4 个节点。
- 工作台 SLA 指标卡跳转仅带 `slaStatus=AT_RISK`，而后端统计口径包含 `BREACHED`，两处口径未完全对齐。
- 后端 `UserUpdateRequest` 的空邮箱 / 空部门与 `DepartmentUpdateRequest` 的空负责人会被忽略，前端无法通过这些字段清空已填内容。
- 后端更新用户状态未校验「不能禁用自己 / 最后一名管理员」，前端已拦截禁用自己，其余依赖后端后续补齐。
- AI 消息不持久化 `degraded` 标记，刷新页面后降级提示会丢失。
- 分布接口 `status` / `type` / `priority` 的 `label` 仍返回枚举原值，前端用 `constants/enums.ts` 字典兜底为中文；未知枚举值原样展示，保证契约扩展时页面不塌陷。
- Element Plus 仍为全量引入，首屏包体偏大（构建已出现 >500KB 提示），Phase 6 评估按需引入。
- 前端无自动化测试（未引入 Vitest / Playwright），本阶段验收以类型检查、构建与真实浏览器联调为准；Phase 6 视需要补关键交互的组件测试。

后续演进：

1. Phase 6：Java ↔ Python ↔ RabbitMQ ↔ 前端端到端联调，异常与恢复验证，Docker Compose 一键启动与部署。
2. 补齐工单附件、`analytics:export`、死信消息管理端重放，并把 SLA 统计口径与工作台跳转参数对齐。
3. 评估 Element Plus 按需引入与首屏拆包，补充前端关键交互测试。

> 上述第 1、2 项已在 Phase 6 完成并在真实容器中回归，见
> [0006-phase6-e2e-deployment.md](0006-phase6-e2e-deployment.md)。
> 第 3 项中的 Element Plus 按需引入与首屏拆包已于 2026-12-11 落地，实测数据与回归范围见
> [../verification.md](../verification.md) §3.3。
