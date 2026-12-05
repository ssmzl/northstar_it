# 数据库设计（ER 图与表结构）

> 阶段：Phase 1
> 数据库：MySQL 8（InnoDB / utf8mb4）
> DDL 文件：`deploy/mysql/init/01-schema.sql`
> 说明：字段与索引以 DDL 为准，本文解释设计与取舍。

## 1. 通用约定

| 项目 | 约定 |
| --- | --- |
| 主键 | `BIGINT NOT NULL AUTO_INCREMENT`，统一命名 `id` |
| 表名 / 字段名 | `snake_case` |
| 时间 | `created_at`、`updated_at`，类型 `DATETIME`，默认 `CURRENT_TIMESTAMP`；连接时区固定 `+08:00` |
| 逻辑删除 | `deleted TINYINT NOT NULL DEFAULT 0`（0 未删除，1 已删除） |
| 金额 / 比例 | `DECIMAL`，禁止用浮点 |
| 枚举 | 存 `VARCHAR` 编码（如 `PENDING_ASSIGN`），Java 用枚举映射；不使用 MySQL `ENUM`，便于扩展 |
| 外键 | **逻辑外键**，不建物理 `FOREIGN KEY` 约束，由 Service 层保证一致性（见 ADR-0001） |
| 字符集 | `utf8mb4` + `utf8mb4_0900_ai_ci` |
| 注释 | 所有表与关键字段带 `COMMENT` |

只追加表（`sys_ticket_history`、`sys_audit_log`、`ai_message`、`agent_workflow_run_step`、`sys_mq_consume_log`）不设 `updated_at` 与 `deleted`，因为它们不修改、不删除。这是对“统一时间字段”的有意收敛，避免无意义字段。

时间字段命名使用 `created_at` / `updated_at`，遵循项目级 `AGENTS.md`；全局编码规则中的 `create_time` / `update_time` 在本项目不适用。

## 2. ER 图

```mermaid
erDiagram
    sys_department ||--o{ sys_department : "父子部门"
    sys_department ||--o{ sys_user : "所属部门"
    sys_user ||--o{ sys_user_role : "授予"
    sys_role ||--o{ sys_user_role : "被授予"
    sys_role ||--o{ sys_role_permission : "包含"
    sys_permission ||--o{ sys_role_permission : "被包含"
    sys_user ||--o{ sys_ticket : "申请"
    sys_user ||--o{ sys_ticket : "处理"
    sys_ticket ||--o{ sys_ticket_comment : "评论"
    sys_ticket ||--o{ sys_ticket_history : "历史"
    sys_ticket ||--o{ sys_ticket_attachment : "附件"
    sys_ticket ||--o{ ai_suggestion : "AI 建议"
    kb_category ||--o{ kb_category : "父子分类"
    kb_category ||--o{ kb_document : "归类"
    kb_document ||..o{ ai_task : "多态业务关联"
    ai_task ||..o{ ai_suggestion : "产出"
    ai_conversation ||--o{ ai_message : "消息"
    agent_workflow ||--o{ agent_workflow_run : "运行"
    agent_workflow_run ||--o{ agent_workflow_run_step : "节点记录"
    sys_user ||--o{ sys_notification : "接收"
    sys_user ||--o{ sys_audit_log : "操作"

    sys_ticket {
        bigint id PK
        varchar ticket_no UK
        varchar type
        varchar priority
        varchar status
        bigint applicant_id FK
        bigint assignee_id FK
        bigint department_id
        datetime created_at
        int version
    }

    sys_user {
        bigint id PK
        varchar username UK
        varchar password_hash
        varchar real_name
        bigint department_id FK
        tinyint status
    }

    sys_ticket_history {
        bigint id PK
        bigint ticket_id FK
        varchar action
        varchar from_status
        varchar to_status
        bigint operator_id
        datetime created_at
    }

    ai_suggestion {
        bigint id PK
        bigint ticket_id FK
        bigint task_id FK
        varchar type
        decimal confidence
        tinyint adopted
    }

    kb_document {
        bigint id PK
        bigint category_id FK
        varchar title
        varchar parse_status
        int chunk_count
        tinyint enabled
    }
```

