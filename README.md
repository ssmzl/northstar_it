# Northstar IT｜企业 IT 智能服务台

面向单一企业内部员工的 IT 服务管理系统：员工提交故障、权限申请与服务请求，IT 工程师受理、分派、处理与关闭，管理员维护组织权限、知识库与服务策略。AI 用于辅助分类、知识检索与故障诊断，但不绕过权限、不自动执行高风险操作。

## 当前状态

**Phase 0（仓库勘察）、Phase 1（需求 / 架构 / 数据库 / API 设计）、Phase 2（基础设施与三端工程骨架）、Phase 3（Java 核心业务）、Phase 4（Python RAG 与 Agent）、Phase 5（前端业务页面）、Phase 6（端到端联调、异常路径回归与容器化部署）已完成。**

Phase 6 完成内容：Java / Python / 前端全部容器化并由 Docker Compose 一键启动；在真实容器 + 真实模型
（`openai_compatible`）下完成主链路、鉴权越权、重复消息、重试死信、模型超时、检索无结果、工单附件、
`analytics:export`、死信重放与工作台 SLA 口径的端到端回归，并修复了 4 个联调缺陷（详见
[0006-phase6-e2e-deployment.md](docs/decisions/0006-phase6-e2e-deployment.md)）。Java 单测 193 项、Python 199 项全部通过。

Phase 5 已实现（前端）：登录与鉴权链路、工作台、工单列表与详情、知识库、AI 助手（SSE 流式）、Agent 工作流与运行记录、组织与权限、服务分析（ECharts）与系统设置共 9 个业务页面，全部连接真实接口，不再使用原型模拟数据。

| 页面 / 能力 | 实现内容 |
| --- | --- |
| 认证 | 登录页、JWT 存取、`/auth/me` 权限加载、访问令牌过期单飞刷新并重放一次、退出登录、修改密码；侧边栏菜单按权限码过滤，路由守卫无令牌跳登录、权限不足回工作台 |
| 工作台 | 指标卡与最近工单、通知面板；后端返回 `null` 的字段不渲染数字，不补 0 |
| 工单中心 | 列表多条件筛选与分页、创建工单、详情按后端 `allowedActions` 渲染动作、评论（内部评论按权限）、历史、AI 建议轮询与采纳 |
| 知识库 | 分类树、上传（扩展名 / 大小前置校验）、解析状态轮询、启停 / 重解析 / 删除、检索调试 |
| AI 助手 | 会话列表、多轮问答、`fetch` + `ReadableStream` 消费 SSE、引用来源、停止生成、降级提示 |
| Agent 工作流 | 工作流列表与状态维护、触发运行、运行记录与节点步骤 |
| 组织与权限 / 系统设置 | 用户 / 部门 / 角色三个标签页；按类型渲染的系统配置、审计日志筛选与详情 |
| 服务分析 | 7d / 30d / 90d 与 day / week 切换，趋势、分布、SLA、AI 指标 4 个 ECharts 图表；比例为 `null` 显示「—」，无数据显示空态 |

Phase 5 的范围、关键决策与遗留问题见 [0005-phase5-frontend.md](docs/decisions/0005-phase5-frontend.md)；验证记录见下节。本阶段未改动后端业务逻辑与接口契约，后端仅新增 multipart 上限配置。

### Phase 5 验证记录（2026-12-08）

本地前端 `5173`、Java `8080`、Python `8000`，LLM 与 Embedding 均为 mock，Qdrant 可达；未使用演示数据：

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

未验证 / 未实现：前端自动化测试、移动端真机、真实模型服务（本次全程 mock）。工单附件、`analytics:export` 导出、死信管理端重放与工作台 SLA 口径对齐已在本轮补齐，见下节。

### Phase 5 补齐记录（2026-12-08）

