# ADR-0002：Phase 2 工程骨架的范围与验证方式

- 状态：Accepted（已选择，2026-12-05）
- 日期：2026-12-05
- 阶段：Phase 2
- 前置：`docs/decisions/0001-architecture-baseline.md`（Accepted）
- 相关：`docs/architecture.md`、`deploy/mysql/init/01-schema.sql`、`.env.example`

## 1. 背景

ADR-0001 已确认六大决策（JDK 17、8 状态机、逻辑外键、AI 只读、本地存储、Flyway）。`docs/architecture.md` 已固定技术栈版本区间、包名 `com.northstar.it`、端口规划与健康检查路径（Java `actuator/health`、Python `/health`、Compose healthcheck）。

因此 Phase 2 剩下的分歧不在“用什么技术”，而在**做到什么深度、按什么顺序、在没有 Docker 的情况下如何验证**。本 ADR 列出 7 个待选项，选定后即为 Phase 2 的执行边界。

## 2. 选定结果（2026-12-05）

| 编号 | 决策点 | 选定 |
| --- | --- | --- |
| P1 | 实施顺序与提交节奏 | **A**：串行六步，每步一次提交并推送，跑通再进下一步 |
| P2 | Docker 不可用时 DDL 验证 | **A**：先交付并如实标注“未在真实 MySQL 执行”，Docker 可用后补验证（2026-12-05 已用本机 MySQL 8.0.46 补做，见第 5 节） |
| P3 | DDL 单一来源 | **A**：转 Flyway V1 后删除 `deploy/mysql/init/01-schema.sql` |
| P4 | 基础设施接入深度 | **A**：容器 + healthcheck + 应用侧连接配置；MQ 拓扑、缓存逻辑、种子数据留 Phase 3 |
| P5 | Python 依赖管理 | **A**：`pyproject.toml` + pip + venv |
| P6 | 前端容器化时机 | **B**：Phase 2 仅本地 `vite dev`，Dockerfile 放 Phase 6 |
| P7 | 质量工具 | **A**：Phase 2 不引入 Spotless / ArchUnit |

以下选项明细保留作为决策依据。环境前提：Docker Desktop 当时未启动，DDL 暂无真机验证条件。

### P1. 实施顺序与提交节奏

| 选项 | 内容 | 影响 |
| --- | --- | --- |
| **A（推荐）** | 串行六步：基础设施 → Flyway/DDL → Java 骨架 → Python 骨架 → 前端骨架 → 端到端健康检查；每步一次提交并推送，跑通再进下一步 | 反馈快、问题定位准；提交历史可读，但提交次数多（约 6 次） |
| B | 三个骨架并行搭建，一次提交；基础设施与端到端验证后补 | 速度快，但一次改动量大、出错时定位成本高 |
| C | 只做 Java 端最小闭环（骨架 + Flyway + actuator），Python 推迟到 Phase 4、前端推迟到 Phase 5 | 范围最小，但 Phase 2 的“端到端健康检查”目标不成立 |

### P2. Docker 不可用时的 DDL 验证方式

| 选项 | 内容 | 影响 |
| --- | --- | --- |
| **A（推荐）** | 先交付 Compose 与 Flyway 脚本，明确标注“DDL 未在真实 MySQL 8 执行”；Docker 可用后一次性验证（`flyway migrate` + 24 表与索引核对） | 不阻塞进度，但存在 DDL 语法/字符集问题后置暴露的风险 |
| B | 本地安装 MySQL 8（zip 免安装版）用于验证 | 验证最扎实，但改动本机环境，且与容器环境仍有差异 |
| C | 暂停 Phase 2，等 Docker 可用 | 无风险，但项目停滞 |

### P3. DDL 单一来源

| 选项 | 内容 | 影响 |
| --- | --- | --- |
| **A（推荐）** | 转为 `backend-java/src/main/resources/db/migration/V1__init_schema.sql` 后，删除 `deploy/mysql/init/01-schema.sql` | 单一来源，不会出现两份 DDL 漂移；历史版本查 Git 即可 |
| B | 两处都保留，`deploy/mysql/init` 作为只读参考 | 查阅方便，但后续改动必然遗漏其中一份 |

