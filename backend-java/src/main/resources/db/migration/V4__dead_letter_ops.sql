-- =============================================================
-- Northstar IT
-- Flyway V4：死信消息留存与 MQ 管理权限
-- 说明：
--   1. 死信原来只写应用日志，重启后无法追溯，这里保存原始消息体与路由键，支持管理端重放。
--   2. payload 保存原始 JSON 报文；routing_key 保存 RepublishMessageRecoverer 透传的原始路由键。
-- =============================================================

SET NAMES utf8mb4;

CREATE TABLE sys_dead_letter_message (
    id                BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    message_id        VARCHAR(64)   NULL COMMENT '事件 messageId，用于关联 sys_mq_consume_log',
    event_type        VARCHAR(64)   NULL COMMENT '事件类型，如 ticket.created',
    original_exchange VARCHAR(128)  NULL COMMENT '原始交换机',
    routing_key       VARCHAR(128)  NULL COMMENT '原始路由键，重放时使用',
    payload           LONGTEXT      NOT NULL COMMENT '原始消息体（JSON）',
    exception_message VARCHAR(1000) NULL COMMENT '消费失败原因',
    status            VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING已暂存/REPLAYED已重放/IGNORED已忽略/FAILED重放失败',
    replay_count      INT           NOT NULL DEFAULT 0 COMMENT '重放次数',
    replayed_at       DATETIME      NULL COMMENT '最近一次重放时间',
    replayed_by       BIGINT        NULL COMMENT '最近一次重放操作人',
    last_error        VARCHAR(500)  NULL COMMENT '最近一次重放失败原因',
    created_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '进入死信队列时间',
    updated_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_dead_status_created (status, created_at),
    KEY idx_dead_message (message_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '死信消息';

-- MQ 死信管理权限：仅系统管理员默认拥有，重放会重新触发下游消费，属于高风险操作
INSERT INTO sys_permission (id, parent_id, code, name, type, module, sort, status, deleted)
VALUES (43, 6, 'system:mq:manage', 'MQ 死信管理', 'API', 'system', 86, 1, 0);

INSERT INTO sys_role_permission (role_id, permission_id)
VALUES (1, 43);