| 项目 | 实现内容 |
| --- | --- |
| 工单附件 | `sys_ticket_attachment` 落库 + 本地存储（扩展名白名单、MIME 一致性、文件头魔数、UUID 文件名、SHA-256）；`POST /tickets/{id}/attachments`、`GET /tickets/attachments/{id}/download`、`DELETE /tickets/attachments/{id}`；详情返回 `attachments` 与 `canDelete`，`allowedActions` 增加 `UPLOAD_ATTACHMENT`；工单进入终态后禁止增删 |
| `analytics:export` | `GET /analytics/export?range=30d` 输出聚合指标 CSV（UTF-8 BOM、CRLF、公式注入防护、RFC 5987 文件名），方法级 `@PreAuthorize` 单独校验 `analytics:export`；服务分析页新增「导出 CSV」按钮 |
| 死信管理端重放 | V4 迁移新增 `sys_dead_letter_message` 与 `system:mq:manage` 权限；`DeadLetterConsumer` 把原始报文、路由键、失败原因落库（自身不抛异常，避免无限重投）；`/system/mq/dead-letters` 提供分页、重放、忽略，系统设置页新增「MQ 死信」标签页 |
| SLA 口径对齐 | 新增 `TicketSlaCriteria` 作为唯一口径：列表筛选、行内 SLA 标签、工作台 `slaAtRisk` 共用同一实现；工作台卡片跳转改为 `slaStatus=ATTENTION`（未关闭且临期或已超时），卡片数字与列表条数由同一 SQL 条件决定；同时修正了「已关闭未超时工单被误判为超时」的旧逻辑 |

验证范围：`mvn -q test` 全部通过（新增 `TicketSlaCriteriaTest`、`TicketAttachmentServiceImplTest`、`DeadLetterMessageServiceImplTest`、`AnalyticsExportCsvTest`），`npm run build`（`vue-tsc --noEmit` + `vite build`）通过；本轮未执行真实容器端到端回归。

### Phase 6 容器化与端到端回归（2026-12-08）

三端镜像与编排：

| 组成 | 实现 |
| --- | --- |
| `backend-java/Dockerfile` | 多阶段构建（Maven → Temurin 17 JRE Alpine），非 root 运行，Maven 依赖用 BuildKit 缓存挂载；支持 `MAVEN_MIRROR_URL` 加速 |
| `agent-python/Dockerfile` | `python:3.12-slim`，以普通包安装，`uvicorn` 监听 `0.0.0.0:8000` |
| `frontend/Dockerfile` + `nginx.conf` | Node 构建静态产物，Nginx 托管 SPA 并把 `/api` 反代到 `backend-java:8080`；关闭代理缓冲以支持 SSE，`client_max_body_size 30m` |
| `docker-compose.yml` | 新增三个应用服务 + `uploads` 命名卷；Java 依赖中间件健康、前端依赖 Java 健康；Python 不阻塞 Java 启动 |
| 容器间地址 | 全部使用服务名（`mysql` / `redis` / `rabbitmq` / `qdrant` / `backend-java` / `agent-python`），`.env` 中面向宿主机的 localhost 地址不会带进容器 |

真实容器 + 真实模型（DashScope 对话 / SiliconFlow BGE-M3 嵌入）回归结果（详细数据见 ADR-0006）：

| 回归集 | 结果 |
| --- | --- |
| 自动化测试 | `mvn -o test` 193 项通过；`pytest` 199 项通过（mock 模型，离线可重复） |
| 主链路 18 项 | 登录 / 刷新、员工建单、MQ → 真实模型分诊、采纳建议、知识上传与真实向量入库（3 切片）、检索命中（0.75）、同步问答（3 引用 / 8.4s）、SSE、`it_chat` 运行（4 节点）、通知、经 Nginx 导出 CSV 全部通过 |
| 异常路径 13 项 | 未登录 / 非法令牌 / 旧刷新令牌重放 / 跨用户工单 / 死信与导出越权 / 非法文件类型 / 高阈值无结果 / 404 / 非法参数 / 内部 API 缺令牌，全部返回预期错误码 |
| 专项 23 项 | 附件（大文件、非法类型、数量上限、终态、越权删除、删除后不可访问）、`analytics:export`（BOM / CRLF / 数值一致 / 越权）、死信（落库、检索、重放、重复重放、忽略、真实再投递）、重复消息幂等、SLA 卡片与列表口径一致，全部通过 |
| 模型异常 10 项 | 无检索结果降级、模型不可达降级（`degraded=true`、`modelName=mock`）、分诊回退规则、Agent 容器停止返回 `50301` 且不写 assistant 消息、恢复后正常问答与检索，全部通过 |
| 前端（容器） | `admin` 登录工作台、工单列表 34 条与详情（动作 / 附件 / 评论 / 历史）、服务分析 4 个图表与导出按钮、系统设置「MQ 死信」7 条记录与重放按钮，均正常且无错误横幅 |

