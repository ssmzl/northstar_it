# scripts：本地端到端验证脚本

仅用于本机联调和回归验证，不属于 Java / Python / 前端业务代码，也不接入 CI。脚本通过 HTTP、RabbitMQ 管理 API 和 `docker exec mysql` 验证真实容器链路，所有断言结果以终端输出为准。

## 1. 文件说明

| 文件 | 内容 | 断言数 |
|---|---|---|
| `01-main.ps1` | 容器端到端主链路：三端可达性、鉴权与权限快照、工单 + MQ + AI 建议、知识库上传→解析→向量入库→检索、AI 同步 / SSE、Agent 工作流、站内通知、CSV 导出 | 18（M1–M18） |
| `02-negative.ps1` | 异常路径：未带令牌、非法令牌、刷新令牌重放、越权访问、非法文件类型、检索无结果、参数校验、内部 API 鉴权 | 13（N1–N13） |
| `03-special.ps1` | 专项回归：工单附件权限与大小/数量上限、`analytics:export`、死信重放、重复消息幂等、工作台 SLA 口径 | 23（P1–P23） |
| `04-model-fault.ps1` | 模型异常路径：检索无结果降级、模型超时/不可用、Agent 宕机、恢复验证，按 `-Phase` 分四次执行 | 10（X1–X10） |
| `common.ps1` | 公用函数：读取 `.env`、`Invoke-Api`（curl.exe）、`Invoke-Sql`（docker exec mysql）、`Invoke-Sse`、`Upload-Multipart`、`Download-File`、`Publish-Event`、`Write-Check` / `Show-Summary` | — |
| `probe-large.ps1` | 探测 21MB 附件上传的实际返回（排查 multipart 上限） | 无断言，仅打印 |
| `probe-timeout.ps1` | 探测模型超时场景下的响应与 `ai_message` 落库内容 | 无断言，仅打印 |
| `override-nohit.yml` | Compose 覆盖配置：`SCORE_THRESHOLD=0.99`，构造“检索无结果” | — |
| `override-timeout.yml` | Compose 覆盖配置：`LLM_BASE_URL` 指向不可达地址、`LLM_TIMEOUT_SECONDS=3`，构造“模型超时/不可用” | — |

## 2. 前置条件

- Windows + Windows PowerShell 5.1（脚本用 `$PSScriptRoot`、`curl.exe`、`docker` CLI，未在 PowerShell 7 上验证）。
- Docker Compose 全栈已启动且健康，容器名与端口依赖如下：

| 容器 | 端口 | 用途 |
|---|---|---|
| `northstar-api` | 8080 | Java 接口（`/api/v1`）与内部 API |
| `northstar-agent` | 8000 | Python Agent 健康检查与调用 |
| `northstar-web` | 5173 | 前端静态页与 Nginx `/api` 代理 |
| `northstar-mysql` | 3307（容器内 3306） | `docker exec` 执行 SQL |
| `northstar-rabbitmq` | 15672（管理端） | 发布测试消息，exchange `northstar.topic` |

- 仓库根目录存在 `.env`，脚本读取 `MYSQL_USER`、`MYSQL_PASSWORD`、`RABBITMQ_DEFAULT_USER`、`RABBITMQ_DEFAULT_PASS`。
- 演示账号 `admin` / `chensy` / `zhouqm` 可登录，密码见 `docs/demo.md`，且种子数据 `V2__seed_rbac.sql` 已执行。
- 部分断言按真实模型输出编写（DashScope 对话 + SiliconFlow 嵌入）。Mock 模式下 `M8`、`M13`、`M14`、`X9` 等结果会不同，属预期。
- 脚本按当前开发机约定写死了仓库根路径 `D:\a_java\Northstar\.env`（`common.ps1` 第 12 行），换机器或换目录需要修改；临时文件统一写到 `%TEMP%\northstar-e2e`。

启动方式见 `docs/development.md` 或根目录 `README.md`。

## 3. 运行方式

```powershell
cd D:\a_java\Northstar

# 按顺序执行：主链路 → 异常路径 → 专项回归
powershell -ExecutionPolicy Bypass -File .\scripts\01-main.ps1
powershell -ExecutionPolicy Bypass -File .\scripts\02-negative.ps1
powershell -ExecutionPolicy Bypass -File .\scripts\03-special.ps1
```

输出格式为每条断言一行 `[PASS]/[FAIL] 用例名 | 明细`，结尾 `Show-Summary` 打印逐条状态与 `通过 N 项，失败 M 项`。脚本不会以非零退出码标记失败，**以汇总行的失败数为准**。

`01-main.ps1` 会把本次的 `ticketId`、`docId`、`convId`、`runNo` 和三个账号的令牌写入 `%TEMP%\northstar-e2e\context.json`，便于失败后手工复现；后续脚本不依赖该文件。

### 3.1 模型异常路径（04）

`04-model-fault.ps1` 必须按 phase 分四次执行，每次先调整 `agent-python` 容器配置或状态：

| 顺序 | 命令 | 前置操作 |
|---|---|---|
| 1 | `powershell -ExecutionPolicy Bypass -File .\scripts\04-model-fault.ps1 -Phase nohit` | `docker compose -f docker-compose.yml -f scripts/override-nohit.yml up -d agent-python` |
| 2 | `powershell -ExecutionPolicy Bypass -File .\scripts\04-model-fault.ps1 -Phase model-failure` | `docker compose -f docker-compose.yml -f scripts/override-timeout.yml up -d agent-python` |
| 3 | `powershell -ExecutionPolicy Bypass -File .\scripts\04-model-fault.ps1 -Phase agent-down` | `docker compose stop agent-python` |
| 4 | `powershell -ExecutionPolicy Bypass -File .\scripts\04-model-fault.ps1 -Phase recovery` | 去掉覆盖配置重启：`docker compose up -d agent-python` |

全部跑完后务必用最后一条命令恢复正式配置，否则 Agent 仍处于降级或不可用状态。

## 4. 已知副作用

- 会在库里产生测试数据：工单、知识文档、会话与消息、站内通知、死信记录等，仅适合本地或演示环境。
- `03-special.ps1` 直接对数据库执行 SQL：读取 `sys_mq_consume_log`、`sys_dead_letter_message`，并 `update sys_ticket set created_at=...` 构造 SLA 超时工单。
- 21MB 附件用例会在 `%TEMP%\northstar-e2e` 生成大文件，可手工删除；脚本不会自动清理。

## 5. 结果记录

本轮验证的结论、缺陷与修复记录整理在 `docs/verification.md` 第 2 章（主链路 18 项、异常路径 13 项、专项回归 23 项、模型异常路径 10 项）。

## 6. 常见问题

| 现象 | 排查方向 |
|---|---|
| `Get-Login` 抛“登录失败” | `.env` 是否缺少数据库/RabbitMQ 配置；种子账号是否已导入；容器是否健康 |
| 断言 `M8` / `M13` 超时 | 真实模型响应慢或额度不足，查看 `docker compose logs agent-python` 与 `ai_task` 状态 |
| `P13` 死信不出现 | RabbitMQ 管理端 15672 未启动、exchange `northstar.topic` 不存在，或消费端未注册重试 |
| `Invoke-Sql` 无输出 | `northstar-mysql` 容器未运行，或 `.env` 中 `MYSQL_USER` / `MYSQL_PASSWORD` 与实际容器不一致 |
| 前端 / Nginx 相关项失败 | `northstar-web` 未启动，或 5173 端口被占用 |