### P4. Phase 2 基础设施接入深度

| 选项 | 内容 | 影响 |
| --- | --- | --- |
| **A（推荐）** | 容器全部启动 + healthcheck + 应用侧连接配置（数据源、Redis、RabbitMQ 客户端可连通）；业务缓存、MQ 拓扑、种子数据留到 Phase 3 | 骨架可验证“连得上”，又不提前写未使用的业务逻辑 |
| B | 仅启动 MySQL/Redis/RabbitMQ/Qdrant 容器，应用不接入 | 最小改动，但 Phase 2 的端到端健康检查覆盖不到中间件 |
| C | 一次接满：MQ 交换机/队列/DLQ 声明 + Redis 缓存配置 + Flyway V2 种子（管理员、角色、权限） | 后续省事，但提前引入未验证的业务假设（角色码、权限码在 Phase 3 才定稿） |

### P5. Python 依赖与运行方式

| 选项 | 内容 | 影响 |
| --- | --- | --- |
| **A（推荐）** | `pyproject.toml`（PEP 621）+ 本机 `python -m venv` + `pip install -e ".[dev]"` | 零新增工具链，与 AGENTS 要求的 `pyproject.toml` 一致 |
| B | `pyproject.toml` + `uv` | 装包快、锁文件好用，但需额外安装工具 |
| C | 以 `requirements.txt` 为主，`pyproject.toml` 仅保留元数据 | 最朴素，但与文档约定的依赖声明方式不一致 |

### P6. 前端容器化时机

| 选项 | 内容 | 影响 |
| --- | --- | --- |
| **A（推荐）** | Phase 2 即提供 `frontend/Dockerfile`（Nginx 托管构建产物）并纳入 Compose，同时保留 Vite 本地 dev | Compose 一键起全栈；多维护一个 Dockerfile 与 Nginx 配置 |
| B | Phase 2 仅本地 `vite dev`，Dockerfile 放到 Phase 6 | 少一层配置，但 Phase 2 起 Compose 无法一键启动完整前端 |

### P7. 质量工具引入时机

| 选项 | 内容 | 影响 |
| --- | --- | --- |
| **A（推荐）** | Phase 2 不引入，只保证编译、单测、构建可跑；Phase 3 视模块边界实际情况再加 | 不增加无用配置 |
| B | 现在就引入 Spotless（格式化）+ ArchUnit（模块依赖约束） | 早期建立约束，但骨架阶段模块还未成形，规则容易反复改 |
| C | 仅引入 ArchUnit，先约束 `system/ticket/...` 包依赖方向 | 防止包依赖腐化，但当前只有空包，收益延后 |

## 3. 已锁定的默认值（不再提问）

以下按现有文档与环境直接执行，不需要你逐项确认：

| 项目 | 取值 | 来源 |
| --- | --- | --- |
| Java 包名 | `com.northstar.it`；Maven 坐标 `com.northstar:northstar-it-api` | `architecture.md` §4 |
| Java 编译 | `maven.compiler.release=17`，Maven 运行时 `JAVA_HOME=~/.jdks/ms-17.0.16` | ADR-0001 D1 |
| Spring Boot / MyBatis-Plus | 3.5.x 最新 patch / `mybatis-plus-spring-boot3-starter` 3.5.x，版本写入 `pom.xml` | `architecture.md` §3 |
| 数据库迁移 | Flyway + `flyway-mysql`，脚本名 `V{n}__{描述}.sql`，已执行脚本不可修改 | ADR-0001 D12 |
| 主键 | `BIGINT AUTO_INCREMENT`（与全局规范一致，DDL 现状） | `01-schema.sql` |
| 端口 | 按 `.env.example`：前端 5173、Java 8080、Python 8000、MySQL 3307（映射容器 3306）、Redis 6379、RabbitMQ 5672/15672、Qdrant 6333/6334 | `.env.example` |
| Compose | 项目名 `northstar`，命名卷持久化 MySQL/Redis/RabbitMQ/Qdrant 数据 | `architecture.md` §14 |
| 健康检查 | Java `actuator/health`、Python `/health`（模型 Key 缺失返回 `degraded`）、前端静态页 | `architecture.md` §6/§13 |
| 前端工具链 | npm（本机 11.x）、Vite、TypeScript、Element Plus 2.x、Pinia、Router | `architecture.md` §3 |
| Python 版本 | 3.12（本机 3.12.6，满足 3.11+） | 环境勘察 |
| 模型默认 | `LLM_PROVIDER=mock`，不调用外部服务 | `.env.example` |
| 接口文档 | SpringDoc OpenAPI，与实现保持一致 | AGENTS §5.1 |

