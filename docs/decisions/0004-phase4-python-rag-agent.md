# ADR-0004：Phase 4 Python RAG 与 Agent 实现

> 状态：Accepted
> 日期：2026-12-07
> 关联：`docs/requirements.md`、`docs/architecture.md`、`docs/api-contracts.md`、`.trae/specs/implement-phase4-python-rag-agent/`

## 1. 范围

本阶段让知识库、AI 助手、工单 AI 建议与 Agent 工作流从契约变为可运行实现，同时保持 Java 为业务事实来源。

Java（`backend-java`）：

- `knowledge` 模块：分类树（Redis 缓存）、文档上传（扩展名 / MIME / 魔数 / 大小校验 + SHA-256）、列表 / 详情 / 编辑 / 启停 / 删除 / 重新解析、检索代理。
- 索引链路：`KnowledgeIndexConsumer` 消费上传 / 删除事件，调用 Python 索引或删除向量；解析结果经内部 API 回写；`PARSING` 超时巡检。
- `ai` 模块：会话与消息、同步问答、SSE 流式问答、单用户限流、工单 AI 分析任务（手动 + `ticket.created` 自动预生成）、建议查询与采纳。
- `agent` 模块：工作流列表 / 详情 / 创建（内置模板）/ 更新 / 发布停用、触发运行、运行与节点查询、运行超时巡检。
- `internal` 模块：`/internal/v1/**` 独立令牌过滤链与只读接口、解析与运行回写接口。
- `GET /api/v1/analytics/ai`：建议数、采纳率、任务成功率、工作流成功率。
- Flyway `V3__seed_ai.sql`：内置工作流 `it_chat` / `it_triage` 与知识分类。

Python（`agent-python`）：

- 文档解析（PDF / DOCX / TXT / MD）、按段落聚合切片、Embedding（mock / openai_compatible）、Qdrant 写入 / 删除 / payload 更新。
- RAG 检索与引用来源、`POST /api/v1/rag/search`。
- LangGraph 两条工作流：`it_chat`（意图 → 条件分支 → 工单工具 / 检索 → 回答 → 汇总）、`it_triage`（分诊 → 检索 → 分类 → 汇总）。
- 受控只读工具（白名单 + 参数校验 + 预算），经 Java 内部 API 执行。
- 接口：`/documents/index`、`/documents/{id}/metadata`、`DELETE /documents/{id}`、`/rag/search`、`/triage`、`/chat`、`/chat/stream`、`/agent/runs`，以及扩展后的 `/health`。
- mock 模型与 mock embedding 使本地与 CI 无需任何模型 Key。

不在本阶段：前端页面、工单附件上传下载、MCP Server、多 Agent 协作、人工审批节点、Docker Compose 应用容器编排。

## 2. 关键决策