## 3. 表清单

| # | 表名 | 用途 | 删除策略 | 设计容量假设（演示规模） |
| --- | --- | --- | --- | --- |
| 1 | `sys_department` | 部门树 | 逻辑删除 | 百级 |
| 2 | `sys_user` | 用户账号 | 逻辑删除 | 千级 |
| 3 | `sys_role` | 角色与数据范围 | 逻辑删除 | 十级 |
| 4 | `sys_permission` | 权限点/菜单 | 逻辑删除（内置只读） | 百级 |
| 5 | `sys_user_role` | 用户-角色 | 物理删除关联 | 千级 |
| 6 | `sys_role_permission` | 角色-权限 | 物理删除关联 | 百级 |
| 7 | `sys_ticket` | 工单主表 | 不删除 | 十万级 |
| 8 | `sys_ticket_comment` | 评论与解决方案 | 逻辑删除 | 十万级 |
| 9 | `sys_ticket_history` | 工单操作历史 | 只追加 | 百万级 |
| 10 | `sys_ticket_attachment` | 工单附件元数据 | 逻辑删除 | 十万级 |
| 11 | `sys_sla_policy` | 优先级 SLA 策略 | 物理维护 | 4 行 |
| 12 | `kb_category` | 知识分类 | 逻辑删除 | 百级 |
| 13 | `kb_document` | 知识文档元数据 | 逻辑删除 | 万级 |
| 14 | `ai_conversation` | AI 会话 | 逻辑删除 | 万级 |
| 15 | `ai_message` | 会话消息 | 只追加 | 十万级 |
| 16 | `ai_task` | 异步 AI 任务 | 不删除 | 万级 |
| 17 | `ai_suggestion` | AI 建议与采纳 | 不删除 | 十万级 |
| 18 | `agent_workflow` | 工作流定义 | 逻辑删除 | 十级 |
| 19 | `agent_workflow_run` | 工作流运行实例 | 不删除 | 万级 |
| 20 | `agent_workflow_run_step` | 工作流节点记录 | 不删除 | 十万级 |
| 21 | `sys_notification` | 站内通知 | 逻辑删除 | 十万级 |
| 22 | `sys_config` | 系统配置 | 物理维护 | 百级 |
| 23 | `sys_audit_log` | 审计日志 | 只追加 | 百万级 |
| 24 | `sys_mq_consume_log` | MQ 消费幂等记录 | 定期清理（保留 30 天） | 百万级 |

未建表说明：

- `sys_ticket_assignment`：分派历史合并到 `sys_ticket_history` 的 `from_assignee_id` / `to_assignee_id`，避免额外表与双写。
- `kb_document_chunk`：切片文本与向量保存在 Qdrant payload，MySQL 只存 `chunk_count`。避免同一份文本双写导致不一致；引用展示所需文本由检索结果返回。
- `sys_login_log`：登录成功/失败写入 `sys_audit_log`，首版不单表。

## 4. 字段设计

### 4.1 组织与权限

**sys_department 部门**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| parent_id | BIGINT | 否 | 父部门 ID，根为 0 |
| name | VARCHAR(64) | 否 | 部门名称 |
| code | VARCHAR(64) | 否 | 唯一编码，如 `RD` |
| path | VARCHAR(255) | 否 | 物化路径，如 `/1/5/9/`，用于子树查询 |
| depth | TINYINT | 否 | 层级，根为 1 |
| sort | INT | 否 | 排序 |
| leader_user_id | BIGINT | 是 | 负责人 |
| status | TINYINT | 否 | 1 启用 0 停用 |
| deleted / created_at / updated_at | — | — | 通用字段 |

