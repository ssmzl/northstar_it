# Phase 4 Python RAG 与 Agent Spec

## Why

Phase 3 已让 Java 成为可独立运行的业务事实来源，但知识库、AI 助手、Agent 工作流在 API 契约中仍是空实现，Python 服务只有健康检查。Phase 4 需要补齐 Python 解析/切片/向量化/RAG/LangGraph 能力，并在 Java 侧提供知识元数据、AI 会话、Agent 运行与内部回调接口，使 Phase 5 前端可以直接对接真实接口，而不是模拟数据。

## What Changes

### Java（`backend-java`）

- 新增 `knowledge` 模块：分类树（Redis 缓存）、文档上传（扩展名/MIME/魔数/大小校验 + SHA-256）、列表/详情/编辑/启停/删除/重新解析、检索调试代理；上传与删除通过 RabbitMQ 触发 Python 索引，解析结果经内部 API 回写。
- 新增 `ai` 模块：会话与消息、同步问答、SSE 流式问答、单用户 AI 限流、工单 AI 分析（手动 + `ticket.created` 自动预生成）、建议查询与采纳、`ai_task`/`ai_suggestion` 记录。
- 新增 `agent` 模块：工作流列表/详情/创建（内置模板）/更新/发布/停用、触发运行、运行与节点查询；Python 通过内部 API 回写运行结果。
- 新增 `/internal/v1/**` 内部 API 与独立令牌过滤链：工单摘要/历史/评论、用户简要信息、解析结果回写、Agent 运行回写；按 `X-Actor-User-Id` 重新加载权限与数据范围。
- 新增 `GET /api/v1/analytics/ai`：AI 建议数、采纳率、工作流成功率，全部来自真实表聚合。
- 新增 Flyway `V3` 种子：内置工作流 `it_chat` / `it_triage`、知识分类示例。
- `application.yml` / `.env.example` 增加 Python 地址、内部令牌、上传目录、AI 超时与限流配置。

### Python（`agent-python`）

- 引入 `langgraph`、`langchain-core`、`langchain-openai`、`qdrant-client`、`pypdf`、`python-docx`，在 `pyproject.toml` 锁定版本范围。
- 实现文档解析（PDF/DOCX/TXT/MD）、切片、Embedding（mock / openai_compatible）、Qdrant 写入/删除/元数据更新。
- 实现 RAG 检索与来源引用、`/api/v1/rag/search`。
- 用 LangGraph 实现两条工作流：`it_chat`（意图识别 → 条件分支 → 检索 → 工具分析 → 回答 → 汇总）与 `it_triage`（分类 → 检索 → 结构化输出）；含超时、失败降级、节点耗时与 token 记录。
- 实现受控 Function Calling 工具：仅只读，参数 Pydantic 校验，经 Java 内部 API 执行，权限不足返回可解释失败，不中断对话。
- 新增接口：`/api/v1/documents/index`、`/documents/{id}/metadata`、`DELETE /documents/{id}`、`/rag/search`、`/triage`、`/chat`、`/chat/stream`、`/agent/runs`。
- 测试覆盖解析/切片/检索/图路径（正常、分支、无命中、模型异常、超时）/工具校验与拒绝；默认 mock 模型，CI 不需要真实 Key。

### 不在本阶段

- 前端页面（Phase 5）。
- 工单附件上传下载、MCP Server、多 Agent 协作、人工审批节点。
- Docker Compose 中的应用容器编排（Phase 6）。

## Impact

- Affected specs：知识库、AI 会话与流式问答、工单 AI 建议、Agent 工作流、内部服务通信、服务分析。
- Affected code：
  - `backend-java/src/main/java/com/northstar/it/{knowledge,ai,agent,internal}/**`
  - `backend-java/src/main/java/com/northstar/it/notification/mq/RabbitMqConfig.java`（新增 AI 队列与绑定）
  - `backend-java/src/main/java/com/northstar/it/common/security/SecurityConfig.java`（内部链）
  - `backend-java/src/main/resources/application.yml`、`backend-java/src/main/resources/db/migration/V3__seed_ai.sql`
  - `backend-java/src/test/java/com/northstar/it/**`（新增单元测试）
  - `agent-python/pyproject.toml`、`agent-python/app/**`、`agent-python/tests/**`
  - `.env.example`、`README.md`、`docs/api-contracts.md`、`docs/decisions/0004-phase4-python-rag-agent.md`

