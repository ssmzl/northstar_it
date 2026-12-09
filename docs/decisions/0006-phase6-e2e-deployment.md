# ADR-0006：Phase 6 端到端联调、容器化与异常路径回归

> 状态：已实现并验证
> 日期：2026-12-08
> 关联：`docs/requirements.md`、`docs/architecture.md`、`docs/api-contracts.md`、`docs/decisions/0005-phase5-frontend.md`

## 1. 范围

本阶段把三端从“本机分别启动”推进到 Docker Compose 一键编排，并在真实容器 + 真实模型（`openai_compatible`）
环境下执行端到端与异常路径回归，修掉联调中暴露的缺陷。

- 容器化：新增 `backend-java/Dockerfile`、`agent-python/Dockerfile`、`frontend/Dockerfile` +
  `frontend/nginx.conf` + 三个 `.dockerignore`；`docker-compose.yml` 增加 `backend-java`、`agent-python`、
  `frontend` 三个服务与 `uploads` 命名卷。
- 回归：主链路、鉴权与越权、重复消息幂等、重试与死信、死信重放、模型超时 / 不可用、检索无结果、
  工单附件（含大文件与非法类型）、`analytics:export`、工作台 SLA 口径、前端页面。
- 修复：死信消费无限重投、显式 AI 分析被静默跳过、超大 multipart 返回 50000、降级回答冒用真实模型名、
  Python 单测受本地 `.env` 影响。

不在本阶段：Kubernetes、TLS 终结、外部对象存储、前端自动化测试框架、Element Plus 按需引入。

## 2. 容器化关键决策

| 决策 | 理由 | 代价 |
| --- | --- | --- |
| Java 采用多阶段构建（Maven → JRE Alpine），测试在本地 / CI 单独执行 | 镜像只保留 JRE 与 Jar，产物小且运行环境一致 | 冷构建需要下载 Maven 依赖 |
| Maven 依赖用 BuildKit `--mount=type=cache,target=/root/.m2` | 重复构建不再重复下载，源码改动后构建约 1 分钟 | 需要 BuildKit（Docker Desktop 默认启用） |
| 提供可选 `MAVEN_MIRROR_URL` 构建参数 | 本机实测 Maven Central 约 57KB/s，全量依赖要 1 小时以上；镜像源可降到分钟级 | 多一个构建参数，默认仍走官方仓库 |
| Python 以普通包安装（非 editable） | 镜像自包含，容器内不依赖源码挂载 | 改代码必须重新构建镜像 |
| 前端 Node 构建后由 Nginx 托管，`/api` 反代到 `backend-java:8080` | 避免 CORS 与额外网关；SSE 需要 Nginx 关闭缓冲，已在配置中处理 | Nginx 启动时解析一次后端地址，后端换 IP 需重启 Nginx |
| `client_max_body_size 30m` | 知识文档 20MB、工单附件 10MB，默认 1MB 会让上传在网关层就失败 | 网关层限制了单请求体上限 |
| 容器内地址全部写成服务名，不使用 `.env` 中的 localhost | `.env` 面向本机开发；容器网络里 localhost 指向容器自身 | 端口/地址出现两套来源，需在文档中说明 |
| 附件与知识文档共用 `uploads` 命名卷 | 两者都通过 Java 存储层落盘，共用根目录即可 | 卷内目录结构需靠业务代码区分（`knowledge/` 与 `ticket/`） |
| 应用容器非 root 运行 | 降低容器逃逸与误写风险 | 命名卷首次挂载需保持镜像内目录属主（Docker 会从镜像目录初始化） |
| 健康检查：Java `/api/v1/health`、Python `/health`、前端 `/` | 只暴露轻量存活探针，依赖明细仍由 actuator 提供 | Java 启动需等 Flyway，`start_period` 设为 90s |

## 3. 回归中发现并修复的缺陷