**sys_user 用户**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| username | VARCHAR(64) | 否 | 登录名，唯一 |
| password_hash | VARCHAR(100) | 否 | BCrypt 哈希，禁止明文 |
| real_name | VARCHAR(64) | 否 | 姓名 |
| email | VARCHAR(128) | 是 | 唯一；为空存 NULL |
| phone | VARCHAR(32) | 是 | 手机号 |
| avatar_url | VARCHAR(255) | 是 | 头像地址 |
| department_id | BIGINT | 是 | 所属部门 |
| job_title | VARCHAR(64) | 是 | 职位 |
| status | TINYINT | 否 | 1 启用 0 禁用 |
| last_login_at | DATETIME | 是 | 最近登录 |
| deleted / created_at / updated_at | — | — | 通用字段 |

**sys_role 角色**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| code | VARCHAR(64) | 否 | 唯一编码，如 `ENGINEER` |
| name | VARCHAR(64) | 否 | 角色名 |
| description | VARCHAR(255) | 是 | 描述 |
| data_scope | VARCHAR(16) | 否 | `ALL` / `DEPT` / `SELF` |
| builtin | TINYINT | 否 | 1 内置角色，不可删除 |
| sort | INT | 否 | 排序 |
| status | TINYINT | 否 | 1 启用 0 停用 |
| deleted / created_at / updated_at | — | — | 通用字段 |

**sys_permission 权限**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| parent_id | BIGINT | 否 | 父节点，根为 0 |
| code | VARCHAR(128) | 否 | 权限码，唯一，如 `ticket:assign` |
| name | VARCHAR(64) | 否 | 显示名 |
| type | VARCHAR(16) | 否 | `MENU` / `BUTTON` / `API` |
| module | VARCHAR(32) | 否 | 所属模块，如 `ticket` |
| route_path | VARCHAR(128) | 是 | 前端路由路径（菜单类） |
| component | VARCHAR(128) | 是 | 前端组件标识（菜单类） |
| icon | VARCHAR(64) | 是 | 图标名 |
| sort | INT | 否 | 排序 |
| status | TINYINT | 否 | 1 启用 0 停用 |
| deleted / created_at / updated_at | — | — | 通用字段 |

**sys_user_role / sys_role_permission**

| 表 | 字段 | 说明 |
| --- | --- | --- |
| `sys_user_role` | id、user_id、role_id、created_at | 唯一 `(user_id, role_id)` |
| `sys_role_permission` | id、role_id、permission_id、created_at | 唯一 `(role_id, permission_id)` |

关联表保留自增 `id` 作为主键以统一约定，同时用唯一索引防重复。

### 4.2 工单

**sys_ticket 工单**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| ticket_no | VARCHAR(32) | 否 | 业务编号，唯一，如 `INC-202612-0001` |
| title | VARCHAR(200) | 否 | 标题 |
| description | TEXT | 否 | 问题描述（纯文本） |
| type | VARCHAR(24) | 否 | `INCIDENT` / `ACCESS_REQUEST` / `SERVICE_REQUEST` |
| priority | VARCHAR(16) | 否 | `LOW` / `MEDIUM` / `HIGH` / `URGENT` |
| status | VARCHAR(24) | 否 | 8 个状态，见状态机 |
| source | VARCHAR(24) | 否 | `WEB` / `ASSISTANT` / `API` |
| issue_category | VARCHAR(64) | 是 | 问题分类标签（AI 建议、人工确认） |
| applicant_id | BIGINT | 否 | 申请人 |
| department_id | BIGINT | 是 | 申请人部门快照 |
| assignee_id | BIGINT | 是 | 当前处理人，可空 |
| first_response_at | DATETIME | 是 | 首次受理时间 |
| first_response_due_at | DATETIME | 是 | 首次响应截止 |
| resolved_at | DATETIME | 是 | 提交解决时间 |
| confirmed_at | DATETIME | 是 | 用户确认时间 |
| closed_at | DATETIME | 是 | 关闭时间 |
| resolve_due_at | DATETIME | 是 | 解决截止 |
| sla_breached | TINYINT | 否 | 是否已超时（只置位） |
| reopen_count | INT | 否 | 重开次数 |
| version | INT | 否 | 乐观锁版本 |
| deleted / created_at / updated_at | — | — | 通用字段（工单不实际删除） |

