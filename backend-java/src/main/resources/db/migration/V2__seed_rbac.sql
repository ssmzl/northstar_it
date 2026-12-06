-- =============================================================
-- Northstar IT
-- Flyway V2：初始化权限点、内置角色、演示账号、SLA 策略与系统配置
-- 说明：
--   1. 演示账号仅用于本地开发与演示，密码统一为 Northstar@2026（BCrypt 存储），
--      生产环境必须删除或修改，禁止直接使用。
--   2. 使用显式主键，便于角色授权与用户角色关联，空库执行一次。
-- =============================================================

SET NAMES utf8mb4;

-- -------------------------------------------------------------
-- 1. 部门（两级示例，path 为物化路径）
-- -------------------------------------------------------------
INSERT INTO sys_department (id, parent_id, name, code, path, depth, sort, status, deleted)
VALUES (1, 0, '信息技术部', 'IT', '/1/', 1, 1, 1, 0),
       (2, 0, '研发中心', 'RND', '/2/', 1, 2, 1, 0),
       (3, 0, '财务部', 'FIN', '/3/', 1, 3, 1, 0),
       (4, 0, '人力资源部', 'HR', '/4/', 1, 4, 1, 0);

-- -------------------------------------------------------------
-- 2. 权限点（菜单根节点 + 权限码，与 docs/requirements.md 2.2 一致）
-- -------------------------------------------------------------
INSERT INTO sys_permission (id, parent_id, code, name, type, module, sort, status, deleted)
VALUES (1, 0, 'menu:ticket', '工单管理', 'MENU', 'ticket', 1, 1, 0),
       (2, 0, 'menu:knowledge', '知识库', 'MENU', 'knowledge', 2, 1, 0),
       (3, 0, 'menu:ai', 'AI 助手', 'MENU', 'ai', 3, 1, 0),
       (4, 0, 'menu:agent', 'Agent 工作流', 'MENU', 'agent', 4, 1, 0),
       (5, 0, 'menu:analytics', '服务分析', 'MENU', 'analytics', 5, 1, 0),
       (6, 0, 'menu:system', '系统管理', 'MENU', 'system', 6, 1, 0);

INSERT INTO sys_permission (id, parent_id, code, name, type, module, sort, status, deleted)
VALUES (7, 1, 'ticket:create', '创建工单', 'API', 'ticket', 10, 1, 0),
       (8, 1, 'ticket:read', '查看工单', 'API', 'ticket', 11, 1, 0),
       (9, 1, 'ticket:read:pool', '查看待分派池', 'API', 'ticket', 12, 1, 0),
       (10, 1, 'ticket:update', '编辑工单内容', 'API', 'ticket', 13, 1, 0),
       (11, 1, 'ticket:priority:update', '修改优先级与分类', 'API', 'ticket', 14, 1, 0),
       (12, 1, 'ticket:assign', '分派与改派', 'API', 'ticket', 15, 1, 0),
       (13, 1, 'ticket:accept', '领取与受理', 'API', 'ticket', 16, 1, 0),
       (14, 1, 'ticket:resolve', '提交解决方案', 'API', 'ticket', 17, 1, 0),
       (15, 1, 'ticket:confirm', '确认解决', 'API', 'ticket', 18, 1, 0),
       (16, 1, 'ticket:reject', '驳回工单', 'API', 'ticket', 19, 1, 0),
       (17, 1, 'ticket:close', '关闭工单', 'API', 'ticket', 20, 1, 0),
       (18, 1, 'ticket:reopen', '重新打开工单', 'API', 'ticket', 21, 1, 0),
       (19, 1, 'ticket:cancel', '撤销工单', 'API', 'ticket', 22, 1, 0),
       (20, 1, 'ticket:comment', '发表评论', 'API', 'ticket', 23, 1, 0),
       (21, 1, 'ticket:comment:internal', '内部评论', 'API', 'ticket', 24, 1, 0),
       (22, 1, 'ticket:attachment', '工单附件', 'API', 'ticket', 25, 1, 0),
       (23, 1, 'ticket:ai:analyze', '触发 AI 分析', 'API', 'ticket', 26, 1, 0),
       (24, 1, 'ticket:ai:adopt', '采纳 AI 建议', 'API', 'ticket', 27, 1, 0);

INSERT INTO sys_permission (id, parent_id, code, name, type, module, sort, status, deleted)
VALUES (25, 2, 'knowledge:read', '查看知识库', 'API', 'knowledge', 30, 1, 0),
       (26, 2, 'knowledge:document:manage', '维护知识文档', 'API', 'knowledge', 31, 1, 0),
       (27, 2, 'knowledge:category:manage', '维护知识分类', 'API', 'knowledge', 32, 1, 0),
       (28, 2, 'knowledge:search', '检索调试', 'API', 'knowledge', 33, 1, 0),
       (29, 3, 'ai:chat', '使用 AI 助手', 'API', 'ai', 40, 1, 0),
       (30, 3, 'ai:conversation:read', '查看本人会话', 'API', 'ai', 41, 1, 0),
       (31, 4, 'agent:workflow:read', '查看工作流与运行记录', 'API', 'agent', 50, 1, 0),
       (32, 4, 'agent:workflow:manage', '管理工作流', 'API', 'agent', 51, 1, 0),
       (33, 4, 'agent:run:execute', '触发工作流', 'API', 'agent', 52, 1, 0),
       (34, 6, 'notification:read', '查看站内通知', 'API', 'notification', 60, 1, 0),
       (35, 5, 'analytics:view', '查看服务分析', 'API', 'analytics', 70, 1, 0),
       (36, 5, 'analytics:export', '导出分析数据', 'API', 'analytics', 71, 1, 0),
       (37, 6, 'system:user:manage', '用户管理', 'API', 'system', 80, 1, 0),
       (38, 6, 'system:department:manage', '部门管理', 'API', 'system', 81, 1, 0),
       (39, 6, 'system:role:manage', '角色管理', 'API', 'system', 82, 1, 0),
       (40, 6, 'system:permission:read', '查看权限树', 'API', 'system', 83, 1, 0),
       (41, 6, 'system:config:manage', '系统配置', 'API', 'system', 84, 1, 0),
       (42, 6, 'system:audit:read', '查看审计日志', 'API', 'system', 85, 1, 0);

