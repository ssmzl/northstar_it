# ADR-0001：架构基线与关键技术决策

- 状态：Accepted（已确认，2026-12-05）
- 日期：2026-12-05
- 阶段：Phase 0 / Phase 1
- 相关：`AGENTS.md`、`docs/requirements.md`、`docs/architecture.md`、`docs/database-er.md`、`docs/api-contracts.md`

## 1. 背景

仓库当前只有 `AGENTS.md` 与一份静态 HTML 交互原型，没有可复用代码、构建配置或数据库脚本。项目目标是可运行、可演示、可讲解的企业 IT 服务台，重点体现 Java 后端工程能力，同时展示 Python Agent 与 Vue 前端集成。

本 ADR 记录 Phase 0 勘察结论与 Phase 1 的基线决策，避免后续实现中反复摇摆。

## 2. 仓库与运行环境勘察

| 项目 | 结论 |
| --- | --- |
| 目录内容 | `AGENTS.md`、`页面原型/northstar_it_prototype.html` |
| Git | 尚未初始化（`git status` 返回 not a repository） |
| 原型 | 单文件 HTML，含 8 个页面与演示数据，无构建流程；AI 回复为模拟 |
| Java | PATH 上 `java` 为 1.8；已安装 JDK 17（`~/.jdks/ms-17.0.16`）、24、25；**无 JDK 21** |
| Maven | 3.9.11，当前使用 JDK 25 运行 |
| Node / npm | 24.15.0 / 11.12.1 |
| Python | 3.12.6，pip 26.1.2 |
| Docker | CLI 29.9.3 已安装，守护进程未启动，DDL 尚未在真实 MySQL 执行 |
| 可复用内容 | 原型的页面结构、字段命名、墨绿配色与交互流程；原型数据不可复用为真实数据 |

## 3. 决策

### D1. Java 版本使用 17

- **决策**：`maven.compiler.release = 17`，Spring Boot 3.5.x。
- **理由**：本机已有 JDK 17 LTS，无 JDK 21；AGENTS.md 允许“已固定 Java 17 则保持 17”。Spring Boot 3.x 最低要求 17。
- **代价**：不能使用 21 的虚拟线程等特性；面试讲解时需说明版本选择依据。
- **备选**：安装 JDK 21。收益是更贴合 AGENTS 默认建议，成本是本机环境改动与额外验证。

### D2. 单仓库（Monorepo）

- **决策**：`backend-java/`、`agent-python/`、`frontend/`、`deploy/`、`docs/` 同仓库管理。
- **理由**：单人项目，接口契约与前端类型需要同步修改；减少跨仓库版本对齐成本。
- **代价**：仓库体积增大；CI 需要按目录过滤。

### D3. 模块化单体，单 Maven 模块

- **决策**：Java 只建一个 Maven 模块，按业务包（`system`、`ticket`、`knowledge`、`ai`、`notification`、`analytics`、`integration`）划分，不拆 Spring Cloud 微服务。
- **理由**：本地事务简单，调试成本低；包边界已足够表达模块关系，符合 AGENTS“先模块化单体”。
- **代价**：模块间调用缺少编译期隔离；依赖方向需靠代码评审与 ArchUnit（可选）约束。

### D4. 逻辑外键，不建物理外键约束

- **决策**：数据库只保留索引，不创建 `FOREIGN KEY`；关联完整性由 Service 事务与测试保证。
- **理由**：避免级联删除误伤历史与审计数据；便于后续迁移与演示数据导入；MyBatis-Plus 项目常见做法。
- **代价**：数据库层无兜底，需要集成测试与一致性检查；删除校验必须写在 Service。

### D5. 软删除 + 自然键不可复用

- **决策**：用户、部门、角色、权限、知识文档、通知使用 `deleted` 逻辑删除；`username`、`code`、`ticket_no` 等自然键唯一索引不含 `deleted`，删除后不可复用。
- **理由**：避免 `UNIQUE(key, deleted)` 在多次删除同一键时冲突；保证历史引用与审计语义稳定。
- **代价**：无法重新创建同名账号/编码，需要改名；文档中已声明为设计限制。

### D6. 工单使用 8 状态与两级终态

- **决策**：在 AGENTS 要求的 7 个状态基础上增加 `CANCELLED`（已撤销）；解决后先进入 `RESOLVED`，再归档为 `CLOSED`；`PENDING_CONFIRM` 超过 72 小时自动确认，`RESOLVED` 超过 7 天自动归档。
- **理由**：撤销是真实场景；两级终态让“用户确认”和“归档”语义分离，便于统计；自动任务避免工单长期悬挂。
- **代价**：状态机与定时任务复杂度上升；需要在 UI 与文档中解释 `RESOLVED` 与 `CLOSED` 的区别。
- **备选**：严格只保留 7 个状态，确认后直接 `CLOSED`。

