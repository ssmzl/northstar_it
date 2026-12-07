package com.northstar.it.agent.domain;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;

/**
 * 内置图模板：首版只允许创建仓库内置的两条工作流，图结构由 Java 常量维护并复制到 graph_spec。
 * graph_spec 只描述节点与条件边，不包含提示词、模型密钥或用户数据。
 */
public enum WorkflowTemplate {

    CHAT("it_chat", "IT 知识问答", "意图识别 → 条件分支（知识检索 / 工单上下文）→ 回答 → 汇总", """
            {
              "nodes": [
                {"name": "intent", "type": "LLM", "description": "识别问题意图"},
                {"name": "retrieve", "type": "RETRIEVAL", "description": "知识库检索"},
                {"name": "ticket_context", "type": "TOOL", "description": "受控工具获取工单上下文"},
                {"name": "answer", "type": "LLM", "description": "基于资料生成回答并标注引用"},
                {"name": "finalize", "type": "END", "description": "汇总耗时与 token"}
              ],
              "edges": [
                {"from": "intent", "to": "retrieve", "condition": "knowledge"},
                {"from": "intent", "to": "ticket_context", "condition": "ticket"},
                {"from": "retrieve", "to": "answer"},
                {"from": "ticket_context", "to": "answer"},
                {"from": "answer", "to": "finalize"}
              ]
            }
            """),

    TRIAGE("it_triage", "工单智能分诊", "分诊意图 → 知识检索 → 结构化分类 → 汇总", """
            {
              "nodes": [
                {"name": "triage_intent", "type": "LLM", "description": "识别分诊意图"},
                {"name": "retrieve", "type": "RETRIEVAL", "description": "检索相似知识"},
                {"name": "classify", "type": "LLM", "description": "输出类型/优先级/问题分类建议"},
                {"name": "finalize", "type": "END", "description": "汇总耗时与 token"}
              ],
              "edges": [
                {"from": "triage_intent", "to": "retrieve"},
                {"from": "retrieve", "to": "classify"},
                {"from": "classify", "to": "finalize"}
              ]
            }
            """);

    private final String code;
    private final String displayName;
    private final String description;
    private final String graphSpec;

    WorkflowTemplate(String code, String displayName, String description, String graphSpec) {
        this.code = code;
        this.displayName = displayName;
        this.description = description;
        this.graphSpec = graphSpec.strip();
    }

    public static WorkflowTemplate parse(String value) {
        if (value == null || value.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "template 不能为空");
        }
        try {
            return WorkflowTemplate.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.PARAM_INVALID, "template 只能是 CHAT 或 TRIAGE");
        }
    }

    public String getCode() {
        return code;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    public String getGraphSpec() {
        return graphSpec;
    }
}