Phase 2 时按 Docker Hub / Maven Central 查证锁定的版本（非镜像部分仍为当前默认）：

| 组件 | 版本 |
| --- | --- |
| Spring Boot | 3.5.16（JDK 17） |
| MyBatis-Plus | 3.5.19（`mybatis-plus-spring-boot3-starter`） |
| SpringDoc | 2.10.1（2.x 对应 Spring Boot 3） |

镜像最初锁定为 `mysql:8.4.13` / `redis:7.4.12-alpine` / `rabbitmq:4.3.8-management` /
`qdrant/qdrant:v1.20.3`，但本机拉取不到，后续验证均在第 5 节记录的实测镜像上完成。
2026-12-09 确认：不再追新，`docker-compose.yml` 与 `.env.example` 的默认镜像直接采用实测版本
（`mysql:8.0`、`redis:7-alpine`、`rabbitmq:4.3.5-management-alpine`、`qdrant/qdrant:v1.20.2`），
使“默认编排即验证过的编排”，其他版本仍可经环境变量覆盖。

## 4. 选定后的影响

- P1 决定提交粒度与我的执行节奏；选 A 时每个子步骤结束我都会给出验证结果与遗留项。
- P2 决定 Phase 2 总结中“已验证/未验证”的措辞，必须如实标注 DDL 是否真机执行。
- P3 影响 `deploy/` 目录形态与 README 链接。
- P4 直接决定 Phase 2 的代码量边界，是本 ADR 中最影响工作量的一项。
- P5/P6/P7 影响工程配置与 Compose 服务数量。

## 5. 真机验证记录（2026-12-05 补充）

Docker Desktop 可用后补做 P2-A 的验证。Docker Hub 直连超时，改用本机已有镜像，实际版本与锁定版本存在差异，记录如下：

| 组件 | 实际验证镜像 | 与锁定版本差异 |
| --- | --- | --- |
| MySQL | `mysql:8.0`（8.0.46） | 锁定 8.4.13 未运行 |
| Redis | `redis:7-alpine`（7.4.12） | 实际版本与 7.4.12 一致，tag 更宽 |
| RabbitMQ | `rabbitmq:4.3.5-management-alpine`（4.3.5） | 锁定 4.3.8 未运行 |
| Qdrant | `qdrant/qdrant:v1.20.2` | 与 v1.20.3 差一个补丁版本 |

验证结果：

- Flyway V1 首次执行成功（0.672s），创建 24 张业务表 + `flyway_schema_history`，`success = 1`。
- 表排序规则均为 `utf8mb4_0900_ai_ci`，服务端时区 `+08:00`，中文表注释正确入库。
- 二次启动输出 `Schema northstar_it is up to date. No migration necessary.`，未重复建表。
- `actuator/health`：db / redis / rabbit 均 UP；Qdrant `/readyz` 返回 200，`all shards are ready`。
- `/api/v1/health` 返回统一 `Result`，`X-Trace-Id` 正常透传。

环境调整：MySQL 宿主端口由 3306 改为 **3307**（本机 3306 被本地 MySQL 服务占用），容器内仍为 3306。Compose 镜像支持 `MYSQL_IMAGE`、`REDIS_IMAGE`、`RABBITMQ_IMAGE`、`QDRANT_IMAGE` 覆盖；默认值已于 2026-12-09 改为上表实测镜像，与验证环境保持一致。