| 决策 | 理由 | 代价 |
| --- | --- | --- |
| Java 仍是唯一业务事实来源，Python 只经内部 API 读写 | 权限、数据范围、审计、状态流转集中在 Java，Python 无法绕过授权改业务库 | 每次工具调用与回写都要一次内部 HTTP 往返 |
| 内部 API 用固定令牌 + `X-Actor-User-Id` 重新加载权限 | 不信任调用方传入的角色；令牌泄漏的影响面小于放开 JWT | 内部令牌必须两边一致配置，且生产需内网/网关限制来源 |
| 由 Java 消费者主动调用 Python 索引，Python 不消费 MQ | Python 不接 RabbitMQ，避免双端消息 schema 与幂等逻辑重复；失败重试、死信、版本校验都留在 Java | Java 同步等待索引（120s 超时），大文件会长时间占用消费者线程 |
| 索引按 `documentId + version` 版本化，先删旧版本再写新版本 | 重新解析不会残留旧切片，避免同一文档出现两代内容 | 写入过程中短暂存在“无向量”窗口 |
| Qdrant payload 承载 `enabled` / `categoryId` 过滤 | 停用与分类过滤在检索侧完成，不必回查 MySQL 过滤 | 启停需要同步 payload，同步失败时返回 `50302` 且不改数据库 |
| Embedding 默认 mock（字符 bigram 特征哈希 + L2 归一化） | 本地与 CI 无需 Key，向量维度固定、结果确定、可断言 | 语义质量与真实模型差距大，只用于验证链路而非效果 |
| Mock 对话模型返回确定性回答，并支持 `bind_tools` 产生受控 `tool_calls` | 图路径（含工具分支）可在无 Key 环境测试 | 回答内容固定，不能代表真实模型表现 |
| 工具白名单 + 预算（仅只读 5 个、单次对话最多 3 次、单次 3 秒超时） | 把 Agent 的可执行面压到最小；工具失败只降级不中断对话 | 复杂排查场景需要多轮对话而不是一次调用完成 |
| 节点级降级 + 整体超时分离 | 单节点异常时仍能基于知识给出回答（`SUCCESS` + `degraded=true`），只有不可恢复或整体超时才 `FAILED` / `TIMEOUT` | 降级原因需在运行记录与回答中明确标注 |
| SSE 固定 `message`* → `citation`* → `done`，异常先 `error` 再 `done` | 前端只需一套收尾逻辑；避免“静默连接关闭导致前端无响应” | 失败时仍会写一条带 `assistantMessageId=null` 的 `done` |
| 运行记录落 Java（`RUN-yyyyMMdd-xxxx`），回写按 `runNo` 幂等，终态不覆盖 | 运行与节点可查询、可审计；重复回调不会污染终态 | 需要额外的回写接口与状态机校验 |
| 运行超时巡检同时覆盖 `PENDING` 与 `RUNNING` | 覆盖“Python 未接受请求”的滞留场景，避免运行永久挂起 | 超时判定为工作流超时 + 60 秒宽限，恢复较慢 |
| 对话问答也记录一条 `it_chat` 运行与节点 | 对话与工作流共用一套可观测记录，便于排查慢请求 | 表数据量随对话增长更快 |
| 分类树缓存 10 分钟、空结果占位 60 秒、增删改事务提交后删缓存 | 分类是低频读、高频用的数据；空值短 TTL 防穿透；提交后删除避免读到旧数据 | 缓存异常时需要回源，删除路径必须调用失效方法 |
| 工单 AI 采纳是唯一写回路径，采纳前不改工单 | 满足“AI 只给建议、不自动执行”的边界，采纳动作可审计 | 需要人工点击，指标口径以“采纳”为准 |
| Java → Python 的 HTTP 客户端固定 HTTP/1.1 | uvicorn 不支持 h2c 升级，JDK HttpClient 默认 HTTP/2 会先发升级请求，导致 multipart 请求体被丢弃（实测 Python 收到空表单） | 放弃 HTTP/2 多路复用；内部调用为低频短请求，影响可接受 |
| Mock Embedding 的默认检索阈值设为 0.1 | mock 使用词法特征哈希，相似度整体偏低（实测相关切片 0.12–0.17），0.3 会全部过滤导致问答无引用 | 真实嵌入模型应通过 `SCORE_THRESHOLD` 调回 0.3 左右，不能沿用 mock 阈值 |

## 3. 与 API 契约的差异

- `GET /ai/conversations/{id}/messages` 返回 `{list, hasMore}`，不是统一分页结构；参数为 `beforeId` + `pageSize`（无 `pageNum`）。
- 工单 AI 建议的 `content` 为结构化 JSON 对象；建议 VO 不含 `adoptedBy` / `adoptedAt`。
- `GET /analytics/ai` 字段以 `AiMetricsVO` 为准（`suggestionCount / adoptedCount / adoptionRate / taskCount / taskSuccessRate / runCount / runSuccessRate`），比例无分母时为 `null`。
- Python `/documents/index` 为同步接口，成功返回 **HTTP 200**（契约原写 202），解析失败用 `status=FAILED` 表达；`/agent/runs` 仍返回 202。
- `/chat/stream` 的 `done` 事件中 Python 侧 `assistantMessageId` 恒为 `null`，由 Java 落库后替换为真实消息 ID；Java 失败路径的 `done` 保留 `null`。
- 种子 `graph_spec` 的节点类型按 Python 节点常量书写（`RULE` / `RETRIEVAL` / `TOOL` / `LLM` / `SUMMARY`）；Java `WorkflowTemplate` 常量中的描述（`LLM` / `END`）仅用于“创建默认图描述”，不参与执行，实际执行以 Python 图代码为准。
- `/internal/v1/health` 同样要求 `X-Internal-Token` 与 `X-Actor-User-Id`，未配置内部令牌时返回 `40101`。
- 工单附件与 `allowedActions` 中的 `UPLOAD_ATTACHMENT` / `AI_ANALYZE` / `AI_ADOPT` 仍未实现。

逐项路径清单见 `docs/api-contracts.md` 第 17 节。

## 4. 验证记录

自动化测试与真实容器端到端验证均已执行（2026-12-07，本机 Docker：MySQL 8.0 / Redis 7.4.12 / RabbitMQ / Qdrant v1.20.3，Java 与 Python 以本地进程启动）。

