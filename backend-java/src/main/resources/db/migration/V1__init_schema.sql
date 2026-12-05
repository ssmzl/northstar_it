-- =============================================================
-- Northstar IT｜企业 IT 智能服务台
-- Flyway V1：初始化表结构（MySQL 8.4，Phase 2 起由 Flyway 在应用启动时执行）
-- 注意：本脚本一经在任一环境执行即不可修改，后续结构变更请新增 V2__xxx.sql
-- 约定：
--   1. 主键 BIGINT 自增；表名/字段名 snake_case
--   2. 时间字段 DATETIME，连接时区固定 +08:00
--   3. 逻辑删除 deleted TINYINT（0 未删除 / 1 已删除）
--   4. 仅使用逻辑外键，不创建物理 FOREIGN KEY 约束
--   5. 枚举使用 VARCHAR 编码，便于扩展
-- =============================================================

SET NAMES utf8mb4;

-- -------------------------------------------------------------
-- 1. 组织与权限
-- -------------------------------------------------------------

CREATE TABLE sys_department (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    parent_id      BIGINT       NOT NULL DEFAULT 0 COMMENT '父部门ID，根为0',
    name           VARCHAR(64)  NOT NULL COMMENT '部门名称',
    code           VARCHAR(64)  NOT NULL COMMENT '部门编码',
    path           VARCHAR(255) NOT NULL DEFAULT '' COMMENT '物化路径，如 /1/5/9/',
    depth          TINYINT      NOT NULL DEFAULT 1 COMMENT '层级，根为1',
    sort           INT          NOT NULL DEFAULT 0 COMMENT '排序',
    leader_user_id BIGINT       NULL COMMENT '负责人用户ID',
    status         TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
    deleted        TINYINT      NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_dept_code (code),
    KEY idx_dept_parent (parent_id),
    KEY idx_dept_path (path)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '部门';

CREATE TABLE sys_user (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    username      VARCHAR(64)  NOT NULL COMMENT '登录名',
    password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希',
    real_name     VARCHAR(64)  NOT NULL COMMENT '姓名',
    email         VARCHAR(128) NULL COMMENT '邮箱，为空存 NULL',
    phone         VARCHAR(32)  NULL COMMENT '手机号',
    avatar_url    VARCHAR(255) NULL COMMENT '头像地址',
    department_id BIGINT       NULL COMMENT '所属部门ID',
    job_title     VARCHAR(64)  NULL COMMENT '职位',
    status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0禁用',
    last_login_at DATETIME     NULL COMMENT '最近登录时间',
    deleted       TINYINT      NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_username (username),
    UNIQUE KEY uk_user_email (email),
    KEY idx_user_dept_status (department_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用户';

CREATE TABLE sys_role (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    code        VARCHAR(64)  NOT NULL COMMENT '角色编码',
    name        VARCHAR(64)  NOT NULL COMMENT '角色名称',
    description VARCHAR(255) NULL COMMENT '描述',
    data_scope  VARCHAR(16)  NOT NULL DEFAULT 'SELF' COMMENT '数据范围 ALL/DEPT/SELF',
    builtin     TINYINT      NOT NULL DEFAULT 0 COMMENT '1内置角色，不可删除',
    sort        INT          NOT NULL DEFAULT 0 COMMENT '排序',
    status      TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
    deleted     TINYINT      NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_role_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '角色';

CREATE TABLE sys_permission (
    id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    parent_id  BIGINT       NOT NULL DEFAULT 0 COMMENT '父节点ID，根为0',
    code       VARCHAR(128) NOT NULL COMMENT '权限码，如 ticket:assign',
    name       VARCHAR(64)  NOT NULL COMMENT '显示名称',
    type       VARCHAR(16)  NOT NULL COMMENT 'MENU/BUTTON/API',
    module     VARCHAR(32)  NOT NULL COMMENT '所属模块',
    route_path VARCHAR(128) NULL COMMENT '前端路由路径',
    component  VARCHAR(128) NULL COMMENT '前端组件标识',
    icon       VARCHAR(64)  NULL COMMENT '图标名',
    sort       INT          NOT NULL DEFAULT 0 COMMENT '排序',
    status     TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
    deleted    TINYINT      NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_perm_code (code),
    KEY idx_perm_parent (parent_id),
    KEY idx_perm_module (module)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '权限点';

CREATE TABLE sys_user_role (
    id         BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id    BIGINT   NOT NULL COMMENT '用户ID',
    role_id    BIGINT   NOT NULL COMMENT '角色ID',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_role (user_id, role_id),
    KEY idx_user_role_role (role_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用户角色关联';

CREATE TABLE sys_role_permission (
    id            BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    role_id       BIGINT   NOT NULL COMMENT '角色ID',
    permission_id BIGINT   NOT NULL COMMENT '权限ID',
    created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_role_perm (role_id, permission_id),
    KEY idx_role_perm_permission (permission_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '角色权限关联';

-- -------------------------------------------------------------
-- 2. 工单
-- -------------------------------------------------------------

CREATE TABLE sys_ticket (
    id                    BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    ticket_no             VARCHAR(32)  NOT NULL COMMENT '业务编号，如 INC-202612-0001',
    title                 VARCHAR(200) NOT NULL COMMENT '标题',
    description           TEXT         NOT NULL COMMENT '问题描述',
    type                  VARCHAR(24)  NOT NULL COMMENT 'INCIDENT/ACCESS_REQUEST/SERVICE_REQUEST',
    priority              VARCHAR(16)  NOT NULL DEFAULT 'MEDIUM' COMMENT 'LOW/MEDIUM/HIGH/URGENT',
    status                VARCHAR(24)  NOT NULL DEFAULT 'PENDING_ASSIGN' COMMENT '工单状态',
    source                VARCHAR(24)  NOT NULL DEFAULT 'WEB' COMMENT 'WEB/ASSISTANT/API',
    issue_category        VARCHAR(64)  NULL COMMENT '问题分类标签',
    applicant_id          BIGINT       NOT NULL COMMENT '申请人ID',
    department_id         BIGINT       NULL COMMENT '申请人部门快照',
    assignee_id           BIGINT       NULL COMMENT '当前处理人ID',
    first_response_at     DATETIME     NULL COMMENT '首次受理时间',
    first_response_due_at DATETIME     NULL COMMENT '首次响应截止时间',
    resolved_at           DATETIME     NULL COMMENT '提交解决时间',
    confirmed_at          DATETIME     NULL COMMENT '用户确认时间',
    closed_at             DATETIME     NULL COMMENT '关闭时间',
    resolve_due_at        DATETIME     NULL COMMENT '解决截止时间',
    sla_breached          TINYINT      NOT NULL DEFAULT 0 COMMENT '是否已超时 0否 1是',
    reopen_count          INT          NOT NULL DEFAULT 0 COMMENT '重新打开次数',
    version               INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    deleted               TINYINT      NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at            DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at            DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_ticket_no (ticket_no),
    KEY idx_ticket_applicant (applicant_id, status, created_at),
    KEY idx_ticket_assignee (assignee_id, status, created_at),
    KEY idx_ticket_status_created (status, created_at),
    KEY idx_ticket_dept_created (department_id, created_at),
    KEY idx_ticket_due (status, resolve_due_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '工单';

CREATE TABLE sys_ticket_comment (
    id         BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    ticket_id  BIGINT      NOT NULL COMMENT '工单ID',
    user_id    BIGINT      NOT NULL COMMENT '评论人ID',
    content    TEXT        NOT NULL COMMENT '内容',
    type       VARCHAR(24) NOT NULL DEFAULT 'COMMENT' COMMENT 'COMMENT/SOLUTION/REJECT_REASON/SYSTEM',
    internal   TINYINT     NOT NULL DEFAULT 0 COMMENT '1仅内部可见 0公开',
    deleted    TINYINT     NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_comment_ticket (ticket_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '工单评论';

CREATE TABLE sys_ticket_history (
    id               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    ticket_id        BIGINT       NOT NULL COMMENT '工单ID',
    action           VARCHAR(32)  NOT NULL COMMENT '动作编码',
    from_status      VARCHAR(24)  NULL COMMENT '原状态',
    to_status        VARCHAR(24)  NULL COMMENT '新状态',
    operator_id      BIGINT       NULL COMMENT '操作人ID',
    operator_type    VARCHAR(16)  NOT NULL COMMENT 'USER/SYSTEM/AI',
    operator_name    VARCHAR(64)  NULL COMMENT '操作人名称快照',
    from_assignee_id BIGINT       NULL COMMENT '原处理人ID',
    to_assignee_id   BIGINT       NULL COMMENT '新处理人ID',
    remark           VARCHAR(500) NULL COMMENT '备注或原因摘要',
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
    PRIMARY KEY (id),
    KEY idx_history_ticket (ticket_id, id),
    KEY idx_history_operator (operator_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '工单操作历史（只追加）';

CREATE TABLE sys_ticket_attachment (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    ticket_id     BIGINT       NOT NULL COMMENT '工单ID',
    uploader_id   BIGINT       NOT NULL COMMENT '上传人ID',
    original_name VARCHAR(255) NOT NULL COMMENT '原始文件名',
    stored_name   VARCHAR(128) NOT NULL COMMENT '服务端文件名',
    storage_path  VARCHAR(500) NOT NULL COMMENT '相对存储路径',
    content_type  VARCHAR(128) NOT NULL COMMENT 'MIME 类型',
    file_size     BIGINT       NOT NULL COMMENT '文件大小（字节）',
    sha256        CHAR(64)     NULL COMMENT '文件 SHA-256',
    deleted       TINYINT      NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_attachment_ticket (ticket_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '工单附件';

CREATE TABLE sys_sla_policy (
    id                     BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    priority               VARCHAR(16)  NOT NULL COMMENT '优先级',
    first_response_minutes INT          NOT NULL COMMENT '首次响应时限（分钟）',
    resolve_minutes        INT          NOT NULL COMMENT '解决时限（分钟）',
    enabled                TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用',
    description            VARCHAR(255) NULL COMMENT '说明',
    created_at             DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at             DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_sla_priority (priority)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'SLA 策略';

-- -------------------------------------------------------------
-- 3. 知识库
-- -------------------------------------------------------------

CREATE TABLE kb_category (
    id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    parent_id  BIGINT       NOT NULL DEFAULT 0 COMMENT '父分类ID，根为0',
    name       VARCHAR(64)  NOT NULL COMMENT '分类名称',
    code       VARCHAR(64)  NOT NULL COMMENT '分类编码',
    sort       INT          NOT NULL DEFAULT 0 COMMENT '排序',
    status     TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
    deleted    TINYINT      NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_kb_category_code (code),
    KEY idx_kb_category_parent (parent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '知识分类';

CREATE TABLE kb_document (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    category_id   BIGINT       NULL COMMENT '分类ID',
    title         VARCHAR(200) NOT NULL COMMENT '标题',
    original_name VARCHAR(255) NOT NULL COMMENT '原始文件名',
    stored_name   VARCHAR(128) NOT NULL COMMENT '服务端文件名',
    storage_path  VARCHAR(500) NOT NULL COMMENT '相对存储路径',
    content_type  VARCHAR(128) NOT NULL COMMENT 'MIME 类型',
    doc_type      VARCHAR(16)  NOT NULL COMMENT 'PDF/DOCX/TXT/MD',
    file_size     BIGINT       NOT NULL COMMENT '文件大小（字节）',
    file_hash     CHAR(64)     NULL COMMENT '文件 SHA-256',
    parse_status  VARCHAR(16)  NOT NULL DEFAULT 'UPLOADED' COMMENT 'UPLOADED/PARSING/PARSED/FAILED',
    chunk_count   INT          NOT NULL DEFAULT 0 COMMENT '切片数量',
    enabled       TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
    version       INT          NOT NULL DEFAULT 0 COMMENT '索引版本',
    uploaded_by   BIGINT       NOT NULL COMMENT '上传人ID',
    parsed_at     DATETIME     NULL COMMENT '解析完成时间',
    parse_error   VARCHAR(500) NULL COMMENT '解析失败摘要',
    deleted       TINYINT      NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_kb_doc_category (category_id, enabled, parse_status),
    KEY idx_kb_doc_hash (file_hash)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '知识文档';

-- -------------------------------------------------------------
-- 4. AI 与 Agent
-- -------------------------------------------------------------

CREATE TABLE ai_conversation (
    id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id         BIGINT       NOT NULL COMMENT '所属用户ID',
    title           VARCHAR(200) NULL COMMENT '会话标题',
    mode            VARCHAR(24)  NOT NULL DEFAULT 'AUTO' COMMENT 'AUTO/KNOWLEDGE_QA/TICKET_ASSIST',
    message_count   INT          NOT NULL DEFAULT 0 COMMENT '消息数量',
    last_message_at DATETIME     NULL COMMENT '最近消息时间',
    deleted         TINYINT      NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_conversation_user (user_id, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 会话';

CREATE TABLE ai_message (
    id                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    conversation_id   BIGINT       NOT NULL COMMENT '会话ID',
    role              VARCHAR(16)  NOT NULL COMMENT 'USER/ASSISTANT/SYSTEM/TOOL',
    content           MEDIUMTEXT   NOT NULL COMMENT '消息内容',
    citations         JSON         NULL COMMENT '引用来源列表',
    tool_calls        JSON         NULL COMMENT '工具调用记录',
    model_name        VARCHAR(64)  NULL COMMENT '模型标识',
    prompt_tokens     INT          NULL COMMENT '输入 token 数',
    completion_tokens INT          NULL COMMENT '输出 token 数',
    latency_ms        INT          NULL COMMENT '耗时（毫秒）',
    trace_id          VARCHAR(64)  NULL COMMENT '链路 ID',
    created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_message_conversation (conversation_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 消息（只追加）';

CREATE TABLE ai_task (
    id                BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_no           VARCHAR(40)   NOT NULL COMMENT '任务编号',
    type              VARCHAR(32)   NOT NULL COMMENT 'DOC_INDEX/TICKET_TRIAGE/AGENT_RUN',
    biz_type          VARCHAR(32)   NULL COMMENT '业务类型',
    biz_id            BIGINT        NULL COMMENT '业务ID',
    status            VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/SUCCESS/FAILED/CANCELED',
    request_payload   JSON          NULL COMMENT '请求摘要（脱敏）',
    result_payload    JSON          NULL COMMENT '结果摘要',
    error_message     VARCHAR(1000) NULL COMMENT '错误摘要',
    model_name        VARCHAR(64)   NULL COMMENT '模型标识',
    prompt_tokens     INT           NULL COMMENT '输入 token 数',
    completion_tokens INT           NULL COMMENT '输出 token 数',
    latency_ms        INT           NULL COMMENT '耗时（毫秒）',
    retry_count       INT           NOT NULL DEFAULT 0 COMMENT '重试次数',
    started_at        DATETIME      NULL COMMENT '开始时间',
    finished_at       DATETIME      NULL COMMENT '结束时间',
    created_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_task_no (task_no),
    KEY idx_task_biz (biz_type, biz_id),
    KEY idx_task_status (status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '异步 AI 任务';

CREATE TABLE ai_suggestion (
    id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    ticket_id  BIGINT       NOT NULL COMMENT '工单ID',
    task_id    BIGINT       NULL COMMENT '产出任务ID',
    type       VARCHAR(24)  NOT NULL COMMENT 'CLASSIFY/PRIORITY/DIAGNOSIS/REPLY',
    content    JSON         NOT NULL COMMENT '建议内容',
    confidence DECIMAL(4,3) NULL COMMENT '置信度 0-1',
    adopted    TINYINT      NOT NULL DEFAULT 0 COMMENT '是否采纳 0否 1是',
    adopted_by BIGINT       NULL COMMENT '采纳人ID',
    adopted_at DATETIME     NULL COMMENT '采纳时间',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_suggestion_ticket (ticket_id, created_at),
    KEY idx_suggestion_adopted (adopted, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 建议';

CREATE TABLE agent_workflow (
    id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    code            VARCHAR(64)  NOT NULL COMMENT '工作流编码',
    name            VARCHAR(128) NOT NULL COMMENT '名称',
    description     VARCHAR(500) NULL COMMENT '描述',
    version         INT          NOT NULL DEFAULT 1 COMMENT '版本号',
    graph_spec      JSON         NULL COMMENT '图结构描述',
    status          VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/DISABLED',
    timeout_seconds INT          NOT NULL DEFAULT 120 COMMENT '整体超时（秒）',
    max_retries     INT          NOT NULL DEFAULT 2 COMMENT '节点失败重试上限',
    created_by      BIGINT       NULL COMMENT '创建人ID',
    deleted         TINYINT      NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_workflow_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Agent 工作流定义';

CREATE TABLE agent_workflow_run (
    id               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    run_no           VARCHAR(40)   NOT NULL COMMENT '运行编号',
    workflow_id      BIGINT        NOT NULL COMMENT '工作流ID',
    workflow_version INT           NOT NULL COMMENT '运行时版本快照',
    trigger_type     VARCHAR(24)   NOT NULL COMMENT 'USER/TICKET/MQ/API',
    trigger_user_id  BIGINT        NULL COMMENT '触发人ID',
    biz_type         VARCHAR(32)   NULL COMMENT '业务类型',
    biz_id           BIGINT        NULL COMMENT '业务ID',
    input_payload    JSON          NULL COMMENT '输入',
    output_payload   JSON          NULL COMMENT '输出',
    status           VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/SUCCESS/FAILED/TIMEOUT/CANCELED',
    current_node     VARCHAR(64)   NULL COMMENT '当前节点',
    error_message    VARCHAR(1000) NULL COMMENT '错误摘要',
    trace_id         VARCHAR(64)   NULL COMMENT '链路 ID',
    started_at       DATETIME      NULL COMMENT '开始时间',
    finished_at      DATETIME      NULL COMMENT '结束时间',
    duration_ms      INT           NULL COMMENT '耗时（毫秒）',
    created_at       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_workflow_run_no (run_no),
    KEY idx_run_workflow (workflow_id, created_at),
    KEY idx_run_status (status, created_at),
    KEY idx_run_biz (biz_type, biz_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Agent 工作流运行实例';

CREATE TABLE agent_workflow_run_step (
    id             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    run_id         BIGINT        NOT NULL COMMENT '运行实例ID',
    node_name      VARCHAR(64)   NOT NULL COMMENT '节点名',
    node_type      VARCHAR(32)   NOT NULL COMMENT 'LLM/RETRIEVAL/TOOL/BRANCH/START/END',
    seq            INT           NOT NULL COMMENT '执行顺序',
    status         VARCHAR(16)   NOT NULL COMMENT 'RUNNING/SUCCESS/FAILED/SKIPPED',
    input_payload  JSON          NULL COMMENT '输入摘要',
    output_payload JSON          NULL COMMENT '输出摘要',
    error_message  VARCHAR(1000) NULL COMMENT '错误摘要',
    token_usage    INT           NULL COMMENT 'token 用量',
    started_at     DATETIME      NULL COMMENT '开始时间',
    finished_at    DATETIME      NULL COMMENT '结束时间',
    duration_ms    INT           NULL COMMENT '耗时（毫秒）',
    created_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_step_run (run_id, seq)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Agent 工作流节点记录（只追加）';

-- -------------------------------------------------------------
-- 5. 通知、配置、审计、消息幂等
-- -------------------------------------------------------------

CREATE TABLE sys_notification (
    id           BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    recipient_id BIGINT        NOT NULL COMMENT '接收人ID',
    type         VARCHAR(32)   NOT NULL COMMENT '通知类型',
    title        VARCHAR(200)  NOT NULL COMMENT '标题',
    content      VARCHAR(1000) NULL COMMENT '内容',
    biz_type     VARCHAR(32)   NULL COMMENT '业务类型',
    biz_id       BIGINT        NULL COMMENT '业务ID',
    read_flag    TINYINT       NOT NULL DEFAULT 0 COMMENT '0未读 1已读',
    read_at      DATETIME      NULL COMMENT '阅读时间',
    deleted      TINYINT       NOT NULL DEFAULT 0 COMMENT '0未删除 1已删除',
    created_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_notification_recipient (recipient_id, read_flag, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '站内通知';

CREATE TABLE sys_config (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    config_key   VARCHAR(128) NOT NULL COMMENT '配置键',
    config_value TEXT         NULL COMMENT '配置值',
    value_type   VARCHAR(16)  NOT NULL DEFAULT 'STRING' COMMENT 'STRING/NUMBER/BOOLEAN/JSON',
    description  VARCHAR(255) NULL COMMENT '说明',
    updated_by   BIGINT       NULL COMMENT '修改人ID',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_config_key (config_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '系统配置';

CREATE TABLE sys_audit_log (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    operator_id   BIGINT       NULL COMMENT '操作人ID',
    operator_name VARCHAR(64)  NULL COMMENT '操作人名称快照',
    action        VARCHAR(64)  NOT NULL COMMENT '动作编码',
    resource_type VARCHAR(32)  NULL COMMENT '资源类型',
    resource_id   VARCHAR(64)  NULL COMMENT '资源ID',
    http_method   VARCHAR(8)   NULL COMMENT 'HTTP 方法',
    request_path  VARCHAR(255) NULL COMMENT '请求路径',
    ip            VARCHAR(45)  NULL COMMENT '客户端 IP',
    user_agent    VARCHAR(255) NULL COMMENT 'User-Agent',
    detail        JSON         NULL COMMENT '变更摘要（脱敏）',
    success       TINYINT      NOT NULL DEFAULT 1 COMMENT '是否成功',
    error_message VARCHAR(500) NULL COMMENT '失败原因',
    trace_id      VARCHAR(64)  NULL COMMENT '链路 ID',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_audit_operator (operator_id, created_at),
    KEY idx_audit_resource (resource_type, resource_id),
    KEY idx_audit_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '审计日志（只追加）';

CREATE TABLE sys_mq_consume_log (
    id             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    message_id     VARCHAR(64)   NOT NULL COMMENT '消息ID',
    consumer_group VARCHAR(64)   NOT NULL COMMENT '消费者组',
    event_type     VARCHAR(64)   NULL COMMENT '事件类型',
    status         VARCHAR(16)   NOT NULL DEFAULT 'PROCESSING' COMMENT 'PROCESSING/SUCCESS/FAILED/DEAD',
    retry_count    INT           NOT NULL DEFAULT 0 COMMENT '重试次数',
    error_message  VARCHAR(1000) NULL COMMENT '错误摘要',
    created_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_mq_message (message_id, consumer_group),
    KEY idx_mq_status (status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'MQ 消费幂等记录';