-- -------------------------------------------------------------
-- 3. 内置角色
-- -------------------------------------------------------------
INSERT INTO sys_role (id, code, name, description, data_scope, builtin, sort, status, deleted)
VALUES (1, 'ADMIN', '系统管理员', '管理组织、账号、权限、知识库与系统配置，可访问全局数据', 'ALL', 1, 1, 1, 0),
       (2, 'ENGINEER', 'IT 服务工程师', '受理、处理与关闭授权范围内的工单', 'SELF', 1, 2, 1, 0),
       (3, 'EMPLOYEE', '普通员工', '提交工单并跟踪本人问题处理进度', 'SELF', 1, 3, 1, 0);

-- ADMIN：全部权限码
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 1, p.id FROM sys_permission p WHERE p.code NOT LIKE 'menu:%';

-- ENGINEER：按 docs/requirements.md 2.3 授权矩阵
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 2, p.id FROM sys_permission p
WHERE p.code IN ('ticket:create', 'ticket:read', 'ticket:read:pool', 'ticket:priority:update',
                 'ticket:assign', 'ticket:accept', 'ticket:resolve', 'ticket:confirm', 'ticket:reject',
                 'ticket:close', 'ticket:reopen', 'ticket:cancel', 'ticket:comment',
                 'ticket:comment:internal', 'ticket:attachment', 'ticket:ai:analyze', 'ticket:ai:adopt',
                 'knowledge:read', 'knowledge:document:manage', 'knowledge:search',
                 'ai:chat', 'ai:conversation:read', 'agent:workflow:read', 'agent:run:execute',
                 'notification:read', 'analytics:view', 'analytics:export');

-- EMPLOYEE：本人范围内的员工能力
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 3, p.id FROM sys_permission p
WHERE p.code IN ('ticket:create', 'ticket:read', 'ticket:update', 'ticket:confirm', 'ticket:reopen',
                 'ticket:cancel', 'ticket:comment', 'ticket:attachment', 'ticket:ai:analyze',
                 'knowledge:read', 'ai:chat', 'ai:conversation:read', 'notification:read');

-- -------------------------------------------------------------
-- 4. 演示账号（密码统一 Northstar@2026，本地演示用）
-- -------------------------------------------------------------
INSERT INTO sys_user (id, username, password_hash, real_name, email, department_id, job_title, status, deleted)
VALUES (1, 'admin', '$2a$10$ZHa4nuv9/Tqaf/WtzUZBWul5b/S/pA1AqgxbBUA0z1pIE0xGx364.', '林知远',
        'admin@northstar.local', 1, '系统管理员', 1, 0),
       (2, 'zhouqm', '$2a$10$ZHa4nuv9/Tqaf/WtzUZBWul5b/S/pA1AqgxbBUA0z1pIE0xGx364.', '周启明',
        'zhouqm@northstar.local', 1, 'IT 服务工程师', 1, 0),
       (3, 'chensy', '$2a$10$ZHa4nuv9/Tqaf/WtzUZBWul5b/S/pA1AqgxbBUA0z1pIE0xGx364.', '陈思远',
        'chensy@northstar.local', 2, '后端工程师', 1, 0),
       (4, 'wangln', '$2a$10$ZHa4nuv9/Tqaf/WtzUZBWul5b/S/pA1AqgxbBUA0z1pIE0xGx364.', '王琳',
        'wangln@northstar.local', 1, 'IT 服务工程师', 1, 0);

INSERT INTO sys_user_role (user_id, role_id)
VALUES (1, 1),
       (2, 2),
       (3, 3),
       (4, 2);

-- -------------------------------------------------------------
-- 5. SLA 策略（演示默认值，可由管理员调整）
-- -------------------------------------------------------------
INSERT INTO sys_sla_policy (priority, first_response_minutes, resolve_minutes, enabled, description)
VALUES ('URGENT', 15, 240, 1, '紧急：15 分钟响应，4 小时解决'),
       ('HIGH', 30, 480, 1, '高：30 分钟响应，8 小时解决'),
       ('MEDIUM', 120, 1440, 1, '中：2 小时响应，24 小时解决'),
       ('LOW', 480, 4320, 1, '低：8 小时响应，72 小时解决');

-- -------------------------------------------------------------
-- 6. 系统配置
-- -------------------------------------------------------------
INSERT INTO sys_config (config_key, config_value, value_type, description)
VALUES ('ticket.default_priority', 'MEDIUM', 'STRING', '创建工单未指定优先级时的默认值'),
       ('ticket.max_reopen', '3', 'NUMBER', '单张工单允许重新打开的最大次数'),
       ('ticket.reopen_window_days', '7', 'NUMBER', '解决或关闭后可重新打开的天数'),
       ('ticket.auto_confirm_hours', '72', 'NUMBER', '待用户确认超过该小时数自动确认'),
       ('ticket.auto_archive_days', '7', 'NUMBER', '已解决超过该天数自动归档'),
       ('ai.auto_triage.enabled', 'true', 'BOOLEAN', '工单创建后是否自动触发 AI 分析（Phase 4 生效）');
