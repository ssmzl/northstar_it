# 验证记录与已知限制

本文汇总各阶段的真实验证结果、联调中发现并修复的缺陷，以及当前已知限制。README 只保留结论摘要。

## 1. 验证环境

| 项目 | 说明 |
| --- | --- |
| 宿主机 | Windows 11，Docker Desktop（Docker 29 / Compose v5） |
| 中间件（容器） | MySQL 8.0.46、Redis 7.4.12、RabbitMQ 4.3.5（management）、Qdrant v1.20.2 |
| 应用（容器） | `northstar-api`（Temurin 17）、`northstar-agent`（Python 3.12）、`northstar-web`（Nginx 1.27） |
| 模型 | Phase 6 使用真实 `openai_compatible`：DashScope `deepseek-v4.1-flash-1017` 对话，SiliconFlow `BAAI/bge-m3` 嵌入，`SCORE_THRESHOLD=0.1` |
| 数据 | 全部来自真实接口与数据库聚合，未使用演示数据；回归会累积测试工单、附件与死信记录 |

## 2. Phase 6：容器化与端到端回归（2026-12-08）

### 2.1 三端镜像与编排

| 组成 | 实现 |
| --- | --- |
| `backend-java/Dockerfile` | 多阶段构建（Maven → Temurin 17 JRE Alpine），非 root 运行，Maven 依赖用 BuildKit 缓存挂载；支持 `MAVEN_MIRROR_URL` 加速 |
| `agent-python/Dockerfile` | `python:3.12-slim`，以普通包安装，`uvicorn` 监听 `0.0.0.0:8000` |
| `frontend/Dockerfile` + `nginx.conf` | Node 构建静态产物，Nginx 托管 SPA 并把 `/api` 反代到 `backend-java:8080`；关闭代理缓冲以支持 SSE，`client_max_body_size 30m` |
| `docker-compose.yml` | 新增三个应用服务 + `uploads` 命名卷；Java 依赖中间件健康、前端依赖 Java 健康；Python 不阻塞 Java 启动 |
| 容器间地址 | 全部使用服务名（`mysql` / `redis` / `rabbitmq` / `qdrant` / `backend-java` / `agent-python`），`.env` 中面向宿主机的 localhost 地址不会带进容器 |

### 2.2 自动化测试与构建

| 项目 | 结果 |
| --- | --- |
| `docker compose up -d` 一键启动 | 6 个容器全部 healthy，三端与中间件互通 |
| 前端镜像构建 | 容器内 `vue-tsc --noEmit && vite build` 通过 |
| `mvn -o test` | 193 个用例通过，0 失败 |
| `pytest` | 199 个用例通过（conftest 强制 mock 模型，不依赖外部网络） |

### 2.3 主链路（18 项，全部通过）

登录 / 刷新令牌、员工创建工单、`ticket.created` → Python 真实模型分诊、采纳建议写回工单、
知识文档上传 → 真实 Embedding → Qdrant（3 个切片）、检索命中（topScore≈0.75）、
同步问答（3 条引用，8.4s）、SSE 流式（`message` → `done`，无 `error`）、
`it_chat` 工作流运行成功并记录 4 个节点、站内通知、经 Nginx 导出 CSV（BOM + CRLF + 数值与概览一致）。

### 2.4 异常路径（13 项，全部通过）

| 场景 | 结果 |
| --- | --- |
| 未携带令牌 / 非法令牌 | `401` + `40101` |
| 旧刷新令牌重放 | `401`（刷新令牌轮换生效） |
| 员工访问他人（管理员创建）工单 | `403` + `40302` |
| 员工访问死信管理 / 导出 / 用户管理 | `403` + `40301` |
| 知识库上传 `.exe` | `400` + `40001`，提示支持的扩展名 |
| 高阈值检索（`scoreThreshold=0.99`） | `200`，命中 0 条 |
| 不存在工单 / 非法 `slaStatus` / 工单参数校验 | `404` / `400` / `400` |
| 内部 API 缺少 `X-Internal-Token` | `401` + `40101` |

### 2.5 专项回归（23 项，全部通过）

- 工单附件：上传 / 下载内容一致；`.exe` 与伪造 PDF 被拒；11MB 超过业务上限返回 `40001`；
  21MB 经 Nginx 超过 multipart 上限返回 `40001`；第 6 个附件 `42201`；
  终态工单上传 `403`；非上传人删除 `403`；上传人删除后再次删除 / 下载均 `404`。