本轮修复的联调缺陷：

1. **死信消费无限重投**：`@Payload Message` 导致 Spring 在调用前用 Jackson 转换非法 JSON 失败，消息每次重试后又被投回死信队列。
   改为原生 `SimpleMessageListenerContainer` + `MessageListener`，信任包改为 `com.northstar.it.*`，并让 recoverer 在死信队列自身失败时只记日志不转发。
2. **显式 AI 分析被静默跳过**：`ticket.ai.requested` 复用了自动预生成的去重条件，手动分析任务永久停在 `PENDING`。
   去重只保留给 `ticket.created`，显式请求始终执行。
3. **超大附件返回 50000**：新增 `MaxUploadSizeExceededException` 处理，统一返回 `40001` 可读提示。
4. **降级回答冒用真实模型名**：模型失败走模板 / 规则兜底时 `modelName` 统一为 `mock`。
5. 附带修复 Python 单测依赖本地 `.env` 的问题（新增 `tests/conftest.py` 强制 mock 供应商）。


Phase 4 已实现（Java + Python）：

| 模块 | 实现内容 |
| --- | --- |
| 知识库 | 分类树（Redis 缓存，TTL 10 分钟）、文档上传（扩展名 / MIME / 魔数 / 大小校验 + SHA-256）、列表 / 详情 / 编辑 / 启停 / 删除 / 重新解析、检索调试代理 |
| 索引链路 | 上传与删除事件经 RabbitMQ 投递，`KnowledgeIndexConsumer` 以 multipart 调用 Python `/api/v1/documents/index`；Python 解析 → 切片 → Embedding → 写入 Qdrant，解析结果回写 `/internal/v1/knowledge/documents/{id}/parse-result`（版本过期忽略） |
| RAG | Python `/api/v1/rag/search`：Qdrant payload 过滤（`enabled` / `categoryId`）、阈值与去重截断，返回文档标题、切片序号、相似度与摘要 |
| AI 会话 | 会话与消息落库、同步问答、SSE 流式问答（`message` / `citation` / `done` / `error`）、单用户 20 次/分钟限流、每次问答记录一条 `it_chat` 运行与节点 |
| 工单 AI 建议 | `POST /tickets/{id}/ai/analyze` 异步任务、`ticket.created` 自动预生成、Python `/triage` 建议写入 `ai_suggestion`、采纳后更新优先级 / 问题分类或写内部评论 |
| Agent 工作流 | 内置 `it_chat`（意图 → 条件分支 → 检索 / 工单工具 → 回答 → 汇总）与 `it_triage`（分诊 → 检索 → 分类 → 汇总）；运行与节点查询、超时扫描 |
| 内部 API | `/internal/v1/**` 独立令牌过滤链（`X-Internal-Token` + `X-Actor-User-Id` 重新加载权限），工单摘要 / 历史 / 评论、用户简要信息、解析结果与运行回写 |
| 统计 | `GET /api/v1/analytics/ai`：建议数、采纳率、任务成功率、工作流成功率，全部来自真实表聚合 |

Phase 4 的范围、关键决策与契约差异见 [0004-phase4-python-rag-agent.md](docs/decisions/0004-phase4-python-rag-agent.md)；可执行的验证顺序见下文“Phase 4 演示流程”。

### Phase 4 验证记录（2026-12-07）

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

### Phase 3 验证记录（2026-12-06）

Phase 3 已实际验证（本机 Docker：MySQL 8.0.46 / Redis 7.4.12 / RabbitMQ 4.3.5 / Qdrant v1.20.3）：