**sys_ticket_comment 评论**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| ticket_id | BIGINT | 否 | 工单 |
| user_id | BIGINT | 否 | 评论人 |
| content | TEXT | 否 | 内容 |
| type | VARCHAR(24) | 否 | `COMMENT` / `SOLUTION` / `REJECT_REASON` / `SYSTEM` |
| internal | TINYINT | 否 | 1 仅工程师与管理员可见 |
| deleted / created_at / updated_at | — | — | 通用字段 |

**sys_ticket_history 历史（只追加）**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| ticket_id | BIGINT | 否 | 工单 |
| action | VARCHAR(32) | 否 | 动作编码，如 `CREATE`、`ASSIGN`、`RESOLVE`、`REOPEN` |
| from_status | VARCHAR(24) | 是 | 原状态 |
| to_status | VARCHAR(24) | 是 | 新状态 |
| operator_id | BIGINT | 是 | 操作人；系统操作为空 |
| operator_type | VARCHAR(16) | 否 | `USER` / `SYSTEM` / `AI` |
| operator_name | VARCHAR(64) | 是 | 操作人名称快照 |
| from_assignee_id | BIGINT | 是 | 原处理人（分派事件） |
| to_assignee_id | BIGINT | 是 | 新处理人（分派事件） |
| remark | VARCHAR(500) | 是 | 备注/原因摘要 |
| created_at | DATETIME | 否 | 发生时间 |

**sys_ticket_attachment 附件**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| ticket_id | BIGINT | 否 | 工单 |
| uploader_id | BIGINT | 否 | 上传人 |
| original_name | VARCHAR(255) | 否 | 原文件名（仅展示） |
| stored_name | VARCHAR(128) | 否 | 服务端生成文件名 |
| storage_path | VARCHAR(500) | 否 | 相对存储路径 |
| content_type | VARCHAR(128) | 否 | MIME |
| file_size | BIGINT | 否 | 字节 |
| sha256 | CHAR(64) | 是 | 文件哈希 |
| deleted / created_at / updated_at | — | — | 通用字段 |

**sys_sla_policy SLA 策略**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| priority | VARCHAR(16) | 否 | 唯一，对应工单优先级 |
| first_response_minutes | INT | 否 | 首次响应时限（分钟） |
| resolve_minutes | INT | 否 | 解决时限（分钟） |
| enabled | TINYINT | 否 | 是否启用 |
| description | VARCHAR(255) | 是 | 说明 |
| created_at / updated_at | — | — | 通用字段 |

### 4.3 知识库

**kb_category 分类**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| parent_id | BIGINT | 否 | 父分类，根为 0 |
| name | VARCHAR(64) | 否 | 名称 |
| code | VARCHAR(64) | 否 | 唯一编码 |
| sort | INT | 否 | 排序 |
| status | TINYINT | 否 | 1 启用 0 停用 |
| deleted / created_at / updated_at | — | — | 通用字段 |

**kb_document 文档**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| category_id | BIGINT | 是 | 分类 |
| title | VARCHAR(200) | 否 | 展示标题 |
| original_name | VARCHAR(255) | 否 | 原始文件名 |
| stored_name | VARCHAR(128) | 否 | 服务端文件名 |
| storage_path | VARCHAR(500) | 否 | 相对路径 |
| content_type | VARCHAR(128) | 否 | MIME |
| doc_type | VARCHAR(16) | 否 | `PDF` / `DOCX` / `TXT` / `MD` |
| file_size | BIGINT | 否 | 字节 |
| file_hash | CHAR(64) | 是 | SHA-256 |
| parse_status | VARCHAR(16) | 否 | `UPLOADED` / `PARSING` / `PARSED` / `FAILED` |
| chunk_count | INT | 否 | 切片数量 |
| enabled | TINYINT | 否 | 1 启用 0 停用 |
| version | INT | 否 | 索引版本，重新解析递增 |
| uploaded_by | BIGINT | 否 | 上传人 |
| parsed_at | DATETIME | 是 | 解析完成时间 |
| parse_error | VARCHAR(500) | 是 | 失败摘要（不含正文） |
| deleted / created_at / updated_at | — | — | 通用字段 |