- `analytics:export`：CSV 含 UTF-8 BOM、CRLF、`Content-Disposition` 文件名；`工单总数` 与
  `/analytics/overview` 一致；非法区间 `40001`；员工调用 `403`。
- 死信：业务失败消息重试 3 次后落库 `PENDING`；管理端可按 messageId 检索；重放后 `REPLAYED`、
  `replayCount=1`，并真实重新投递（再次失败产生新死信）；重复重放 `422`；忽略后不可重放；
  越权 `403`、不存在 `404`。
- 重复消息：同一 `messageId` 投递两次，`sys_mq_consume_log` 仅 1 条、通知只增加 1 条。
- SLA 口径：管理员卡片 14 / 列表 14，工程师卡片 12 / 列表 12；把一条工单创建时间改为 3 天前并
  置超时后，卡片与列表同时 +1，`BREACHED` 筛选同步增加。

### 2.6 模型异常路径（10 项，全部通过）

| 场景 | 结果 |
| --- | --- |
| 检索无结果（阈值调至 0.99） | `degraded=true`、引用 0 条；SSE 正常 `done` |
| 模型不可达 / 超时（地址指向黑洞，超时 3s） | 请求仍 `200`，模板降级回答、`degraded=true`、`modelName=mock`；assistant 消息按降级结果落库 |
| 模型不可用时的工单分诊 | 任务 `SUCCESS`，建议 `reason` 以「规则建议」开头，工单主流程不受影响 |
| Agent 容器停止 | `503` + `50301`，不写入 assistant 消息 |
| 恢复配置后 | 问答恢复（3 条引用、`degraded=false`），检索恢复 3 条命中 |

### 2.7 前端（容器 Nginx）

浏览器实际验证：

- `admin` 登录进入工作台：5 张指标卡、最近工单、全局概览，无错误横幅。
- 工单列表 34 条；详情页展示基本信息、5 个动作按钮、附件区（上传入口与 10MB 提示）、评论、操作历史。
- 服务分析页 4 个 ECharts canvas 正常绘制，`导出 CSV` 按钮可见。
- 系统设置页「MQ 死信」标签列出 7 条记录，含「待处理 / 已重放 / 已忽略」状态与重放、忽略按钮。

### 2.8 本轮修复的缺陷

| 缺陷 | 现象 | 根因 | 修复 |
| --- | --- | --- | --- |
| 死信消费无限重投 | `northstar.dead.q` 中消息每 3 秒被重新投递，死信表始终为空，日志只有 `Republishing failed message` | `@Payload Message` 让 Spring 在调用前用 Jackson 转换报文；非法 JSON 转换失败 → 重试耗尽 → 重新投递回死信队列。另外 `setTrustedPackages("com.northstar.it")` 不覆盖子包，带 `__TypeId__` 的报文被拒绝 | 死信监听改为原生 `SimpleMessageListenerContainer` + `MessageListener`，完全不转换；信任包改为 `com.northstar.it.*`；recoverer 在死信队列自身失败时只记 ERROR 不转发 |
| 显式 AI 分析被静默跳过 | `POST /tickets/{id}/ai/analyze` 返回 202，但 `ai_task` 永久停在 `PENDING`，没有新建议 | `TicketAiConsumer.handleAiRequested` 复用了「1 小时内未采纳建议则跳过」的去重逻辑，工单创建时的自动预生成刚好先生成了建议 | 去重只保留给 `ticket.created` 自动预生成；显式请求只要任务可执行就必须执行 |
| 超大附件返回 50000 | 21MB 附件返回 `50000 系统内部错误` | 超过 Spring multipart 上限的异常没有专门处理，落到兜底 `Exception` 分支 | `GlobalExceptionHandler` 增加 `MaxUploadSizeExceededException` → `40001` 可读提示，与 10MB 业务上限返回一致 |
| 降级回答冒用真实模型名 | 模型不可达时回答由模板生成，但 `modelName` 仍是真实模型，消息表也这样记录 | 模型名在意图节点一次性写入，降级路径没有覆盖 | 对话模板降级与分诊规则兜底都把 `modelName` 标记为 `mock` |
| Python 单测依赖本地 `.env` | 本地配置真实 Key 后 `test_health` 断言失败 | 测试没有隔离运行环境，`Settings` 会读取仓库根目录 `.env` | 新增 `tests/conftest.py` 强制 `LLM_PROVIDER=mock` / `EMBEDDING_PROVIDER=mock` |

