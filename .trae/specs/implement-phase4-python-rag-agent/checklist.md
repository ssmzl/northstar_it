# Checklist

## Python 基础与知识入库
- [x] `pyproject.toml` 已声明 LangGraph / LangChain / Qdrant / PDF / DOCX 依赖，`.venv` 可安装并通过全部测试
- [x] `GET /health` 保留旧字段并新增 Embedding 与 Qdrant 状态；Qdrant 不可达时返回 `degraded` 且 HTTP 200
- [x] PDF / DOCX / TXT / MD 均可解析；空文本、错误扩展名、超限文件返回可读错误
- [x] 切片大小与重叠符合配置，无空切片，超长段落可切分
- [x] Mock Embedding 维度等于 `EMBEDDING_DIMENSION` 且同一文本结果稳定；`openai_compatible` 失败有明确错误分类
- [x] Qdrant 集合自动创建，payload 含 `documentId/documentTitle/categoryId/version/chunkIndex/enabled`
- [x] 重新索引同一文档会先删除旧版本向量，检索不到重复切片
- [x] 解析失败通过回调写 `FAILED`，依赖故障返回 `50302` 交由 Java 重试

## RAG 检索与模型适配
- [x] `/api/v1/rag/search` 支持 topK、分类过滤、相似度阈值，返回文档标题、切片序号、分数与片段
- [x] 停用文档的切片不出现在检索结果中
- [x] 无命中返回空列表而不是报错；依赖故障返回 `50302`
- [x] 模型输出结构化分诊经 Pydantic 校验，非法输出回退规则并标记降级
- [x] Mock 模式无需 API Key 可完成检索、问答与分诊，响应标注 `modelName=mock`

## LangGraph 与工具
- [x] `it_chat` 图含意图识别、条件分支、检索、回答、汇总节点，正常路径产出引用
- [x] 带工单上下文的请求走工单/工具分支，工具结果进入回答
- [x] 节点异常与整体超时分别被记录，工作流最终状态与 `degraded` 如实反映
- [x] 工具仅包含白名单只读操作，参数经校验，单次最多 3 次调用
- [x] Java 返回 `40302` 时工具返回权限拒绝，回答不泄露工单内容
- [x] 工具超时或 5xx 不导致对话 500，回答仍可降级生成
- [x] `/chat/stream` 事件顺序为 `message* → citation* → done`，异常时先 `error` 后 `done`

## Java 内部 API 与安全
- [x] `/internal/v1/**` 使用独立过滤链，缺少或错误 `X-Internal-Token` 返回 `40101`
- [x] 合法令牌 + `X-Actor-User-Id` 时按该用户重新加载权限与数据范围，越权返回 `40302`，禁用用户返回 `40101`
- [x] 用户简要接口只返回 ID/姓名/部门/角色编码，不含联系方式与密码哈希
- [x] 解析结果回写按版本生效，过期版本被忽略
- [x] Agent 运行回写按 `runNo` 幂等，终态不被重复覆盖

## Java 知识库
- [x] 上传合法文档返回 202、`UPLOADED`，文件落在 `knowledge/{yyyyMM}/` 且文件名为 UUID
- [x] 扩展名、MIME、魔数、大小任一不符均拒绝且不落盘
- [x] 上传事务提交后发布 `knowledge.document.uploaded`，索引消费者调用 Python 并将状态推进到 `PARSED`
- [x] Python 不可用时文档置 `FAILED`，消息进入重试/死信；`PARSING` 超 10 分钟被定时任务置 `FAILED`
- [x] 分类树命中 Redis 缓存，分类变更在事务提交后失效
- [x] 存在子分类或文档的分类不可删除（`42201`）
- [x] 启停同步 Qdrant payload，失败返回 `50302` 且数据库状态不变
- [x] 删除与重新解析按契约发布事件，审计日志有记录
- [x] `/knowledge/search` 超时或 Python 不可用返回 `50302`，不返回空列表伪装成功

## Java AI 会话与建议
- [x] 会话与消息仅本人可访问，越权 `40302`；消息按 `beforeId` 分页
- [x] 同步问答保存 user/assistant 消息，返回引用、`runNo`、`degraded`
- [x] Python 超时返回 `50301`，不写入 assistant 消息
- [x] 同一用户超过 20 次/分钟返回 `42901`
- [x] SSE 推送 `message/citation/done`，异常先 `error` 后 `done`，客户端断开有日志且不崩溃
- [x] `POST /tickets/{id}/ai/analyze` 返回 202 与任务编号，重复触发复用未采纳建议
- [x] `ticket.created` 自动预生成建议，不影响工单创建与通知
- [x] 采纳 `CLASSIFY` 更新优先级与问题分类并写历史；采纳 `DIAGNOSIS` 写内部评论；重复采纳 `42201`
- [x] AI 建议与回复均明确是建议，不存在“已执行”表述

## Java Agent 工作流与统计
- [x] 工作流列表包含 `it_chat`、`it_triage` 且为 `PUBLISHED`
- [x] 触发运行返回 202 与 `runNo`，运行与节点可查询且按 `seq` 升序
- [x] 运行超过超时时间未回调被置 `TIMEOUT`
- [x] 工作流状态非法流转返回 `42201`
- [x] `/analytics/ai` 数值与 `ai_suggestion/ai_task/agent_workflow_run` 聚合一致，无数据返回 0 或 `null`

## 测试、文档与端到端
- [x] `mvn -q test`（backend-java）实际运行通过，新增测试覆盖内部令牌、文件校验、建议采纳、运行回写
- [x] `pytest`（agent-python）实际运行通过，覆盖解析/切片/检索/图分支/降级/超时/工具
- [x] 真实容器环境完成：登录 → 上传样例文档 → `PARSED` → 检索命中 → 问答含引用 → SSE → 工单分析采纳 → Agent 运行 → `/analytics/ai`
- [x] 停止 Python 后上传与问答返回 `50301/50302`，恢复后可重新解析成功
- [x] `README.md`、`docs/api-contracts.md` 第 17 节、`docs/decisions/0004-phase4-python-rag-agent.md` 与实际实现一致
- [x] 仓库中不存在真实 API Key、内部令牌或未脱敏的模型请求日志
