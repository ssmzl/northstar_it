# Northstar IT｜企业 IT 智能服务台

面向单一企业内部员工的 IT 服务管理系统：员工提交故障、权限申请与服务请求，IT 工程师受理、分派、处理与关闭，
管理员维护组织权限、知识库与服务策略。AI 用于辅助分类、知识检索与故障诊断，但不绕过权限、不自动执行高风险操作。

## 当前状态

Phase 0 至 Phase 6 已全部完成：需求与架构设计、三端工程骨架、Java 核心业务、Python RAG 与 Agent、
Vue 3 业务页面，以及三端容器化与端到端回归。当前可通过 Docker Compose 一键启动完整系统。

| 模块 | 能力 |
| --- | --- |
| 认证与组织 | JWT 登录 / 刷新 / 注销、RBAC 权限码、部门与数据范围、用户 / 角色 / 部门管理 |
| 工单中心 | 创建、筛选、详情、分派、领取、受理、解决、确认、驳回、撤销、重开；评论与内部评论；完整操作历史；工单附件 |
| 知识库 | 分类树、文档上传（扩展名 / MIME / 魔数 / 大小校验）、解析状态、启停、重解析、检索调试 |
| RAG 与 AI | 真实 Embedding + Qdrant 检索、引用来源、SSE 流式问答、工单分诊建议与采纳、降级提示 |
| Agent | LangGraph 工作流 `it_chat` / `it_triage`，运行与节点记录、超时处理、受控工具调用 |
| 消息与通知 | RabbitMQ 异步通知与 AI 任务、消费幂等、重试、死信落库与管理端重放 |
| 服务分析 | 工单趋势 / 分布 / SLA / AI 指标，CSV 导出 |

质量基线：Java 单测 193 项、Python 单测 199 项全部通过；容器内端到端回归主链路 18 项、异常路径 13 项、
专项 23 项、模型异常 10 项全部通过，前端页面经浏览器实际验证。详细数据见 [verification.md](docs/verification.md)。

## 技术栈（已锁定版本）

| 层 | 技术 |
| --- | --- |
| 前端 | Vue 3.5、TypeScript 5.9、Vite 7.3、Vue Router 4.6、Pinia 3.0、Axios 1.22、Element Plus 2.14（全量引入）、ECharts 6.1（按需注册） |
| Java 后端 | JDK 17、Spring Boot 3.5.16、Spring Security、JJWT 0.12、MyBatis-Plus 3.5.19、MySQL 8.4、Redis 7.4、RabbitMQ 4.3、Flyway |
| Python Agent | Python 3.12、FastAPI、pydantic-settings、LangGraph、langchain-core、langchain-openai、qdrant-client、pypdf、python-docx |
| 部署 | Docker Compose：MySQL / Redis / RabbitMQ / Qdrant + Java / Python / 前端六个服务一键启动 |

## 目录结构

```text
Northstar/
├── docker-compose.yml   # 六个服务的一键编排（中间件 + Java + Python + 前端）
├── .env.example         # 环境变量模板，复制为 .env 使用
├── docs/                # 需求、架构、数据库、API 契约、验证记录、演示与 ADR
├── backend-java/        # Spring Boot 服务（Flyway 迁移脚本、Dockerfile）
├── agent-python/        # FastAPI 服务（Dockerfile）
├── frontend/            # Vue 3 前端（Dockerfile + nginx.conf）
└── 页面原型/             # 既有交互稿，只读参考
```

## 快速开始

```powershell
# 1. 准备配置：必须填写 JWT_SECRET（≥32 字节）与 INTERNAL_TOKEN；模型默认 mock，可不填 Key
Copy-Item .env.example .env

# 2. 一键启动（首次会构建三个应用镜像）
docker compose up -d --build
docker compose ps

# 3. 访问
# 前端        http://localhost:5173
# Java 健康   http://localhost:8080/api/v1/health
# Python 健康 http://localhost:8000/health
```