## 3. Phase 5：前端业务页面（2026-12-08）

### 3.1 验证记录

本地前端 `5173`、Java `8080`、Python `8000`，LLM 与 Embedding 均为 mock，Qdrant 可达：

| 项目 | 验证方式与结果 |
| --- | --- |
| 类型检查与构建 | `npm run type-check` 通过；`npm run build` 通过（Vite 7.3.8），主包约 1.27 MB、`AnalyticsView` chunk 约 570 KB，gzip 后约 412 KB / 195 KB，构建给出 >500 KB 体积提示 |
| Java 回归 | `mvn -q test` 通过，33 个测试类 / 171 个用例、0 失败 0 错误（本阶段后端仅新增 multipart 配置） |
| 工作台与工单 | `admin` 登录后显示 5 张指标卡与最近工单；创建 `INC-202612-0012`，详情显示「领取 / 分派 / 驳回 / 撤销 / 编辑」动作按钮 |
| AI 助手 | 流式问答可见增量文本与引用标签（引用《企业 VPN 使用与故障排查》等），`POST /ai/conversations/{id}/messages/stream` 返回 200 |
| 知识库 | 检索「VPN 连接不上」返回 4 条带分数与片段的结果 |
| Agent 工作流 | 触发 `it_chat` 得 `RUN-20261208-0003`，详情显示 `intent` / `retrieve` / `answer` / `finalize` 4 条节点 |
| 服务分析 | 趋势、分布、SLA 环形、AI 指标共 4 个图表 canvas 正常渲染 |
| 组织与权限 / 系统设置 | 用户 5、角色 3、部门 4 加载正常；系统配置 6 项、审计日志 20 条加载正常 |
| 权限体验 | `chensy` 侧边栏仅工作台 / 工单管理 / 知识库 / AI 助手，工单列表仅本人数据，详情无「内部评论」选项 |
| 工程师链路 | `zhouqm` 领取 `INC-202612-0012` → `PENDING_PROCESS`，受理 → `PROCESSING`，提交方案 → `PENDING_CONFIRM`（API 验证） |

### 3.2 Phase 5 补齐记录

| 项目 | 实现内容 |
| --- | --- |
| 工单附件 | `sys_ticket_attachment` 落库 + 本地存储（扩展名白名单、MIME 一致性、文件头魔数、UUID 文件名、SHA-256）；`POST /tickets/{id}/attachments`、`GET /tickets/attachments/{id}/download`、`DELETE /tickets/attachments/{id}`；详情返回 `attachments` 与 `canDelete`，`allowedActions` 增加 `UPLOAD_ATTACHMENT`；工单进入终态后禁止增删 |
| `analytics:export` | `GET /analytics/export?range=30d` 输出聚合指标 CSV（UTF-8 BOM、CRLF、公式注入防护、RFC 5987 文件名），方法级 `@PreAuthorize` 单独校验 `analytics:export`；服务分析页新增「导出 CSV」按钮 |
| 死信管理端重放 | V4 迁移新增 `sys_dead_letter_message` 与 `system:mq:manage` 权限；`DeadLetterConsumer` 把原始报文、路由键、失败原因落库；`/system/mq/dead-letters` 提供分页、重放、忽略，系统设置页新增「MQ 死信」标签页 |
| SLA 口径对齐 | 新增 `TicketSlaCriteria` 作为唯一口径：列表筛选、行内 SLA 标签、工作台 `slaAtRisk` 共用同一实现；工作台卡片跳转改为 `slaStatus=ATTENTION`；同时修正「已关闭未超时工单被误判为超时」的旧逻辑 |

上述补齐项的容器端到端回归见第 2.5 节。

### 3.3 前端按需引入与首屏拆包（2026-12-11 后续优化）

Element Plus 由全量引入改为按需引入，同时去掉图标库的全量注册（`@element-plus/icons-vue` 全量注册约 167 kB）。
改动集中在 `frontend/vite.config.ts`、`frontend/src/main.ts`、`frontend/src/App.vue`、`frontend/src/components.d.ts`。

