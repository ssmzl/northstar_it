# Northstar IT｜企业 IT 智能服务台

面向单一企业内部员工的 IT 服务管理系统：员工提交故障、权限申请与服务请求，IT 工程师受理、分派、处理与关闭，管理员维护组织权限、知识库与服务策略。AI 用于辅助分类、知识检索与故障诊断，但不绕过权限、不自动执行高风险操作。

## 当前状态

**Phase 0（仓库勘察）、Phase 1（需求 / 架构 / 数据库 / API 设计）、Phase 2（基础设施与三端工程骨架）、Phase 3（Java 核心业务）、Phase 4（Python RAG 与 Agent）已完成，下一步进入 Phase 5 前端业务页面。**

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

## 技术栈（已锁定版本）

| 层 | 技术 |
| --- | --- |
| 前端 | Vue 3.5、TypeScript 5.9、Vite 7.3、Vue Router 4.6、Pinia 3.0、Axios 1.x、Element Plus 2.14（ECharts 在 Phase 5 引入） |
| Java 后端 | JDK 17、Spring Boot 3.5.16、Spring Security、JJWT 0.12、MyBatis-Plus 3.5.19、MySQL 8.4、Redis 7.4、RabbitMQ 4.3、Flyway |
| Python Agent | Python 3.12、FastAPI、pydantic-settings、LangGraph、langchain-core、langchain-openai、qdrant-client、pypdf、python-docx |
| 部署 | Docker Compose（Phase 2 编排 MySQL、Redis、RabbitMQ、Qdrant；应用容器在 Phase 6 补齐） |

## 目录结构

```text
Northstar/
├── docker-compose.yml   # 本地中间件编排
├── .env.example         # 环境变量模板，复制为 .env 使用
├── docs/                # 需求、架构、数据库、API 契约与 ADR
├── backend-java/        # Spring Boot 服务（含 Flyway 迁移脚本）
├── agent-python/        # FastAPI 服务
├── frontend/            # Vue 3 前端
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

```powershell
# 0. 准备配置
Copy-Item .env.example .env
# 若 Docker Hub 不可达，可在 .env 中通过 MYSQL_IMAGE / REDIS_IMAGE /
# RABBITMQ_IMAGE / QDRANT_IMAGE 指向本机已有镜像（本次验证使用 mysql:8.0 等本地镜像）

# 1. 基础设施（MySQL / Redis / RabbitMQ / Qdrant）
docker compose up -d
docker compose ps

# 2. 把 .env 导入当前会话（Java 只读环境变量，不会自动读取 .env 文件）
Get-Content .env | Where-Object { $_ -match '^\s*[^#\s].*=' } | ForEach-Object {
    $key, $value = $_ -split '=', 2
    Set-Item -Path "Env:$($key.Trim())" -Value $value.Trim()
}
# 关键变量：JWT_SECRET、INTERNAL_TOKEN（Java 与 Python 必须一致）、INTERNAL_BASE_URL、
# SPRING_DATASOURCE_*、SPRING_REDIS_*、SPRING_RABBITMQ_*、PYTHON_BASE_URL、UPLOAD_ROOT

# 3. Java（PowerShell 示例，JAVA_HOME 指向 JDK 17）
$env:JAVA_HOME = "C:\Users\lc\.jdks\ms-17.0.16"
cd backend-java
mvn spring-boot:run
# 应用健康：http://localhost:8080/api/v1/health
# 依赖健康：http://localhost:8080/actuator/health（local profile 显示 MySQL/Redis/RabbitMQ 明细）

# 4. Python：首次安装依赖，之后只需启动
cd agent-python
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -e ".[dev]"
cd ..
# 回到仓库根目录启动，pydantic-settings 才会读到根目录的 .env（内部令牌与 Java 保持一致）
agent-python\.venv\Scripts\python.exe -m uvicorn app.main:app --app-dir agent-python --host 127.0.0.1 --port 8000
# 健康：http://127.0.0.1:8000/health（status=degraded 表示 Qdrant 不可达或模型 Key 缺失，服务仍可用）

# 5. 前端
cd frontend
npm install
npm run dev
# http://localhost:5173 ，/api 由 Vite 代理到 http://localhost:8080
```

注意：本机 3306 已被本地 MySQL 9.5 占用，因此 Compose 的 MySQL 宿主端口默认映射为 **3307**（容器内仍是 3306）。`SPRING_DATASOURCE_URL` 默认也指向 `localhost:3307`，无需额外修改。

Mock 模式：`.env` 保持 `LLM_PROVIDER=mock`、`EMBEDDING_PROVIDER=mock` 时，索引、检索、问答、分诊与工作流全部可离线运行，**不需要任何模型 API Key**；回答中的 `modelName` 为 `mock`，属于本地占位实现，不代表真实模型效果。切换为 `openai_compatible` 需自行配置 `LLM_BASE_URL` / `LLM_API_KEY` / `EMBEDDING_BASE_URL` / `EMBEDDING_API_KEY` 后重启两个服务。Mock Embedding 的相似度整体偏低，`SCORE_THRESHOLD` 默认 0.1；接入真实嵌入模型后建议调回 0.3 左右并重新评估切片与 `topK`。

同一台机器同时启动 Java 与 Python 时，务必保证两边的内部令牌一致：Java 读 `INTERNAL_TOKEN`，Python 读同一键（根目录 `.env`），否则 `/internal/v1/**` 一律返回 `40101`。

## 演示账号

仅用于本地开发与演示，密码统一为 `Northstar@2026`；生产环境必须修改或删除这些账号。

| 账号 | 角色 | 部门 | 说明 |
| --- | --- | --- | --- |
| `admin` | 系统管理员 | 信息技术部 | 全部权限、`ALL` 数据范围 |
| `zhouqm` | IT 服务工程师 | 信息技术部 | 查看待分派池、受理与解决工单 |
| `wangln` | IT 服务工程师 | 信息技术部 | 第二个可分配工程师 |
| `chensy` | 普通员工 | 研发中心 | 提交、确认、重开本人工单 |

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

- 真实模型（`LLM_PROVIDER` / `EMBEDDING_PROVIDER = openai_compatible`）未使用真实 Key 做端到端验证，当前验证与测试均基于 Mock 模型与 Mock Embedding。
- SSE 的客户端断开、上游超时与错误事件顺序只有单元测试覆盖，未做网络抖动与长时间压测。
- MCP Server、多 Agent 协作、人工审批节点未实现（按需再引入，不为展示技术名词而引入）。
- 前端仍是原型页面，知识库 / AI 助手 / Agent 运行记录 / 服务分析页面在 Phase 5 接入真实接口。
- 工单附件上传下载未实现。
- 死信消息目前由消费者记录日志，管理端查看与重放入口未实现。
- SLA 扫描、自动确认与自动归档用加速调度验证过逻辑，未按生产默认间隔做长时间等待验证。
- MySQL 8.4.13 尚未真机验证（Docker Hub 不可达），当前 DDL 已在 MySQL 8.0.46 执行通过；网络恢复后建议用默认镜像再跑一次 Flyway。
- Element Plus 当前为全量引入，首屏 JS 约 1.0 MB，Phase 5 改为按需引入。
- 未引入 Spotless / ArchUnit（ADR-0002 P7 选择 Phase 3 视情况再定）。
- Java / Python / 前端容器编排与环境变量文件注入在 Phase 6 补充。

## 下一步

1. Phase 5：前端业务页面接入真实接口（工单、知识库、AI 助手与 SSE、Agent 运行记录、服务分析）。
2. Phase 6：端到端联调、测试、Docker Compose 一键启动与部署。
