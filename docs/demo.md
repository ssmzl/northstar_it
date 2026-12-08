# 演示账号与演示流程

## 1. 演示账号

仅用于本地开发与演示，密码统一为 `Northstar@2026`；生产环境必须修改或删除这些账号。

| 账号 | 角色 | 部门 | 说明 |
| --- | --- | --- | --- |
| `admin` | 系统管理员 | 信息技术部 | 全部权限、`ALL` 数据范围 |
| `zhouqm` | IT 服务工程师 | 信息技术部 | 查看待分派池、受理与解决工单 |
| `wangln` | IT 服务工程师 | 信息技术部 | 第二个可分配工程师 |
| `chensy` | 普通员工 | 研发中心 | 提交、确认、重开本人工单 |

各角色可见菜单由 `/auth/me` 返回的 `permissions` 决定（仅影响体验，权限仍由后端逐接口校验）：

| 账号 | 可见菜单 |
| --- | --- |
| `admin` | 工作台、工单管理、知识库、AI 助手、Agent 工作流、组织与权限、服务分析、系统设置（全部 8 项） |
| `zhouqm` / `wangln` | 工作台、工单管理、知识库、AI 助手、Agent 工作流、服务分析；无「组织与权限」「系统设置」 |
| `chensy` | 工作台、工单管理、知识库、AI 助手；工单列表仅本人数据，详情无「内部评论」选项 |

## 2. 界面演示路径

1. `admin` 登录 → 工作台：指标卡、最近工单、全局概览；侧边栏 8 项菜单。
2. 工单管理：按状态 / 类型 / 优先级 / SLA 筛选；创建工单；进入详情。
3. 工单详情：按后端 `allowedActions` 显示动作；上传附件（≤10MB）；发表评论；查看操作历史；
   工程师侧可领取 / 受理 / 提交解决，员工确认后关闭。
4. 知识库：上传 Markdown / PDF 等文档 → 解析状态自动轮询 → 检索调试。
5. AI 助手：新建会话 → 多轮问答（SSE 流式、引用来源、停止生成）；无命中或模型不可用时显示降级提示。
6. Agent 工作流：触发 `it_chat` → 查看运行状态与 `intent / retrieve / answer / finalize` 节点。
7. 服务分析：切换 7d / 30d / 90d 与 day / week，查看趋势、分布、SLA 与 AI 指标；点击「导出 CSV」。
8. 系统设置：系统配置、审计日志、「MQ 死信」标签（查看报文 / 重放 / 忽略）。
9. `chensy` 登录对比权限：菜单减少、工单列表仅本人数据、详情无内部评论。

## 3. API 全链路演示

以下步骤均以 `admin` 登录（拥有全部权限），接口真实调用 Java → Python → Qdrant，不依赖演示数据。

1. 登录：`POST /api/v1/auth/login`，body `{"username":"admin","password":"Northstar@2026"}`，后续请求带 `Authorization: Bearer {accessToken}`。
2. 上传样例知识文档：`POST /api/v1/knowledge/documents`（multipart）：`file=@agent-python/tests/fixtures/knowledge_vpn.md`、
   `title=企业 VPN 连接与故障排查`、可选 `categoryId`（如 `GET /api/v1/knowledge/categories/tree` 中的 `office_network_vpn`）。
   返回 `202 { "id": 1, "parseStatus": "UPLOADED" }`。
3. 等待解析完成：轮询 `GET /api/v1/knowledge/documents/{id}` 直到 `parseStatus=PARSED`（并显示 `chunkCount`）；
   失败时为 `FAILED` 且带 `parseError`。`PARSING` 超过 10 分钟的文档会被定时任务置为 `FAILED`，
   可调用 `POST /api/v1/knowledge/documents/{id}/reparse` 重试。
4. 知识检索：`POST /api/v1/knowledge/search`，body `{"query":"VPN 连接不上","topK":5}`，
   应返回该文档的切片、相似度与摘要（`documentId / documentTitle / chunkIndex / score / snippet`）。
5. 创建会话并同步提问：`POST /api/v1/ai/conversations`（`{"title":null,"mode":"AUTO"}`）→
   `POST /api/v1/ai/conversations/{id}/messages`（`{"content":"VPN 连不上应该怎么排查？"}`），
   响应包含 `citations`、`modelName`、`latencyMs`、`runNo`、`degraded`。
6. SSE 流式问答：`POST /api/v1/ai/conversations/{id}/messages/stream`，依次收到 `message` / `citation` / `done`；
   异常时先 `error` 再 `done`。
7. 创建工单触发 AI 建议：`POST /api/v1/tickets` 创建工单（`ticket.created` 事件异步预生成建议），
   或 `POST /api/v1/tickets/{id}/ai/analyze` 手动触发；轮询 `GET /api/v1/tickets/{id}/ai/suggestions`
   拿到 `CLASSIFY` 建议后，`POST /api/v1/tickets/{id}/ai/suggestions/{suggestionId}/adopt` 采纳。
   采纳后工单优先级 / 问题分类更新并写 `EDIT` 历史。
8. 触发 `it_chat` 工作流：`GET /api/v1/agent/workflows` 取 `it_chat` 的 `id`，
   `POST /api/v1/agent/workflows/{id}/run`，body `{"input":{"question":"VPN 连不上怎么办"}}`，
   返回 `202 { "runNo": "RUN-..." }`；随后用 `GET /api/v1/agent/runs/{runNo}` 与
   `GET /api/v1/agent/runs/{runNo}/steps` 查看状态、耗时与节点明细
   （`it_triage` 的 `input` 需 `title` 与 `description`）。
9. AI 指标：`GET /api/v1/analytics/ai?range=7d`，核对建议数、采纳率、任务成功率、工作流成功率与数据库聚合一致
   （无数据时计数为 0、比例为 `null`）。
10. 导出：`GET /api/v1/analytics/export?range=30d`（需要 `analytics:export`），返回带 UTF-8 BOM 的 CSV。

## 4. 演示前准备

- 建议使用独立数据库并在演示前重置：`docker compose down -v` 后重新启动（会清空业务数据、向量与上传文件）。
- 若使用真实模型，先在 `.env` 配好 Key 并重建 `backend-java` / `agent-python`，确认 `/health` 返回 `status=ok`。
- 演示账号密码与 `.env` 中的 `JWT_SECRET` / `INTERNAL_TOKEN` 不要在生产环境沿用示例值。