### D7. RabbitMQ 只由 Java 接入

- **决策**：Python 不引入 AMQP 客户端；所有消息由 Java 生产与消费，Java 消费者通过 HTTP 调用 Python。
- **理由**：重试、死信、幂等、消息 schema 集中在一处；Python 保持无状态 HTTP 服务，测试更简单。
- **代价**：Python 无法自主消费任务；Java 消费者成为异步链路单点，需要监控。

### D8. Python 不直连业务库，只走内部 API

- **决策**：Python 无 MySQL 凭据；读取工单上下文与回写解析/运行结果都调用 `/internal/v1`，携带内部令牌与操作人 ID。
- **理由**：符合 AGENTS 的安全边界；权限始终由 Java 判定。
- **代价**：每次上下文获取多一次网络调用；需要处理内部 API 超时与重试。

### D9. AI 首版只读工具，不直接创建或修改工单

- **决策**：AI 只生成建议与工单草稿；创建工单、采纳建议、触发工作流均需人工点击。工具白名单只包含只读查询。
- **理由**：高风险操作必须人工确认；避免 Prompt Injection 造成数据破坏。
- **代价**：自动化程度较低；演示时需要人工配合点击。

### D10. 切片正文只存 Qdrant

- **决策**：不建 `kb_document_chunk` 表；MySQL 保存文档元数据与 `chunk_count`，切片文本与向量存 Qdrant payload。
- **理由**：避免同一份文本双写导致不一致；引用展示所需文本由检索结果返回。
- **代价**：无法用 SQL 直接检索切片；Qdrant 数据损坏时需从原文件重建。

### D11. 本地文件存储 + multipart 传递

- **决策**：附件与知识文档存本地磁盘（`UPLOAD_ROOT`），不使用 MinIO；知识文件由 Java 以 multipart 传给 Python。
- **理由**：减少基础设施；避免共享卷与路径穿越问题；个人项目规模足够。
- **代价**：多实例无法共享文件；大文件传输占用内存与带宽，需限制 20MB。

### D12. Flyway 管理数据库迁移

- **决策**：Phase 2 将当前 DDL 转为 `V1__init_schema.sql`，由 Flyway 在应用启动时执行；Docker 只负责创建空库。
- **理由**：版本化、可重复、可讲解；避免手工执行 SQL 造成环境差异。
- **代价**：多一个启动依赖；需要遵守迁移脚本不可修改的规则。

### D13. 前端 Element Plus + 原型设计令牌

- **决策**：Vue 3 + TypeScript + Vite + Element Plus；沿用原型墨绿主色与信息层级，颜色集中在 CSS 变量。
- **理由**：降低 UI 实现成本；原型已有完整页面结构，便于对齐。
- **代价**：组件默认风格较强，需要覆写样式；不追求独特视觉。

### D14. SSE 流式问答延后到 Phase 4

- **决策**：Phase 3/4 先实现同步问答；流式接口在 RAG 与工作流稳定后补充。
- **理由**：先保证检索、引用、降级链路正确，再优化交互。
- **代价**：首版等待时间较长；需要在前端明确 loading 状态。

## 4. 决策确认结果（2026-12-05）

以下问题已由项目所有者逐项确认，Phase 2 按此执行，不再重新讨论：

| # | 决策点 | 确认结论 |
| --- | --- | --- |
| 1 | Java 版本 | 使用本机已装 JDK 17（D1） |
| 2 | 工单状态机 | 采用 8 状态、`RESOLVED → CLOSED` 两级终态与 72h/7 天自动任务（D6） |
| 3 | 外键策略 | 逻辑外键，不建物理 `FOREIGN KEY`（D4） |
| 4 | AI 首版范围 | 工具只读、AI 不直接创建工单、默认 Mock 模型可跑通，真实 DeepSeek Key 后置（D9） |
| 5 | 文件存储 | 本地磁盘，不引入 MinIO（D11） |
| 6 | 数据库迁移 | Flyway（D12） |

非关键默认值（不再单独提问）：仓库采用 monorepo；前端使用 Element Plus；端口按 `docs/architecture.md`；首版不做 SSE、不做 MCP、不做 Outbox。

## 5. 影响

- Phase 2 的工程骨架、Compose 配置、Flyway 脚本需按本 ADR 落地。
- Phase 3 的工单实现必须围绕 `TicketStateMachine` 与数据范围解析器展开。
- Phase 4 的 Python 服务不得引入数据库驱动；所有业务读写走内部 API。
- 若上述任一决策被否决，需要先更新本 ADR 与相关文档，再开始编码。