Qdrant payload 建议字段：`documentId`、`version`、`categoryId`、`enabled`、`chunkIndex`、`title`、`content`。

### 4.4 AI 与 Agent

**ai_conversation 会话**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| user_id | BIGINT | 否 | 所属用户 |
| title | VARCHAR(200) | 是 | 标题，可由首条消息生成 |
| mode | VARCHAR(24) | 否 | `AUTO` / `KNOWLEDGE_QA` / `TICKET_ASSIST` |
| message_count | INT | 否 | 消息数 |
| last_message_at | DATETIME | 是 | 最近消息时间 |
| deleted / created_at / updated_at | — | — | 通用字段 |

**ai_message 消息（只追加）**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| conversation_id | BIGINT | 否 | 会话 |
| role | VARCHAR(16) | 否 | `USER` / `ASSISTANT` / `SYSTEM` / `TOOL` |
| content | MEDIUMTEXT | 否 | 内容（纯文本/Markdown 源文） |
| citations | JSON | 是 | 引用列表 |
| tool_calls | JSON | 是 | 工具调用记录（不展示给普通用户） |
| model_name | VARCHAR(64) | 是 | 模型标识 |
| prompt_tokens | INT | 是 | 输入 token |
| completion_tokens | INT | 是 | 输出 token |
| latency_ms | INT | 是 | 耗时 |
| trace_id | VARCHAR(64) | 是 | 链路 ID |
| created_at | DATETIME | 否 | 创建时间 |

**ai_task 异步任务**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| task_no | VARCHAR(40) | 否 | 业务编号，唯一 |
| type | VARCHAR(32) | 否 | `DOC_INDEX` / `TICKET_TRIAGE` / `AGENT_RUN` |
| biz_type | VARCHAR(32) | 是 | 业务类型 |
| biz_id | BIGINT | 是 | 业务 ID |
| status | VARCHAR(16) | 否 | `PENDING` / `RUNNING` / `SUCCESS` / `FAILED` / `CANCELED` |
| request_payload | JSON | 是 | 请求摘要（脱敏） |
| result_payload | JSON | 是 | 结果摘要 |
| error_message | VARCHAR(1000) | 是 | 错误摘要 |
| model_name | VARCHAR(64) | 是 | 模型 |
| prompt_tokens / completion_tokens | INT | 是 | token 用量 |
| latency_ms | INT | 是 | 耗时 |
| retry_count | INT | 否 | 重试次数 |
| started_at / finished_at | DATETIME | 是 | 执行时间 |
| created_at / updated_at | — | — | 通用字段 |

**ai_suggestion 建议**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| ticket_id | BIGINT | 否 | 工单 |
| task_id | BIGINT | 是 | 产出该建议的任务 |
| type | VARCHAR(24) | 否 | `CLASSIFY` / `PRIORITY` / `DIAGNOSIS` / `REPLY` |
| content | JSON | 否 | 建议内容（结构化） |
| confidence | DECIMAL(4,3) | 是 | 0–1 |
| adopted | TINYINT | 否 | 是否被采纳 |
| adopted_by | BIGINT | 是 | 采纳人 |
| adopted_at | DATETIME | 是 | 采纳时间 |
| created_at / updated_at | — | — | 通用字段 |

**agent_workflow 工作流定义**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| code | VARCHAR(64) | 否 | 唯一编码，如 `it_triage` |
| name | VARCHAR(128) | 否 | 名称 |
| description | VARCHAR(500) | 是 | 描述 |
| version | INT | 否 | 版本号 |
| graph_spec | JSON | 是 | 图结构描述（节点/边/提示词引用） |
| status | VARCHAR(16) | 否 | `DRAFT` / `PUBLISHED` / `DISABLED` |
| timeout_seconds | INT | 否 | 整体超时 |
| max_retries | INT | 否 | 节点失败重试上限 |
| created_by | BIGINT | 是 | 创建人 |
| deleted / created_at / updated_at | — | — | 通用字段 |

