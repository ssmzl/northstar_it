# Northstar IT｜企业 IT 智能服务台

面向单一企业内部员工的 IT 服务管理系统：员工提交故障、权限申请与服务请求，IT 工程师受理、分派、处理与关闭，管理员维护组织权限、知识库与服务策略。AI 用于辅助分类、知识检索与故障诊断，但不绕过权限、不自动执行高风险操作。

## 当前状态

**Phase 0（仓库勘察）与 Phase 1（需求、架构、数据库、API 设计）已完成，技术决策已确认（ADR-0001 Accepted），下一步进入 Phase 2 工程骨架。**

- 仓库中尚无业务代码、构建配置与数据库实例。
- `页面原型/northstar_it_prototype.html` 是交互原型，页面中的数据、统计值与 AI 回复均为演示内容，不代表已实现能力。
- 数据库 DDL 尚未在真实 MySQL 8 执行验证（本机 Docker 守护进程未启动）。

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

## 规划中的技术栈

| 层 | 技术 |
| --- | --- |
| 前端 | Vue 3、TypeScript、Vite、Vue Router、Pinia、Axios、Element Plus、ECharts |
| Java 后端 | JDK 17、Spring Boot 3.5、Spring Security、JWT、MyBatis-Plus、MySQL 8、Redis 7、RabbitMQ 4、Flyway |
| Python Agent | Python 3.11+、FastAPI、LangChain、LangGraph、Qdrant |
| 部署 | Docker Compose（MySQL、Redis、RabbitMQ、Qdrant、Java、Python、前端） |

## 规划中的目录结构

```text
Northstar/
├── docs/               # 设计文档
├── deploy/             # 部署辅助文件
├── backend-java/       # Spring Boot 服务（Phase 2 创建）
├── agent-python/       # FastAPI + LangGraph 服务（Phase 2 创建）
├── frontend/           # Vue 3 前端（Phase 2 创建）
└── 页面原型/            # 既有交互稿，只读参考
```

## 本地环境要求

- JDK 17（本机当前 `java` 指向 1.8，需要设置 `JAVA_HOME` 指向 JDK 17 后再构建）
- Maven 3.9+
- Node.js 20+ 与 npm
- Python 3.11+
- Docker Desktop（Phase 2 起需要，当前守护进程未启动）

配置模板见 [.env.example](.env.example)，复制为 `.env` 后填入本地值；`.env` 不提交到 Git。

## 下一步

1. Phase 2：Docker Compose 基础设施、三个工程骨架、健康检查、统一配置、Flyway 迁移。
2. Phase 3：Java 核心业务（认证、RBAC、工单、状态机、MQ、审计）。
3. Phase 4：Python RAG 与 LangGraph 工作流。
4. Phase 5：前端页面接入真实接口。
5. Phase 6：联调、测试、部署与 README 完善。