| 缺陷 | 现象 | 根因 | 修复 |
| --- | --- | --- | --- |
| 死信消费无限重投 | `northstar.dead.q` 中消息每 3 秒被重新投递一次，`sys_dead_letter_message` 始终为空，日志只有 `Republishing failed message` | `DeadLetterConsumer` 使用 `@Payload Message`，Spring 在调用方法前就用 Jackson 转换报文；非法 JSON 转换失败 → 重试耗尽 → 重新投递回死信队列，形成死循环。另外 `setTrustedPackages("com.northstar.it")` 不会覆盖子包，带 `__TypeId__` 的报文会被拒绝 | 死信监听改为原生 `SimpleMessageListenerContainer` + `MessageListener`，完全不转换；信任包改为 `com.northstar.it.*`；`MessageRecoverer` 在死信队列自身失败时只记 ERROR 不转发，并补上重试耗尽日志 |
| 显式 AI 分析被静默跳过 | `POST /tickets/{id}/ai/analyze` 返回 202，但 `ai_task` 永久停在 `PENDING`，没有新建议 | `TicketAiConsumer.handleAiRequested` 复用了“1 小时内未采纳建议则跳过”的去重逻辑，而工单创建时的自动预生成刚好先生成了建议，手动请求被丢弃 | 去重只保留给 `ticket.created` 自动预生成；显式请求只要任务可执行就必须执行 |
| 超大附件返回 50000 | 21MB 附件返回 `50000 系统内部错误` | 超过 Spring multipart 上限的异常没有专门处理，落到兜底 `Exception` 分支 | `GlobalExceptionHandler` 增加 `MaxUploadSizeExceededException` → `40001` 并给出可读原因，与 10MB 业务上限的返回保持一致 |
| 降级回答冒用真实模型名 | 模型不可达时回答由模板生成，但响应的 `modelName` 仍是 `deepseek-v4.1-flash-1017`，消息表也这样记录 | 模型名在意图节点一次性写入，降级路径没有覆盖 | 对话模板降级与分诊规则兜底都把 `modelName` 标记为 `mock`；补单测 `requestedEventExecutesEvenWhenSuggestionAlreadyGenerated` 与前端契约文档 |
| Python 单测依赖本地 `.env` | 本地配置真实 Key 后 `test_health` 断言失败 | 测试没有隔离运行环境，`Settings` 会读取仓库根目录 `.env` | 新增 `tests/conftest.py` 强制 `LLM_PROVIDER=mock` / `EMBEDDING_PROVIDER=mock` |

## 4. 验证记录

环境：Docker Desktop，栈内 MySQL 8.0.46 / Redis 7.4.12 / RabbitMQ 4.3.5 / Qdrant v1.20.2；
Java、Python、前端均为本阶段构建的容器镜像；`.env` 使用真实 `openai_compatible`（DashScope 对话 + SiliconFlow BGE-M3 嵌入），
`SCORE_THRESHOLD=0.1`。以下结果均为实际执行，未使用演示数据。

### 4.1 构建与自动化测试

| 项目 | 结果 |
| --- | --- |
| `docker compose up -d` 一键启动 | 6 个容器全部 healthy；`northstar-api` / `northstar-agent` / `northstar-web` 与四个中间件互通 |
| 前端镜像构建 | 容器内 `vue-tsc --noEmit && vite build` 通过 |
| `mvn -o test` | 193 个用例通过，0 失败 |
| `pytest` | 199 个用例通过（mock 模型，不依赖外部网络） |

### 4.2 主链路（18 项）

登录 / 刷新令牌、员工创建工单、`ticket.created` → Python 真实模型分诊、采纳建议写回工单、
知识文档上传 → 真实 Embedding → Qdrant（3 个切片）、检索命中（topScore≈0.75）、
同步问答（3 条引用，8.4s）、SSE 流式（`message` → `done`，无 `error`）、
`it_chat` 工作流运行成功并记录 4 个节点、站内通知、经 Nginx 导出 CSV（BOM + CRLF + 数值与概览一致）。