演示账号与完整演示路径见 [demo.md](docs/demo.md)；本机分别启动三端、Mock / 真实模型切换、
镜像构建加速（`MAVEN_MIRROR_URL`）与常见配置问题见 [development.md](docs/development.md)。

## 文档

| 文档 | 内容 |
| --- | --- |
| [requirements.md](docs/requirements.md) | 角色权限矩阵、工单状态机、知识库与 AI 流程、指标口径、验收标准 |
| [architecture.md](docs/architecture.md) | 系统架构图、模块边界、时序图、通信边界、缓存、MQ、部署拓扑、关键取舍 |
| [database-er.md](docs/database-er.md) | ER 图、24 张表字段、索引与唯一约束、删除策略 |
| [api-contracts.md](docs/api-contracts.md) | REST API、内部 API、Python 契约、MQ 事件 schema、SSE |
| [development.md](docs/development.md) | 环境要求、Docker 一键启动、本机三端、模型切换、测试命令 |
| [demo.md](docs/demo.md) | 演示账号与权限、界面演示路径、API 全链路演示 |
| [verification.md](docs/verification.md) | Phase 3–6 验证记录、联调缺陷与修复、已知限制 |
| [0001-architecture-baseline.md](docs/decisions/0001-architecture-baseline.md) | 技术决策记录（Accepted）与确认结论 |
| [0002-phase2-scaffolding.md](docs/decisions/0002-phase2-scaffolding.md) | Phase 2 范围、验证方式与版本锁定 |
| [V1__init_schema.sql](backend-java/src/main/resources/db/migration/V1__init_schema.sql) | MySQL 8.4 表结构（Flyway V1，24 张表） |
| [V2__seed_rbac.sql](backend-java/src/main/resources/db/migration/V2__seed_rbac.sql) | 权限点、内置角色、演示账号、SLA 策略与系统配置（Flyway V2） |
| [V3__seed_ai.sql](backend-java/src/main/resources/db/migration/V3__seed_ai.sql) | 内置工作流与知识分类（Flyway V3） |
| [0003-phase3-java-core.md](docs/decisions/0003-phase3-java-core.md) | Phase 3 范围、关键决策与验证记录 |
| [0004-phase4-python-rag-agent.md](docs/decisions/0004-phase4-python-rag-agent.md) | Phase 4 范围、关键决策、契约差异与验证记录 |
| [0005-phase5-frontend.md](docs/decisions/0005-phase5-frontend.md) | Phase 5 页面与路由、关键决策、验证记录与已知限制 |
| [0006-phase6-e2e-deployment.md](docs/decisions/0006-phase6-e2e-deployment.md) | Phase 6 容器化决策、端到端回归矩阵、联调缺陷与修复 |

## 已知限制（摘要）

- 本机 Docker Hub 不可达，中间件验证使用本机镜像（MySQL 8.0.46 等）；默认编排锁定 8.4.13 等版本，需在默认镜像下复跑。
- 首次构建需要下载 Maven / PyPI / npm 依赖，Maven Central 较慢时建议配置 `MAVEN_MIRROR_URL`。
- 前端无自动化测试，验收依赖 `vue-tsc`、`vite build` 与浏览器实际操作。
- AI 消息未持久化 `degraded` 标记；刷新后降级提示会丢失。
- MCP Server、多 Agent 协作、人工审批节点未实现。

完整清单与背景见 [verification.md](docs/verification.md#6-已知限制)。

## 下一步

1. 用默认版本中间件镜像（MySQL 8.4.13 等）重新跑一次全量回归，确认 Flyway 与 SQL 兼容性。
2. 评估 Element Plus 按需引入与首屏拆包；补关键交互的前端自动化测试（Vitest / Playwright）。
3. 在演示环境重置数据后录制完整演示流程（员工提单 → 工程师处理 → AI 辅助 → 分析导出）。