**agent_workflow_run 运行实例**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| run_no | VARCHAR(40) | 否 | 唯一运行编号 |
| workflow_id | BIGINT | 否 | 工作流 |
| workflow_version | INT | 否 | 运行时版本快照 |
| trigger_type | VARCHAR(24) | 否 | `USER` / `TICKET` / `MQ` / `API` |
| trigger_user_id | BIGINT | 是 | 触发人 |
| biz_type / biz_id | VARCHAR(32) / BIGINT | 是 | 关联业务（如工单） |
| input_payload | JSON | 是 | 输入 |
| output_payload | JSON | 是 | 输出 |
| status | VARCHAR(16) | 否 | `PENDING` / `RUNNING` / `SUCCESS` / `FAILED` / `TIMEOUT` / `CANCELED` |
| current_node | VARCHAR(64) | 是 | 当前节点 |
| error_message | VARCHAR(1000) | 是 | 错误摘要 |
| trace_id | VARCHAR(64) | 是 | 链路 ID |
| started_at / finished_at | DATETIME | 是 | 时间 |
| duration_ms | INT | 是 | 耗时 |
| created_at / updated_at | — | — | 通用字段 |

**agent_workflow_run_step 节点记录（只追加）**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| run_id | BIGINT | 否 | 运行实例 |
| node_name | VARCHAR(64) | 否 | 节点名 |
| node_type | VARCHAR(32) | 否 | `LLM` / `RETRIEVAL` / `TOOL` / `BRANCH` / `START` / `END` |
| seq | INT | 否 | 顺序 |
| status | VARCHAR(16) | 否 | `RUNNING` / `SUCCESS` / `FAILED` / `SKIPPED` |
| input_payload / output_payload | JSON | 是 | 输入输出摘要 |
| error_message | VARCHAR(1000) | 是 | 错误 |
| token_usage | INT | 是 | token 用量 |
| started_at / finished_at | DATETIME | 是 | 时间 |
| duration_ms | INT | 是 | 耗时 |
| created_at | DATETIME | 否 | 创建时间 |

### 4.5 通知、配置、审计、消息

**sys_notification 通知**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| recipient_id | BIGINT | 否 | 接收人 |
| type | VARCHAR(32) | 否 | 通知类型编码 |
| title | VARCHAR(200) | 否 | 标题 |
| content | VARCHAR(1000) | 是 | 内容 |
| biz_type | VARCHAR(32) | 是 | 业务类型 |
| biz_id | BIGINT | 是 | 业务 ID |
| read_flag | TINYINT | 否 | 0 未读 1 已读 |
| read_at | DATETIME | 是 | 阅读时间 |
| deleted / created_at / updated_at | — | — | 通用字段 |

**sys_config 配置**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| config_key | VARCHAR(128) | 否 | 唯一键，如 `ai.auto_triage.enabled` |
| config_value | TEXT | 是 | 值（字符串，按 `value_type` 解析） |
| value_type | VARCHAR(16) | 否 | `STRING` / `NUMBER` / `BOOLEAN` / `JSON` |
| description | VARCHAR(255) | 是 | 说明 |
| updated_by | BIGINT | 是 | 修改人 |
| created_at / updated_at | — | — | 通用字段 |

**sys_audit_log 审计（只追加）**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| operator_id | BIGINT | 是 | 操作人 |
| operator_name | VARCHAR(64) | 是 | 操作人快照 |
| action | VARCHAR(64) | 否 | 动作，如 `LOGIN`、`TICKET_ASSIGN`、`ROLE_UPDATE` |
| resource_type | VARCHAR(32) | 是 | 资源类型 |
| resource_id | VARCHAR(64) | 是 | 资源 ID |
| http_method / request_path | VARCHAR(8) / VARCHAR(255) | 是 | 请求信息 |
| ip | VARCHAR(45) | 是 | 客户端 IP |
| user_agent | VARCHAR(255) | 是 | UA |
| detail | JSON | 是 | 变更摘要（脱敏） |
| success | TINYINT | 否 | 是否成功 |
| error_message | VARCHAR(500) | 是 | 失败原因 |
| trace_id | VARCHAR(64) | 是 | 链路 ID |
| created_at | DATETIME | 否 | 时间 |