| 项目 | 结果 |
| --- | --- |
| `pytest`（`agent-python`） | 199 项通过：解析 / 切片 / mock embedding 维度与确定性 / Fake Qdrant / 检索排序与阈值 / 图正常路径、条件分支、无命中、模型异常、整体超时 / 工具参数校验与拒绝 / SSE 事件顺序 / 回调重试 |
| `mvn test`（`backend-java`） | 170 项通过：内部令牌过滤（缺失 / 错误 / 合法 / 禁用用户）、文档文件校验、分类缓存与删除约束、索引消费者版本跳过、AI 会话归属与限流、SSE 错误事件顺序、建议采纳与重复触发、工作流状态流转、运行编号并发、回写幂等、超时巡检、AI 统计空数据口径 |
| Mock 模式 | 默认配置（`LLM_PROVIDER=mock`、`EMBEDDING_PROVIDER=mock`）下索引、检索、问答、分诊与工作流均可运行，不需要任何模型 Key |
| Flyway V3 | 启动日志 `Migrating schema northstar_it to version "3 - seed ai"`、`Successfully applied 1 migration`；分类树返回 4 个根分类与 2 个子分类；工作流列表返回 `it_chat`、`it_triage`（PUBLISHED） |
| 文档入库 | 上传样例 Markdown 返回 202 / `UPLOADED`；索引消费者经 Python 解析切片 3 段并回调 `PARSED`；Qdrant `points_count=3`；重新解析 `version=2` 后仍为 3 段（旧版本向量已清理） |
| 检索与引用 | `POST /knowledge/search` 返回 3 条命中；`POST /ai/conversations/{id}/messages` 返回 `citations=3`、`degraded=false`、`runNo=RUN-20261207-0003`，回答包含《企业 VPN 连接与故障排查》并声明“未执行任何操作” |
| SSE | `message` 事件连续输出后在末尾收到 `done`（`assistantMessageId=8`、`runNo=RUN-20261207-0004`、`degraded=false`）；客户端 `curl` 在完成后连接关闭 |
| 工单 AI 建议 | 创建工单后自动生成 1 条 `CLASSIFY` 建议（`INCIDENT` / `MEDIUM` / 网络与 VPN / confidence 0.6）；采纳返回成功，工单 `issueCategory` 更新并写 `EDIT` 历史；`/analytics/ai` 显示 `suggestionCount=1`、`adoptionRate=1.0` |
| Agent 工作流 | 触发 `it_chat` 返回 202 与 `RUN-20261207-0005`；2 秒内回写 `SUCCESS`，节点 `intent(RULE) → retrieve(RETRIEVE) → answer(TEMPLATE) → finalize(SUMMARY)` 共 4 条，耗时有记录 |
| AI 统计 | `/analytics/ai?range=7d` 返回 `taskCount=1`、`taskSuccessRate=1.0`、`runCount=5`、`runSuccessRate=1.0`，与运行列表 5 条 SUCCESS 一致 |
| 内部 API 安全 | 无令牌 / 无操作人头均返回 HTTP 401 + `40101`；合法令牌与操作人返回 `brief`（仅 userId / name / departmentId / departmentName / roleCodes） |
| Python 停机降级 | 停止 Python 后：问答返回 HTTP 503 + `50301`，仅保留 user 消息不写 assistant；上传仍返回 202 但索引重试后置 `FAILED`（“依赖服务不可用”）；重启 Python 后重新解析成功 `PARSED`，Qdrant 点数恢复 |
| 向量一致性 | 删除测试文档后 Qdrant 由 6 点降为 3 点；停用文档后检索命中 0 条，重新启用后恢复 3 条，证明 payload 过滤与同步生效 |

## 5. 已知限制

- `openai_compatible` 模型与 Embedding 未使用真实 Key 做端到端验证，目前所有结论仅代表 mock 路径。
- SSE 的客户端断开、上游超时与错误事件顺序只有单元测试覆盖，未做网络抖动与长时间压测。
- mock embedding 只保证链路确定性，检索相关性不代表真实模型效果；生产接入真实模型后需要重新评估切片大小、`topK` 与阈值。
- Qdrant 使用单集合、默认分片配置，未做副本、容量与重建策略验证。
- MCP Server、多 Agent 协作、人工审批节点、工具写操作未实现。
- 工单附件、死信消息管理端重放、Outbox（沿用 ADR-0003 的取舍）未实现。
- 前端仍为原型页面，Phase 5 才接入真实接口；Docker Compose 应用容器与一键启动在 Phase 6 补齐。

## 6. 后续演进

1. Phase 5：前端接入知识库、AI 助手（含 SSE）、Agent 运行记录与服务分析页面。
2. Phase 6：端到端联调、异常与恢复验证、Compose 一键启动、死信重放与 Outbox 评估。
3. 视需要接入真实模型并补充效果评估，再考虑 MCP 与多 Agent。