| 项目 | 验证方式与结果 |
| --- | --- |
| Java 单元测试 | `mvn test` 24 个用例通过（工单状态机、SLA 计算、编号生成、动作权限、MQ 消费幂等、统一响应、健康检查） |
| Flyway | 启动时自动执行 V2 种子迁移：42 个权限点、3 个内置角色、4 个演示账号、4 条 SLA 策略与 6 项系统配置 |
| 认证 | 登录 / 刷新 / 注销 / 改密经 curl 验证；旧刷新令牌复用返回 401，注销后访问令牌失效 401，禁用账号登录 422 |
| RBAC | 管理员 36 个权限码、ALL 数据范围；员工访问 `/system/users` 返回 403；非处理人查看工单返回 403；修改用户角色后权限快照即时刷新（13 → 27） |
| 工单 | 创建 → 分派 → 受理 → 解决 → 确认全链路通过；编号形如 `INC-202612-0001`；乐观锁冲突 409、非法流转 409、重开 3 次后第 4 次 422 |
| 评论与历史 | 内部评论对普通员工不可见；越权删除评论 403；历史动作 `CREATE/ASSIGN/START/RESOLVE/CONFIRM` 完整 |
| MQ | 四个队列与死信拓扑创建成功；重复投递同一 `messageId` 只产生一条通知；失败消息重试后进入 `northstar.dlx`，死信消费者记录，消费日志标记 `DEAD` |
| 定时任务 | 加速调度下验证：72h 待确认 → `RESOLVED`（SYSTEM 历史）、已解决 → `CLOSED`（SYSTEM 历史）、SLA 超时置 `sla_breached=1` 并通知处理人且 24h 去重 |
| 审计与统计 | 审计日志含成功与失败记录；概览 / 趋势 / 分布 / SLA 指标与数据库聚合一致，无已关闭工单时 `slaRate` 为 `null` |

上述验证之外的未覆盖项统一记录在“已知遗留”，不再重复列出。

## 文档

| 文档 | 内容 |
| --- | --- |
| [requirements.md](docs/requirements.md) | 角色权限矩阵、工单状态机、知识库与 AI 流程、指标口径、验收标准 |
| [architecture.md](docs/architecture.md) | 系统架构图、模块边界、时序图、通信边界、缓存、MQ、部署拓扑、关键取舍 |
| [database-er.md](docs/database-er.md) | ER 图、24 张表字段、索引与唯一约束、删除策略 |
| [api-contracts.md](docs/api-contracts.md) | REST API、内部 API、Python 契约、MQ 事件 schema、SSE |
| [0001-architecture-baseline.md](docs/decisions/0001-architecture-baseline.md) | 技术决策记录（Accepted）与确认结论 |
| [0002-phase2-scaffolding.md](docs/decisions/0002-phase2-scaffolding.md) | Phase 2 范围、验证方式与版本锁定 |
| [V1__init_schema.sql](backend-java/src/main/resources/db/migration/V1__init_schema.sql) | MySQL 8.4 表结构（Flyway V1，24 张表） |
| [V2__seed_rbac.sql](backend-java/src/main/resources/db/migration/V2__seed_rbac.sql) | 权限点、内置角色、演示账号、SLA 策略与系统配置（Flyway V2） |
| [V3__seed_ai.sql](backend-java/src/main/resources/db/migration/V3__seed_ai.sql) | 内置工作流 `it_chat` / `it_triage` 与知识分类（Flyway V3） |
| [0003-phase3-java-core.md](docs/decisions/0003-phase3-java-core.md) | Phase 3 范围、关键决策与验证记录 |
| [0004-phase4-python-rag-agent.md](docs/decisions/0004-phase4-python-rag-agent.md) | Phase 4 范围、关键决策、契约差异与验证记录 |
| [0005-phase5-frontend.md](docs/decisions/0005-phase5-frontend.md) | Phase 5 页面与路由、关键决策、验证记录与已知限制 |
| [0006-phase6-e2e-deployment.md](docs/decisions/0006-phase6-e2e-deployment.md) | Phase 6 容器化决策、端到端回归矩阵、联调缺陷与修复、遗留 |

## 技术栈（已锁定版本）

| 层 | 技术 |
| --- | --- |
| 前端 | Vue 3.5、TypeScript 5.9、Vite 7.3、Vue Router 4.6、Pinia 3.0、Axios 1.22、Element Plus 2.14（全量引入）、ECharts 6.1（按需注册）、@element-plus/icons-vue 2.3.2（全局注册） |
| Java 后端 | JDK 17、Spring Boot 3.5.16、Spring Security、JJWT 0.12、MyBatis-Plus 3.5.19、MySQL 8.4、Redis 7.4、RabbitMQ 4.3、Flyway |
| Python Agent | Python 3.12、FastAPI、pydantic-settings、LangGraph、langchain-core、langchain-openai、qdrant-client、pypdf、python-docx |
| 部署 | Docker Compose（MySQL / Redis / RabbitMQ / Qdrant + Java / Python / 前端六个服务，一键启动） |

## 目录结构

