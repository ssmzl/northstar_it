# Northstar IT｜企业 IT 智能服务台

面向单一企业内部员工的 IT 服务管理系统：员工提交故障、权限申请与服务请求，IT 工程师受理、分派、处理与关闭，管理员维护组织权限、知识库与服务策略。AI 用于辅助分类、知识检索与故障诊断，但不绕过权限、不自动执行高风险操作。

## 当前状态

**Phase 0（仓库勘察）、Phase 1（需求 / 架构 / 数据库 / API 设计）、Phase 2（基础设施与三端工程骨架）、Phase 3（Java 核心业务）已完成，下一步进入 Phase 4 Python RAG 与 Agent。**

Phase 3 已实际验证（2026-12-06，本机 Docker：MySQL 8.0.46 / Redis 7.4.12 / RabbitMQ 4.3.5 / Qdrant v1.20.3）：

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

尚未验证或未实现（不计入已完成）：

- 工单附件、AI 分析、知识库、Agent、Python 内部 API 与 SSE 属于后续阶段。
- SLA 扫描、自动确认、自动归档仅用加速间隔验证逻辑，未按生产默认间隔（15 分钟 / 1 小时 / 每天）做长时间等待。
- MySQL 8.4.13 仍未真机验证（仍为本机 `mysql:8.0` 镜像）。
- 前端尚未接入真实接口（Phase 5）。
- 死信消息目前只记录日志，管理端重放入口未实现。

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
| [0003-phase3-java-core.md](docs/decisions/0003-phase3-java-core.md) | Phase 3 范围、关键决策与验证记录 |

## 技术栈（已锁定版本）

| 层 | 技术 |
| --- | --- |
| 前端 | Vue 3.5、TypeScript 5.9、Vite 7.3、Vue Router 4.6、Pinia 3.0、Axios 1.x、Element Plus 2.14（ECharts 在 Phase 5 引入） |
| Java 后端 | JDK 17、Spring Boot 3.5.16、Spring Security、JJWT 0.12、MyBatis-Plus 3.5.19、MySQL 8.4、Redis 7.4、RabbitMQ 4.3、Flyway |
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

## 演示账号

仅用于本地开发与演示，密码统一为 `Northstar@2026`；生产环境必须修改或删除这些账号。

| 账号 | 角色 | 部门 | 说明 |
| --- | --- | --- | --- |
| `admin` | 系统管理员 | 信息技术部 | 全部权限、`ALL` 数据范围 |
| `zhouqm` | IT 服务工程师 | 信息技术部 | 查看待分派池、受理与解决工单 |
| `wangln` | IT 服务工程师 | 信息技术部 | 第二个可分配工程师 |
| `chensy` | 普通员工 | 研发中心 | 提交、确认、重开本人工单 |

## 已知遗留

- 工单附件、知识库、AI 助手、Agent 工作流、Python 内部 API 与 SSE 尚未实现（Phase 4 / 5）。
- 死信消息目前由消费者记录日志，管理端查看与重放入口未实现。
- SLA 扫描、自动确认与自动归档用加速调度验证过逻辑，未按生产默认间隔做长时间等待验证。
- MySQL 8.4.13 尚未真机验证（Docker Hub 不可达），当前 DDL 已在 MySQL 8.0.46 执行通过；网络恢复后建议用默认镜像再跑一次 Flyway。
- Element Plus 当前为全量引入，首屏 JS 约 1.0 MB，Phase 5 改为按需引入。
- 未引入 Spotless / ArchUnit（ADR-0002 P7 选择 Phase 3 视情况再定）。
- 前端 Dockerfile 与 Compose 应用服务在 Phase 6 补充。

## 下一步

1. Phase 4：Python RAG 与 LangGraph 工作流（文档解析、检索、AI 分类建议、内部回调）。
2. Phase 5：前端业务页面接入真实接口（含附件与 AI 助手页面）。
3. Phase 6：联调、测试、部署与一键启动。