### 4.3 异常路径（13 项）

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

### 4.4 专项回归（23 项）

- 工单附件：上传 / 下载内容一致；`.exe` 与伪造 PDF 被拒；11MB 超过业务上限返回 `40001`；
  21MB 经 Nginx 超过 multipart 上限返回 `40001`（修复后）；第 6 个附件 `42201`；
  终态工单上传 `403`；非上传人删除 `403`；上传人删除后再次删除 / 下载均 `404`。
- `analytics:export`：CSV 含 UTF-8 BOM、CRLF、`Content-Disposition` 文件名；`工单总数` 与
  `/analytics/overview` 一致；非法区间 `40001`；员工调用 `403`。
- 死信：业务失败消息重试 3 次后落库 `PENDING`；管理端可按 messageId 检索；重放后 `REPLAYED`、
  `replayCount=1`，并真实重新投递（再次失败产生新死信）；重复重放 `422`；忽略后不可重放；
  越权 `403`、不存在 `404`。
- 重复消息：同一 `messageId` 投递两次，`sys_mq_consume_log` 仅 1 条、通知只增加 1 条。
- SLA 口径：管理员卡片 14 / 列表 14，工程师卡片 12 / 列表 12；把一条工单创建时间改为 3 天前并
  置超时后，卡片与列表同时 +1，`BREACHED` 筛选同步增加。

### 4.5 模型异常路径（10 项）

| 场景 | 结果 |
| --- | --- |
| 检索无结果（阈值调至 0.99） | `degraded=true`、引用 0 条；SSE 正常 `done` |
| 模型不可达 / 超时（地址指向黑洞，超时 3s） | 请求仍 `200`，模板降级回答、`degraded=true`、`modelName=mock`；assistant 消息按降级结果落库 |
| 模型不可用时的工单分诊 | 任务 `SUCCESS`，建议 `reason` 以「规则建议」开头，工单主流程不受影响 |
| Agent 容器停止 | `503` + `50301`，不写入 assistant 消息 |
| 恢复配置后 | 问答恢复（3 条引用、`degraded=false`），检索恢复 3 条命中 |

### 4.6 前端（容器 Nginx）

浏览器实际验证：`admin` 登录进入工作台（5 张指标卡、最近工单、全局概览，无错误横幅）；
工单列表 34 条、详情页展示基本信息 / 5 个动作按钮 / 附件区（0 个附件、上传入口、10MB 提示）/ 评论 / 历史；
服务分析页 4 个 ECharts canvas 正常绘制、`导出 CSV` 按钮可见；系统设置页「MQ 死信」标签列出 7 条记录，
含「待处理 / 已重放 / 已忽略」状态与重放、忽略按钮。

## 5. 已知限制

- 中间件镜像使用本机实测版本（MySQL 8.0.46 / Redis 7.4.12 / RabbitMQ 4.3.5 / Qdrant v1.20.2）；
  `docker-compose.yml` 默认值已与之一致（2026-12-09），无需再借助镜像覆盖变量。
- 首次构建 Java 镜像需要下载 Maven 依赖；不配置 `MAVEN_MIRROR_URL` 时耗时取决于网络。
- Nginx 在启动时解析 `backend-java` 地址，后端容器重建换 IP 后需重启 Nginx（`docker compose restart frontend`）。
- 前端仍无自动化测试，浏览器验证为人工 + 浏览器代理执行。
- 回归在开发库累积了测试工单、附件与死信记录；生产/演示环境应使用独立数据库。
- 模型超时场景通过“指向不可达地址 + 3 秒超时”模拟，未做长时间网络抖动与高并发压测。
- 死信重放会重新触发消费，若原始报文本身不可处理会再次进入死信（已有测试覆盖），
  运维上应优先修复根因再重放。
- 降级回答写入 `model_name=mock`，但 `ai_message` 仍未持久化 `degraded` 标记，刷新后前端无法恢复降级提示。