| 项目 | 实现 |
| --- | --- |
| 图标 | 删除 `main.ts` 中的全量注册循环；模板用到的图标在各页面显式导入（已逐文件校验，无依赖全局注册的用法） |
| 组件 | `unplugin-vue-components` + `ElementPlusResolver`，组件按使用位置注入到对应页面，随路由 chunk 加载；`dirs: []` 保证项目自有组件仍显式 import |
| 样式 | 去掉 `element-plus/dist/index.css`，改为 `theme-chalk/base.css` + 组件样式由 resolver 注入；`ElMessage` / `ElMessageBox` / `ElLoading` 属非模板用法，样式在 `main.ts` 显式引入 |
| 指令与语言包 | `v-loading` 显式 `app.directive('loading', ElLoading.directive)`；`app.use(ElementPlus, { locale })` 改为 `<el-config-provider :locale="zhCn">` |

首屏体积（生产构建，`/` 路由的静态依赖闭包：入口 + Layout + 工作台 + 其共享组件 chunk）：

| 指标 | 改造前 | 改造后 |
| --- | --- | --- |
| 入口 JS | 1238.3 kB / 401.7 kB gzip | 266.4 kB / 99.9 kB gzip |
| 入口 CSS | 355.8 kB / 47.4 kB gzip | 18.7 kB / 4.1 kB gzip |
| 首屏合计 | 1615.7 kB / 458.6 kB gzip | 602.8 kB / 222.0 kB gzip |

验证方式与结果：

- `npm run type-check` 与 `npm run build` 均通过；构建仍可能出现 >500 KB 提示，来自 `AnalyticsView` 的 ECharts chunk（约 558 kB，仅访问 `/analytics` 时加载）。
- 浏览器回归（真实登录 `admin`）覆盖：工作台指标卡与最近工单表格、工单列表（12 列表格、分页「共 35 条」、日期范围面板中文）、创建工单对话框、知识库分类树与上传控件、组织与权限用户表与编辑弹窗、工单详情时间线与评论/附件区；控制台无 `Failed to resolve component`、CSS 加载失败与 Vue 运行时异常。
- 主题色校验：`theme-chalk/base.css` 的 `:root` 变量块只在入口 CSS 出现一次，路由 CSS 中没有 Element Plus 默认主色，`main.css` 的品牌绿覆盖不会被后加载的样式顶掉。
- 未覆盖：`/analytics`、`/assistant`、`/agent` 三页本次未重新点测（改动只影响外层组件与样式注入方式）。

## 4. Phase 4：Python RAG 与 Agent（2026-12-07）

真实容器（MySQL / Redis / RabbitMQ / Qdrant）下启动 Java 与 Python 后实际验证：

| 项目 | 验证方式与结果 |
| --- | --- |
| 自动化测试 | `pytest` 199 项、`mvn test` 170 项通过（含 Phase 3 既有用例） |
| Flyway V3 | 自动执行 V3 种子：`it_chat` / `it_triage` 两条 PUBLISHED 工作流、4 个根分类与 2 个子分类 |
| 文档入库 | 上传样例 Markdown 返回 202 → 索引消费者调用 Python → 回调 `PARSED`，`chunkCount=3`，Qdrant `points_count=3`；重新解析后旧版本向量被清理 |
| 检索与问答 | 检索返回 3 条命中；同步问答返回 3 条引用、`degraded=false`、`runNo`，回答声明“未执行任何操作” |
| SSE | 连续 `message` 后收到 `done`（含 `assistantMessageId`、`runNo`），事件顺序符合契约 |
| 工单 AI | 创建工单自动生成 `CLASSIFY` 建议（INCIDENT / MEDIUM / 网络与 VPN），采纳后写入问题分类与 `EDIT` 历史 |
| Agent 运行 | `it_chat` 触发返回 202，Python 回写 `SUCCESS`，节点 `intent → retrieve → answer → finalize` 共 4 条 |
| AI 统计 | `/analytics/ai` 建议数 / 采纳率 / 任务成功率 / 工作流成功率与运行列表一致 |
| 降级与恢复 | 停止 Python 后问答返回 `50301` 且不写 assistant 消息；上传返回 202 但索引置 `FAILED`；重启后可重新解析成功 |
| 向量一致性 | 删除文档后 Qdrant 点数由 6 降为 3；停用文档检索命中 0，重新启用恢复 3 条 |
| 内部 API | 缺少令牌或操作人头返回 401 + `40101`；合法请求只返回最小字段集 |

## 5. Phase 3：Java 核心业务（2026-12-06）

Phase 3 已实际验证（本机 Docker：MySQL 8.0.46 / Redis 7.4.12 / RabbitMQ 4.3.5 / Qdrant v1.20.2）：