```text
Northstar/
├── docker-compose.yml   # 六个服务的一键编排（中间件 + Java + Python + 前端）
├── .env.example         # 环境变量模板，复制为 .env 使用
├── docs/                # 需求、架构、数据库、API 契约与 ADR
├── backend-java/        # Spring Boot 服务（含 Flyway 迁移脚本、Dockerfile）
├── agent-python/        # FastAPI 服务（含 Dockerfile）
├── frontend/            # Vue 3 前端（src/api 接口层、src/stores、src/components/common、src/views 页面、Dockerfile + nginx.conf）
└── 页面原型/             # 既有交互稿，只读参考
```

## 本地环境要求

- JDK 17：本机 `java` 仍指向 1.8，构建前需把 `JAVA_HOME` 指向 `C:\Users\lc\.jdks\ms-17.0.16`
- Maven 3.9+
- Node.js 20+ 与 npm（本机 Node 24 / npm 11）
- Python 3.11+
- Docker Desktop（Phase 2 起需要）

配置模板见 [.env.example](.env.example)，复制为 `.env` 后填入本地值；`.env` 不提交到 Git。

## 启动步骤

### 方式一：Docker Compose 一键启动（推荐）

```powershell
# 0. 准备配置
Copy-Item .env.example .env
# 必须填写：JWT_SECRET（≥32 字节）、INTERNAL_TOKEN；模型默认 mock，可不填 Key
# 国内网络建议设置：MAVEN_MIRROR_URL=https://maven.aliyun.com/repository/public

# 1. 启动全部服务（MySQL / Redis / RabbitMQ / Qdrant + Java + Python + 前端）
docker compose up -d --build
docker compose ps

# 2. 验证
# 前端：http://localhost:5173
# Java：http://localhost:8080/api/v1/health
# Python：http://localhost:8000/health
# 依赖明细：http://localhost:8080/actuator/health

# 3. 常用运维
docker compose logs -f backend-java
docker compose restart frontend   # 后端容器重建换 IP 后，Nginx 需重启重新解析服务名
docker compose down               # 停止，保留数据卷
docker compose down -v            # 清空数据库 / 向量库 / 上传文件（谨慎）
```

容器内地址全部走服务名，`.env` 中指向 localhost 的 `SPRING_DATASOURCE_URL` / `PYTHON_BASE_URL` 等
不会带进容器；`.env` 里只需要维护密码、令牌和模型配置。Docker Hub 不可达时，可在 `.env` 中通过
`MYSQL_IMAGE` / `REDIS_IMAGE` / `RABBITMQ_IMAGE` / `QDRANT_IMAGE` 指向本机已有镜像
（本次验证即为 mysql:8.0 等本机镜像，默认仍锁定 8.4.13 等版本）。

### 方式二：本机分别启动三端（开发调试）

```powershell
# 1. 只启动中间件
docker compose up -d mysql redis rabbitmq qdrant
docker compose ps

# 2. 把 .env 导入当前会话（Java 只读环境变量，不会自动读取 .env 文件）
Get-Content .env | Where-Object { $_ -match '^\s*[^#\s].*=' } | ForEach-Object {
    $key, $value = $_ -split '=', 2
    Set-Item -Path "Env:$($key.Trim())" -Value $value.Trim()
}
# 关键变量：JWT_SECRET、INTERNAL_TOKEN（Java 与 Python 必须一致）、INTERNAL_BASE_URL、
# SPRING_DATASOURCE_*、SPRING_REDIS_*、SPRING_RABBITMQ_*、PYTHON_BASE_URL、UPLOAD_ROOT

# 3. Java（JAVA_HOME 指向 JDK 17）
$env:JAVA_HOME = "C:\Users\lc\.jdks\ms-17.0.16"
cd backend-java
mvn spring-boot:run

# 4. Python：首次安装依赖，之后只需启动
cd agent-python
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -e ".[dev]"
cd ..
# 回到仓库根目录启动，pydantic-settings 才会读到根目录的 .env（内部令牌与 Java 保持一致）
agent-python\.venv\Scripts\python.exe -m uvicorn app.main:app --app-dir agent-python --host 127.0.0.1 --port 8000

# 5. 前端
cd frontend
npm install
npm run dev
# http://localhost:5173 ，/api 由 Vite 代理到 http://localhost:8080
```