## ADDED Requirements

### Requirement: 知识文档上传与索引

系统 SHALL 仅接受 PDF/DOCX/TXT/MD 文档，保存业务元数据到 MySQL，并通过 RabbitMQ + Python 完成解析、切片与向量入库；文件内容不得由用户输入决定存储路径。

#### Scenario: 上传成功
- **WHEN** 具备 `knowledge:document:manage` 的用户上传 ≤20MB 的合法文档
- **THEN** 服务端校验扩展名、MIME、文件头魔数与大小，使用 UUID 文件名落盘到 `{UPLOAD_ROOT}/knowledge/{yyyyMM}/`，写入 `kb_document`（`parse_status=UPLOADED`、`version=0`）并返回 `202 {id, parseStatus}`；事务提交后发布 `knowledge.document.uploaded`

#### Scenario: 非法文件被拒绝
- **WHEN** 上传 `.exe`、伪造扩展名、MIME 不符、空文件或超过 20MB
- **THEN** 返回 `40001`，不落盘、不创建文档记录，错误信息不回显服务器路径

#### Scenario: 解析回写
- **WHEN** Python 完成解析并调用 `POST /internal/v1/knowledge/documents/{id}/parse-result`
- **THEN** 版本一致时更新 `parse_status/chunk_count/parsed_at/parse_error`；版本过期时忽略并返回成功，不覆盖新版本状态

#### Scenario: 索引失败可恢复
- **WHEN** Python 不可达或向量写入失败
- **THEN** 文档置 `FAILED` 并记录错误摘要，消息按 1s/2s/4s 重试 3 次后进入死信；`parse_status=PARSING` 超过 10 分钟的文档由定时任务置为 `FAILED`，管理员可重新解析

#### Scenario: 重新解析与删除
- **WHEN** 管理员重新解析文档
- **THEN** `version + 1`、状态回到 `UPLOADED` 并重新发布上传事件；Python 先删除该文档全部旧版本向量再写入新版本
- **WHEN** 删除文档
- **THEN** 逻辑删除并发布 `knowledge.document.deleted`，消费者调用 Python 删除向量；操作写审计日志

### Requirement: 知识分类与检索

系统 SHALL 提供分类树与检索调试接口，检索结果必须带文档标题与相似度，且不返回切片正文以外的敏感字段。

#### Scenario: 分类树缓存
- **WHEN** 查询 `GET /api/v1/knowledge/categories/tree`
- **THEN** 命中 Redis `northstar:kb:category:tree`（TTL 10 分钟，空结果占位 60 秒），分类增删改在事务提交后删除缓存

#### Scenario: 分类删除约束
- **WHEN** 删除存在子分类或关联文档的分类
- **THEN** 返回 `42201`，不产生孤儿数据

#### Scenario: 检索调试
- **WHEN** 具备 `knowledge:search` 的用户请求 `POST /api/v1/knowledge/search`
- **THEN** Java 以 5 秒超时调用 Python `/api/v1/rag/search`，返回 `list[{documentId, documentTitle, chunkIndex, score, snippet}]`；Python 不可用返回 `50302`，不返回空列表伪装成功

#### Scenario: 仅检索启用的文档
- **WHEN** 文档被停用或逻辑删除
- **THEN** 该文档的切片不出现在检索结果中；停用操作同步更新 Qdrant payload，失败返回 `50302` 且不改数据库

### Requirement: AI 会话与问答

系统 SHALL 保存用户与助手消息，回答必须带引用来源，并明确区分“建议”与“已执行操作”；AI 不可用时返回错误，不伪造回答。

#### Scenario: 同步问答
- **WHEN** 用户发送 1–2000 字消息
- **THEN** 保存 user 消息，调用 Python `/api/v1/chat`（读取超时 30 秒），保存 assistant 消息（含 `citations`、`modelName`、token 用量、耗时）并记录一条 `it_chat` 工作流运行与节点；响应包含 `runNo` 与 `degraded`

