-- =============================================================
-- Northstar IT
-- Flyway V3：初始化内置 Agent 工作流与知识分类
-- 说明：
--   1. 只写入可复用的内置定义，不插入演示工单、统计数字或伪造业务数据。
--   2. 全部使用 INSERT IGNORE / UPDATE 写法，重复执行不会因唯一键冲突失败
--      （code 在 agent_workflow 与 kb_category 上均有唯一约束）。
--   3. graph_spec 只描述节点与边（含条件边标识），不包含提示词、模型密钥与用户数据；
--      节点类型与 agent-python/app/graph/nodes.py 中的常量一致
--      （RULE / RETRIEVAL / TOOL / LLM / SUMMARY）。
--   4. created_by = 1 指向 V2 种子中的内置管理员账号。
-- =============================================================

SET NAMES utf8mb4;

-- -------------------------------------------------------------
-- 1. 内置工作流
-- -------------------------------------------------------------
INSERT IGNORE INTO agent_workflow
    (code, name, description, version, graph_spec, status, timeout_seconds, max_retries, created_by, deleted)
VALUES
    ('it_chat', 'IT 知识问答',
     '意图识别 → 条件分支（知识检索 / 工单上下文）→ 回答 → 汇总',
     1,
     '{"nodes": [{"name": "intent", "type": "RULE", "description": "识别问题意图（寒暄 / 知识问答 / 结合工单排查）"}, {"name": "retrieve", "type": "RETRIEVAL", "description": "知识库语义检索，返回带相似度的切片"}, {"name": "ticket_context", "type": "TOOL", "description": "受控只读工具获取工单摘要与历史"}, {"name": "answer", "type": "LLM", "description": "基于检索资料与工具结果生成回答并标注引用"}, {"name": "finalize", "type": "SUMMARY", "description": "汇总耗时、token 与降级原因"}], "edges": [{"from": "START", "to": "intent"}, {"from": "intent", "to": "answer", "condition": "smalltalk"}, {"from": "intent", "to": "retrieve", "condition": "knowledge"}, {"from": "intent", "to": "ticket_context", "condition": "ticket_assist_with_ticket"}, {"from": "ticket_context", "to": "retrieve"}, {"from": "retrieve", "to": "answer"}, {"from": "answer", "to": "finalize"}, {"from": "finalize", "to": "END"}]}',
     'PUBLISHED', 60, 1, 1, 0),
    ('it_triage', '工单分诊',
     '分诊意图 → 知识检索 → 结构化分类建议 → 汇总',
     1,
     '{"nodes": [{"name": "triage_intent", "type": "RULE", "description": "识别分诊意图并校验标题与描述"}, {"name": "retrieve", "type": "RETRIEVAL", "description": "检索相似知识作为分类参考"}, {"name": "classify", "type": "LLM", "description": "输出工单类型、优先级与问题分类建议"}, {"name": "finalize", "type": "SUMMARY", "description": "汇总置信度、耗时与降级原因"}], "edges": [{"from": "START", "to": "triage_intent"}, {"from": "triage_intent", "to": "retrieve"}, {"from": "retrieve", "to": "classify"}, {"from": "classify", "to": "finalize"}, {"from": "finalize", "to": "END"}]}',
     'PUBLISHED', 120, 1, 1, 0);

-- -------------------------------------------------------------
-- 2. 知识分类（根分类）
-- -------------------------------------------------------------
INSERT IGNORE INTO kb_category (parent_id, name, code, sort, status, deleted)
VALUES (0, '办公网络', 'office_network', 1, 1, 0),
       (0, '账号与权限', 'account', 2, 1, 0),
       (0, '研发工具', 'devtools', 3, 1, 0),
       (0, '办公软件', 'office_software', 4, 1, 0);

-- -------------------------------------------------------------
-- 3. 知识分类（子分类，父 ID 通过 code 查询，不硬编码自增主键）
-- -------------------------------------------------------------
SET @kb_office_network_id = (SELECT id FROM kb_category WHERE code = 'office_network' AND deleted = 0 LIMIT 1);
SET @kb_devtools_id = (SELECT id FROM kb_category WHERE code = 'devtools' AND deleted = 0 LIMIT 1);

INSERT IGNORE INTO kb_category (parent_id, name, code, sort, status, deleted)
VALUES (@kb_office_network_id, 'VPN 与远程接入', 'office_network_vpn', 1, 1, 0),
       (@kb_devtools_id, '代码仓库与 CI', 'devtools_git', 1, 1, 0);

-- 重复执行时纠正父级（父 ID 由上面的查询得出，不存在孤儿分类）
UPDATE kb_category SET parent_id = COALESCE(@kb_office_network_id, parent_id)
WHERE code = 'office_network_vpn' AND deleted = 0;
UPDATE kb_category SET parent_id = COALESCE(@kb_devtools_id, parent_id)
WHERE code = 'devtools_git' AND deleted = 0;
