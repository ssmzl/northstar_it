# Northstar IT｜企业 IT 智能服务台

面向单一企业内部员工的 IT 服务管理系统：员工提交故障、权限申请与服务请求，IT 工程师受理、分派、处理与关闭，管理员维护组织权限、知识库与服务策略。AI 用于辅助分类、知识检索与故障诊断，但不绕过权限、不自动执行高风险操作。

## 当前状态

**Phase 0（仓库勘察）、Phase 1（需求 / 架构 / 数据库 / API 设计）、Phase 2（基础设施与三端工程骨架）已完成，下一步进入 Phase 3 Java 核心业务。**

已实际验证：

| 项目 | 验证方式与结果 |
| --- | --- |
| Java | `mvn test` 3 个用例通过（统一响应、traceId、健康接口切片测试）；可执行 jar 构建成功 |
| Python | `pytest` 4 个用例通过；uvicorn 启动后 `GET /health` 返回 200 并回传 `X-Trace-Id` |
| 前端 | `vue-tsc` 类型检查与 `vite build` 通过 |
| Compose | `docker compose config` 解析通过；四个容器实际启动，MySQL / Redis / RabbitMQ healthcheck 通过，Qdrant `/readyz` 返回 200 |
| MySQL / Flyway | 本机 Docker（MySQL 8.0.46）启动 Java 应用后 Flyway 自动执行 V1，24 张业务表与 `flyway_schema_history` 创建成功；二次启动输出 `Schema northstar_it is up to date. No migration necessary.`；表字符集 `utf8mb4_0900_ai_ci`、`+08:00` 时区与 DDL 一致 |
| 依赖连通性 | `actuator/health` 返回 UP：db（MySQL 8.0）、redis（7.4.12）、rabbit（4.3.5）；`/api/v1/health` 返回统一 `Result` 与 `X-Trace-Id` |

尚未验证（受环境限制，不能算已完成）：

- MySQL 8.4.13 未实际运行：Docker Hub 直连超时，本次改用本机已有 `mysql:8.0` 完成验证，Compose 默认镜像仍锁定 8.4.13。
- Java ↔ 前端端到端链路未跑通（前端未与后端联合启动做浏览器联调）。
- Redis / RabbitMQ 只验证了连接与健康检查，MQ 拓扑、消息幂等、缓存逻辑属 Phase 3。
- `页面原型/northstar_it_prototype.html` 仍是交互原型，其中的数据、统计值与 AI 回复均为演示内容。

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

## 技术栈（已锁定版本）

| 层 | 技术 |
| --- | --- |
| 前端 | Vue 3.5、TypeScript 5.9、Vite 7.3、Vue Router 4.6、Pinia 3.0、Axios 1.x、Element Plus 2.14（ECharts 在 Phase 5 引入） |
| Java 后端 | JDK 17、Spring Boot 3.5.16、MyBatis-Plus 3.5.19、MySQL 8.4、Redis 7.4、RabbitMQ 4.3、Flyway（Spring Security / JWT 在 Phase 3 引入） |
| Python Agent | Python 3.12、FastAPI、pydantic-settings（LangChain / LangGraph / Qdrant 在 Phase 4 引入） |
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

# 2. Java（PowerShell 示例）
$env:JAVA_HOME = "C:\Users\lc\.jdks\ms-17.0.16"
cd backend-java
mvn spring-boot:run
# 应用健康：http://localhost:8080/api/v1/health
# 依赖健康：http://localhost:8080/actuator/health（local profile 显示 MySQL/Redis/RabbitMQ 明细）

# 3. Python
cd agent-python
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -e ".[dev]"
.\.venv\Scripts\python.exe -m uvicorn app.main:app --port 8000
# 健康：http://localhost:8000/health

# 4. 前端
cd frontend
npm install
npm run dev
# http://localhost:5173 ，/api 由 Vite 代理到 http://localhost:8080
```

注意：本机 3306 已被本地 MySQL 9.5 占用，因此 Compose 的 MySQL 宿主端口默认映射为 **3307**（容器内仍是 3306）。`SPRING_DATASOURCE_URL` 默认也指向 `localhost:3307`，无需额外修改。

## 已知遗留

- MySQL 8.4.13 尚未真机验证（Docker Hub 不可达），当前 DDL 已在 MySQL 8.0.46 执行通过；网络恢复后建议用默认镜像再跑一次 Flyway。
- Element Plus 当前为全量引入，首屏 JS 约 1.0 MB，Phase 5 改为按需引入。
- 未引入 Spotless / ArchUnit（ADR-0002 P7 选择 Phase 3 视情况再定）。
- 前端 Dockerfile 与 Compose 应用服务在 Phase 6 补充。

## 下一步

1. Phase 3：Java 核心业务（认证与 RBAC、组织管理、工单状态机、MQ、审计）。
2. Phase 4：Python RAG 与 LangGraph 工作流。
3. Phase 5：前端业务页面接入真实接口。
4. Phase 6：联调、测试、部署与一键启动。