#### Scenario: 会话归属
- **WHEN** 用户 A 访问、发送或删除用户 B 的会话
- **THEN** 返回 `40302`

#### Scenario: AI 服务不可用
- **WHEN** Python 超时或返回错误
- **THEN** 返回 `50301`，仅保留 user 消息，不写入 assistant 消息，不返回编造的答案

#### Scenario: 限流
- **WHEN** 同一用户 1 分钟内 AI 请求超过 20 次
- **THEN** 返回 `42901`，不调用 Python

#### Scenario: SSE 流式问答
- **WHEN** 客户端请求 `/ai/conversations/{id}/messages/stream` 且 `Accept: text/event-stream`
- **THEN** 依次推送 `message`（delta）、`citation`、`done`；异常时**先**推送 `error` 再推送 `done` 并关闭连接；客户端断开时中断上游调用并记录日志，不得只断开而不发事件

#### Scenario: 无知识命中
- **WHEN** 检索无结果或模型返回失败
- **THEN** Python 返回可读的降级回复并置 `degraded=true`，Java 原样保存与返回，前端可提示“未命中知识库”

### Requirement: 工单 AI 分析与建议

系统 SHALL 通过 Python 生成工单类型、优先级、问题分类建议，建议必须标注为建议且采纳前不得修改工单。

#### Scenario: 创建工单自动预生成
- **WHEN** `ticket.created` 事件被 AI 队列消费
- **THEN** 创建 `ai_task`（`TICKET_TRIAGE`）并调用 Python `/api/v1/triage`，写入一条 `CLASSIFY` 类型 `ai_suggestion`；建议不使用演示数据，失败时任务置 `FAILED` 并记录错误摘要

#### Scenario: 手动触发分析
- **WHEN** 具备 `ticket:ai:analyze` 的用户请求 `POST /api/v1/tickets/{id}/ai/analyze`
- **THEN** 返回 `202 {taskId, taskNo}`，任务异步执行；重复触发不产生重复建议（同一工单同类型 1 小时内复用未采纳建议）

#### Scenario: 采纳建议
- **WHEN** 具备 `ticket:ai:adopt` 的用户采纳 `CLASSIFY` 建议
- **THEN** 更新工单 `priority` 与 `issue_category`，写 `EDIT` 历史（备注注明采纳 AI 建议），标记 `adopted/adopted_by/adopted_at`；状态字段不变

#### Scenario: 采纳诊断建议
- **WHEN** 采纳 `DIAGNOSIS` 建议
- **THEN** 写入一条内部评论，不修改工单描述与状态

#### Scenario: 越权分析
- **WHEN** 用户对不可见工单触发分析或采纳建议
- **THEN** 返回 `40302`

### Requirement: Agent 工作流与运行追踪

系统 SHALL 用 LangGraph 执行工作流，记录运行与节点明细，运行失败或超时不得影响主业务。

#### Scenario: 内置工作流
- **WHEN** 查询工作流列表
- **THEN** 至少存在 `it_chat`（对话）与 `it_triage`（工单分诊）两条 `PUBLISHED` 工作流，含 `graph_spec` 与超时/重试配置

#### Scenario: 触发运行
- **WHEN** 具备 `agent:run:execute` 的用户触发工作流
- **THEN** 创建 `agent_workflow_run`（`PENDING`，`RUN-yyyyMMdd-xxxx`）并异步提交 Python，立即返回 `202 {runNo}`

#### Scenario: 运行回写
- **WHEN** Python 完成运行并调用 `POST /internal/v1/agent/runs`
- **THEN** 更新状态、输出摘要、耗时、错误摘要，并按 `seq` 写入节点记录（节点类型、耗时、token 用量）；不保存完整提示词与密钥

#### Scenario: 运行超时
- **WHEN** `RUNNING` 运行超过工作流超时时间 60 秒仍无回调
- **THEN** 定时任务置为 `TIMEOUT`，记录错误摘要