**sys_mq_consume_log 消费幂等**

| 字段 | 类型 | 空 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | 否 | 主键 |
| message_id | VARCHAR(64) | 否 | 消息 ID |
| consumer_group | VARCHAR(64) | 否 | 消费者组 |
| event_type | VARCHAR(64) | 是 | 事件类型 |
| status | VARCHAR(16) | 否 | `PROCESSING` / `SUCCESS` / `FAILED` / `DEAD` |
| retry_count | INT | 否 | 重试次数 |
| error_message | VARCHAR(1000) | 是 | 错误 |
| created_at / updated_at | — | — | 通用字段 |

## 5. 索引与唯一约束

### 5.1 唯一约束

| 表 | 唯一键 | 目的 |
| --- | --- | --- |
| `sys_user` | `uk_user_username(username)` | 登录名唯一 |
| `sys_user` | `uk_user_email(email)` | 邮箱唯一（NULL 不冲突） |
| `sys_department` | `uk_dept_code(code)` | 部门编码唯一 |
| `sys_role` | `uk_role_code(code)` | 角色编码唯一 |
| `sys_permission` | `uk_perm_code(code)` | 权限码唯一 |
| `sys_user_role` | `uk_user_role(user_id, role_id)` | 防重复授权 |
| `sys_role_permission` | `uk_role_perm(role_id, permission_id)` | 防重复授权 |
| `sys_ticket` | `uk_ticket_no(ticket_no)` | 业务编号唯一 |
| `sys_sla_policy` | `uk_sla_priority(priority)` | 一个优先级一条策略 |
| `kb_category` | `uk_kb_category_code(code)` | 分类编码唯一 |
| `ai_task` | `uk_ai_task_no(task_no)` | 任务编号唯一 |
| `agent_workflow` | `uk_workflow_code(code)` | 工作流编码唯一 |
| `agent_workflow_run` | `uk_workflow_run_no(run_no)` | 运行编号唯一 |
| `sys_config` | `uk_config_key(config_key)` | 配置键唯一 |
| `sys_mq_consume_log` | `uk_mq_message(message_id, consumer_group)` | 消费幂等 |

软删除与唯一约束：`username`、`code`、`ticket_no` 等自然键在软删除后仍占用，**不允许复用**，避免历史审计与工单引用产生歧义。这是有意设计，不是遗漏。

### 5.2 普通索引