| 项目 | 验证方式与结果 |
| --- | --- |
| Java 单元测试 | `mvn test` 24 个用例通过（工单状态机、SLA 计算、编号生成、动作权限、MQ 消费幂等、统一响应、健康检查） |
| Flyway | 启动时自动执行 V2 种子迁移：42 个权限点、3 个内置角色、4 个演示账号、4 条 SLA 策略与 6 项系统配置 |
| 认证 | 登录 / 刷新 / 注销 / 改密经 curl 验证；旧刷新令牌复用返回 401，注销后访问令牌失效 401，禁用账号登录 422 |
| RBAC | 管理员 36 个权限码、ALL 数据范围；员工访问 `/system/users` 返回 403；非处理人查看工单返回 403；修改用户角色后权限快照即时刷新（13 → 27） |
| 工单 | 创建 → 分派 → 受理 → 解决 → 确认全链路通过；编号形如 `INC-202612-0001`；乐观锁冲突 409、非法流转 409、重开 3 次后第 4 次 422 |
| 评论与历史 | 内部评论对普通员工不可见；越权删除评论 403；历史动作 `CREATE/ASSIGN/START/RESOLVE/CONFIRM` 完整 |
| MQ | 四个队列与死信拓扑创建成功；重复投递同一 `messageId` 只产生一条通知；失败消息重试后进入 `northstar.dlx`，消费日志标记 `DEAD` |
| 定时任务 | 加速调度下验证：72h 待确认 → `RESOLVED`（SYSTEM 历史）、已解决 → `CLOSED`（SYSTEM 历史）、SLA 超时置 `sla_breached=1` 并通知处理人且 24h 去重 |
| 审计与统计 | 审计日志含成功与失败记录；概览 / 趋势 / 分布 / SLA 指标与数据库聚合一致，无已关闭工单时 `slaRate` 为 `null` |

## 6. 已知限制

- 中间件镜像统一使用上表记录的实测版本（MySQL 8.0.46 / Redis 7.4.12 / RabbitMQ 4.3.5 / Qdrant v1.20.2），
  `docker-compose.yml` 与 `.env.example` 的默认值已与之一致，无需依赖镜像覆盖变量。
- 首次 `docker compose build` 需要下载 Maven / PyPI / npm 依赖；Maven Central 在本机实测约 57KB/s，
  不配置 `MAVEN_MIRROR_URL` 时 Java 镜像构建可能需要较长时间。
- Nginx 启动时解析 `backend-java` 地址，后端容器重建换 IP 后需 `docker compose restart frontend`。
- SSE 的客户端断开、上游超时与错误事件顺序有单元测试与容器回归覆盖，但未做网络抖动与长时间压测。
- MCP Server、多 Agent 协作、人工审批节点未实现（按需再引入，不为展示技术名词而引入）。
- 前端无自动化测试（未引入 Vitest / Playwright），验收以 `vue-tsc`、`vite build` 与浏览器实际操作为准。
- 对话触发的 Agent 运行（`bizType=CONVERSATION`）后端不落节点步骤，运行详情显示「暂无节点步骤」；
  工作流触发的运行正常记录 4 个节点。
- 后端 `UserUpdateRequest` 的空邮箱 / 空部门与 `DepartmentUpdateRequest` 的空负责人会被忽略，前端无法清空这些字段。
- 后端更新用户状态未校验「不能禁用自己 / 最后一名管理员」，前端仅拦截了禁用自己。
- AI 消息不持久化 `degraded` 标记，刷新页面后降级提示会丢失；降级回答的 `model_name` 已标记为 `mock`。
  分布接口 `status` / `type` / `priority` 的 `label` 仍返回枚举原值，由前端字典兜底为中文。
- 死信重放会按原始报文重新投递；若报文本身不可处理会再次进入死信（已覆盖），运维上应先修复根因再重放。
- SLA 扫描、自动确认与自动归档用加速调度验证过逻辑，未按生产默认间隔做长时间等待验证。
- 回归在开发库累积了测试工单、附件与死信记录；演示环境应使用独立数据库并在演示前重置。
- 前端已完成 Element Plus 按需引入与首屏拆包（见第 3.3 节）：不再有 `element-plus/dist/index.css` 兜底，新增非模板用法（如 `ElNotification`）时需在 `main.ts` 补对应的 `theme-chalk/el-*.css`，否则样式缺失但不报错。
- 移动端仅做响应式适配，未做真机验证。
- 未引入 Spotless / ArchUnit（ADR-0002 P7 选择 Phase 3 视情况再定）。