#### Scenario: 图条件分支
- **WHEN** 用户问题包含工单上下文或意图为故障排查
- **THEN** 图走“工单上下文/工具”分支，否则走“知识问答”分支；无命中时进入降级回答节点
- **WHEN** 单个节点抛错
- **THEN** 节点标记 `FAILED`，工作流按降级路径继续，最终状态为 `SUCCESS` 且 `degraded=true`；整体超时或不可恢复错误才置 `FAILED/TIMEOUT`

### Requirement: 受控工具调用

系统 SHALL 仅允许白名单只读工具，工具参数必须校验，工具失败不得中断对话。

#### Scenario: 工具白名单
- **WHEN** 模型请求 `get_ticket_context`、`get_ticket_history`、`get_ticket_comments`、`get_user_brief`、`search_knowledge`
- **THEN** 参数经 Pydantic 校验后经内部 API 执行；单次对话最多 3 次工具调用；未在白名单的调用被拒绝并记录，不执行

#### Scenario: 工具权限不足
- **WHEN** Java 内部 API 返回 `40302`
- **THEN** 工具返回 `permission_denied` 结构化结果，回答中说明无权限查看，不泄露工单内容

#### Scenario: 工具超时或异常
- **WHEN** 内部 API 超时（3 秒）或返回 5xx
- **THEN** 工具返回错误摘要，图继续生成基于知识的回答，不抛出 500

### Requirement: 内部 API 与信任边界

系统 SHALL 以 `/internal/v1` 提供最小字段集的内部接口，使用独立令牌，不依赖 JWT，不信任调用方传入的角色。

#### Scenario: 令牌校验
- **WHEN** 请求缺少或携带错误 `X-Internal-Token`
- **THEN** 返回 `40101`，不执行业务查询

#### Scenario: 操作人权限重载
- **WHEN** 携带合法令牌与 `X-Actor-User-Id` 请求工单摘要
- **THEN** Java 重新加载该用户权限与数据范围；不可见返回 `40302`；用户被禁用返回 `40101`

#### Scenario: 字段最小化
- **WHEN** 返回用户简要信息
- **THEN** 只含 `userId/name/departmentId/departmentName/roleCodes`，不含密码哈希、手机号、邮箱

#### Scenario: 外部不可达
- **WHEN** 从非本地网络直接访问 `/internal/v1/**`
- **THEN** 由于未配置内部令牌而返回 `40101`；README 说明生产必须通过内网/网关限制

### Requirement: Python 服务契约与降级

系统 SHALL 提供统一的 Python 响应结构与健康状态，模型或向量库异常时降级而不是返回 500。

#### Scenario: 统一响应
- **WHEN** 调用任一 Python 业务接口
- **THEN** 返回 `{code, message, data, traceId}`，`code=0` 表示成功；参数错误返回 `40001`，内部错误返回 `50000` 且不泄堆栈

#### Scenario: 健康检查
- **WHEN** 调用 `GET /health`
- **THEN** 返回服务版本、LLM 配置状态、Embedding 配置状态与 Qdrant 可达性；Qdrant 不可达或模型 Key 缺失时 `status=degraded`，仍返回 200

#### Scenario: Mock 模式可离线运行
- **WHEN** `LLM_PROVIDER=mock`、`EMBEDDING_PROVIDER=mock`
- **THEN** 无需任何 API Key 即可完成索引、检索、问答、分诊与工作流运行；回答标注 `modelName=mock`，README 明确说明 Mock 是本地占位实现

## MODIFIED Requirements

### Requirement: RabbitMQ 拓扑

在既有交换机/队列基础上新增 `northstar.ticket.ai.q`（绑定 `ticket.created`、`ticket.ai.requested`），消费者组分别为 `northstar-ai-triage`、`northstar-knowledge-index`；新增队列沿用统一死信交换机、重试与幂等规则。

### Requirement: 健康检查与文档状态

Java `/api/v1/health` 保持可用；Python `/health` 在既有字段上增加 `embeddingProvider`、`embeddingModelConfigured`、`qdrantReachable`，旧字段不删除。`docs/api-contracts.md` 第 17 节补充 Phase 4 实现状态。

## REMOVED Requirements

无。