| 表 | 索引 | 用途 |
| --- | --- | --- |
| `sys_user` | `idx_user_dept_status(department_id, status)` | 按部门列成员 |
| `sys_department` | `idx_dept_parent(parent_id)`、`idx_dept_path(path)` | 部门树与子树查询 |
| `sys_permission` | `idx_perm_parent(parent_id)`、`idx_perm_module(module)` | 权限树 |
| `sys_user_role` | `idx_user_role_role(role_id)` | 按角色反查用户 |
| `sys_role_permission` | `idx_role_perm_permission(permission_id)` | 按权限反查角色 |
| `sys_ticket` | `idx_ticket_applicant(applicant_id, status, created_at)` | 我的工单 |
| `sys_ticket` | `idx_ticket_assignee(assignee_id, status, created_at)` | 我处理的工单 |
| `sys_ticket` | `idx_ticket_status_created(status, created_at)` | 状态列表、工作台 |
| `sys_ticket` | `idx_ticket_dept_created(department_id, created_at)` | 部门统计 |
| `sys_ticket` | `idx_ticket_due(status, resolve_due_at)` | SLA 扫描 |
| `sys_ticket_comment` | `idx_comment_ticket(ticket_id, created_at)` | 详情评论 |
| `sys_ticket_history` | `idx_history_ticket(ticket_id, id)` | 时间线 |
| `sys_ticket_history` | `idx_history_operator(operator_id, created_at)` | 操作审计 |
| `sys_ticket_attachment` | `idx_attachment_ticket(ticket_id)` | 附件列表 |
| `kb_document` | `idx_kb_doc_category(category_id, enabled, parse_status)` | 分类列表 |
| `kb_document` | `idx_kb_doc_hash(file_hash)` | 重复文件排查 |
| `ai_conversation` | `idx_conversation_user(user_id, updated_at)` | 会话列表 |
| `ai_message` | `idx_message_conversation(conversation_id, id)` | 消息分页 |
| `ai_task` | `idx_task_biz(biz_type, biz_id)` | 按业务查任务 |
| `ai_task` | `idx_task_status(status, created_at)` | 任务队列监控 |
| `ai_suggestion` | `idx_suggestion_ticket(ticket_id, created_at)` | 工单建议 |
| `ai_suggestion` | `idx_suggestion_adopted(adopted, created_at)` | 采纳率统计 |
| `agent_workflow_run` | `idx_run_workflow(workflow_id, created_at)`、`idx_run_status(status, created_at)`、`idx_run_biz(biz_type, biz_id)` | 运行记录 |
| `agent_workflow_run_step` | `idx_step_run(run_id, seq)` | 节点时间线 |
| `sys_notification` | `idx_notification_recipient(recipient_id, read_flag, created_at)` | 未读与列表 |
| `sys_audit_log` | `idx_audit_operator(operator_id, created_at)`、`idx_audit_resource(resource_type, resource_id)`、`idx_audit_created(created_at)` | 审计查询 |
| `sys_mq_consume_log` | `idx_mq_status(status, created_at)` | 失败重放 |

不为低选择性、低频字段单独建索引；`description`、`content` 等大字段不建索引，首版不做全文检索（知识检索走 Qdrant）。

## 6. 关系与一致性

| 关系 | 约束方式 | 删除行为 |
| --- | --- | --- |
| 部门 → 用户 | 逻辑外键 | 有在职用户时禁止删除部门 |
| 用户 → 角色 | `sys_user_role` | 删除用户时清理关联，历史保留 |
| 角色 → 权限 | `sys_role_permission` | 删除角色时清理关联 |
| 用户 → 工单（申请/处理） | 逻辑外键 | 工单不删除；用户软删除后仍可展示名称快照 |
| 工单 → 评论/历史/附件 | 逻辑外键 | 随工单保留 |
| 分类 → 文档 | 逻辑外键 | 有文档时禁止删除分类 |
| 工单 → AI 建议 | 逻辑外键 | 随工单保留 |
| 工作流 → 运行 → 步骤 | 逻辑外键 | 保留 |
| AI 任务 → 建议 | 逻辑外键（可空） | 保留 |

跨表一致性由 Service 事务保证；统计查询允许跨表 JOIN，但不允许在统计模块写业务表。

## 7. 编号生成

| 编号 | 格式 | 生成方式 |
| --- | --- | --- |
| 工单号 | `INC/REQ/SRV-yyyyMM-0001` | Redis 自增 + 数据库唯一约束兜底 |
| AI 任务号 | `TASK-yyyyMMdd-000001` | Redis 自增 |
| 工作流运行号 | `RUN-yyyyMMdd-000001` | Redis 自增 |
| 数据库主键 | 自增 BIGINT | MySQL |

Redis 不可用时的降级：直接查库取当月最大序号 + 1，依赖唯一约束重试。降级路径仅用于本地与异常场景，需记录告警日志。

## 8. 已知限制

1. 首版不建物理外键，跨表引用完整性依赖应用层；需要集成测试覆盖。
2. SLA 不暂停、不剔除节假日，统计结果按自然时间计算。
3. 工单全文搜索未实现，列表仅按编号/标题前缀与结构化条件筛选。
4. 逻辑删除的自然键不可复用。
5. DDL 尚未在真实 MySQL 8 实例执行验证（本机 Docker 守护进程未启动），Phase 2 启动容器后执行并回归。