注意：本机 3306 已被本地 MySQL 9.5 占用，因此 Compose 的 MySQL 宿主端口默认映射为 **3307**（容器内仍是 3306）。`SPRING_DATASOURCE_URL` 默认也指向 `localhost:3307`，无需额外修改。

Mock 模式：`.env` 保持 `LLM_PROVIDER=mock`、`EMBEDDING_PROVIDER=mock` 时，索引、检索、问答、分诊与工作流全部可离线运行，**不需要任何模型 API Key**；回答中的 `modelName` 为 `mock`，属于本地占位实现，不代表真实模型效果。切换为 `openai_compatible` 需配置 `LLM_BASE_URL` / `LLM_API_KEY` / `EMBEDDING_BASE_URL` / `EMBEDDING_API_KEY`，容器模式执行
`docker compose up -d --force-recreate backend-java agent-python`，本机模式重启两个进程。模型不可达时不会让请求失败：回答降级为模板文本并标记 `degraded=true`、`modelName=mock`。Mock Embedding 的相似度整体偏低，`SCORE_THRESHOLD` 默认 0.1；接入真实嵌入模型后建议调回 0.3 左右并重新评估切片与 `topK`。

同一台机器同时启动 Java 与 Python 时，务必保证两边的内部令牌一致：Java 读 `INTERNAL_TOKEN`，Python 读同一键（根目录 `.env`），否则 `/internal/v1/**` 一律返回 `40101`。

## 演示账号

仅用于本地开发与演示，密码统一为 `Northstar@2026`；生产环境必须修改或删除这些账号。

| 账号 | 角色 | 部门 | 说明 |
| --- | --- | --- | --- |
| `admin` | 系统管理员 | 信息技术部 | 全部权限、`ALL` 数据范围 |
| `zhouqm` | IT 服务工程师 | 信息技术部 | 查看待分派池、受理与解决工单 |
| `wangln` | IT 服务工程师 | 信息技术部 | 第二个可分配工程师 |
| `chensy` | 普通员工 | 研发中心 | 提交、确认、重开本人工单 |

各角色可见菜单由 `/auth/me` 返回的 `permissions` 决定（仅影响体验，权限仍由后端逐接口校验）：

| 账号 | 可见菜单 |
| --- | --- |
| `admin` | 工作台、工单管理、知识库、AI 助手、Agent 工作流、组织与权限、服务分析、系统设置（全部 8 项） |
| `zhouqm` / `wangln` | 工作台、工单管理、知识库、AI 助手、Agent 工作流、服务分析；无「组织与权限」「系统设置」 |
| `chensy` | 工作台、工单管理、知识库、AI 助手；工单列表仅本人数据，详情无「内部评论」选项 |

## Phase 4 演示流程

以下步骤均以 `admin` 登录（拥有全部权限），接口真实调用 Java → Python → Qdrant，不依赖演示数据。

1. 登录：`POST /api/v1/auth/login`，body `{"username":"admin","password":"Northstar@2026"}`，后续请求带 `Authorization: Bearer {accessToken}`。
2. 上传样例知识文档：`POST /api/v1/knowledge/documents`（multipart）：`file=@agent-python/tests/fixtures/knowledge_vpn.md`、`title=企业 VPN 连接与故障排查`、可选 `categoryId`（如 `GET /api/v1/knowledge/categories/tree` 中的 `office_network_vpn`）。返回 `202 { "id": 1, "parseStatus": "UPLOADED" }`。
3. 等待解析完成：轮询 `GET /api/v1/knowledge/documents/{id}` 直到 `parseStatus=PARSED`（并显示 `chunkCount`）；失败时为 `FAILED` 且带 `parseError`。`PARSING` 超过 10 分钟的文档会被定时任务置为 `FAILED`，可调用 `POST /api/v1/knowledge/documents/{id}/reparse` 重试。
4. 知识检索：`POST /api/v1/knowledge/search`，body `{"query":"VPN 连接不上","topK":5}`，应返回该文档的切片、相似度与摘要（`documentId / documentTitle / chunkIndex / score / snippet`）。
5. 创建会话并同步提问：`POST /api/v1/ai/conversations`（`{"title":null,"mode":"AUTO"}`）→ `POST /api/v1/ai/conversations/{id}/messages`（`{"content":"VPN 连不上应该怎么排查？"}`），响应包含 `citations`、`modelName`、`latencyMs`、`runNo`、`degraded`。
6. SSE 流式问答：`POST /api/v1/ai/conversations/{id}/messages/stream`，依次收到 `message` / `citation` / `done`；异常时先 `error` 再 `done`。
7. 创建工单触发 AI 建议：`POST /api/v1/tickets` 创建工单（`ticket.created` 事件异步预生成建议），或 `POST /api/v1/tickets/{id}/ai/analyze` 手动触发；轮询 `GET /api/v1/tickets/{id}/ai/suggestions` 拿到 `CLASSIFY` 建议后，`POST /api/v1/tickets/{id}/ai/suggestions/{suggestionId}/adopt` 采纳。采纳后工单优先级 / 问题分类更新并写 `EDIT` 历史。
8. 触发 `it_chat` 工作流：`GET /api/v1/agent/workflows` 取 `it_chat` 的 `id`，`POST /api/v1/agent/workflows/{id}/run`，body `{"input":{"question":"VPN 连不上怎么办"}}`，返回 `202 { "runNo": "RUN-..." }`；随后用 `GET /api/v1/agent/runs/{runNo}` 与 `GET /api/v1/agent/runs/{runNo}/steps` 查看状态、耗时与节点明细（`it_triage` 的 `input` 需 `title` 与 `description`）。
9. AI 指标：`GET /api/v1/analytics/ai?range=7d`，核对建议数、采纳率、任务成功率、工作流成功率与数据库聚合一致（无数据时计数为 0、比例为 `null`）。

## 已知遗留

- 本机 Docker Hub 不可达，中间件使用本机已有镜像（MySQL 8.0.46 / Redis 7 / RabbitMQ 4.3.5 / Qdrant v1.20.2）；
  默认编排仍锁定 8.4.13 等版本，网络恢复后建议用默认镜像再跑一次 Flyway 与回归。
- 首次 `docker compose build` 需要下载 Maven / PyPI / npm 依赖；Maven Central 在本机实测约 57KB/s，
  不配置 `MAVEN_MIRROR_URL` 时 Java 镜像构建可能需要较长时间。
- Nginx 启动时解析 `backend-java` 地址，后端容器重建换 IP 后需 `docker compose restart frontend`。
- SSE 的客户端断开、上游超时与错误事件顺序有单元测试与容器回归覆盖，但未做网络抖动与长时间压测。
- MCP Server、多 Agent 协作、人工审批节点未实现（按需再引入，不为展示技术名词而引入）。
- 前端无自动化测试（未引入 Vitest / Playwright），验收以 `vue-tsc`、`vite build` 与浏览器实际操作为准。
- 对话触发的 Agent 运行（`bizType=CONVERSATION`）后端不落节点步骤，运行详情显示「暂无节点步骤」；工作流触发的运行正常记录 4 个节点。
- 后端 `UserUpdateRequest` 的空邮箱 / 空部门与 `DepartmentUpdateRequest` 的空负责人会被忽略，前端无法清空这些字段。
- 后端更新用户状态未校验「不能禁用自己 / 最后一名管理员」，前端仅拦截了禁用自己。
- AI 消息不持久化 `degraded` 标记，刷新页面后降级提示会丢失；降级回答的 `model_name` 已标记为 `mock`。
  分布接口 `status` / `type` / `priority` 的 `label` 仍返回枚举原值，由前端字典兜底为中文。
- 死信重放会按原始报文重新投递；若报文本身不可处理会再次进入死信（已覆盖），运维上应先修复根因再重放。
- SLA 扫描、自动确认与自动归档用加速调度验证过逻辑，未按生产默认间隔做长时间等待验证。
- 回归在开发库累积了测试工单、附件与死信记录；演示环境应使用独立数据库并在演示前重置。
- Element Plus 仍为全量引入，首屏包体偏大（构建出现 >500 KB chunk 提示），后续评估按需引入与首屏拆包。
- 移动端仅做响应式适配，未做真机验证。
- 未引入 Spotless / ArchUnit（ADR-0002 P7 选择 Phase 3 视情况再定）。

## 下一步

1. 用默认版本中间件镜像（MySQL 8.4.13 等）重新跑一次全量回归，确认 Flyway 与 SQL 兼容性。
2. 评估 Element Plus 按需引入与首屏拆包；补关键交互的前端自动化测试（Vitest / Playwright）。
3. 在演示环境重置数据后录制完整演示流程（员工提单 → 工程师处理 → AI 辅助 → 分析导出）。
