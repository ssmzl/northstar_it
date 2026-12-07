package com.northstar.it.common.integration;

import com.northstar.it.common.exception.ErrorCode;

/**
 * Python 调用场景及其失败错误码：对话/分诊属于 AI 能力不可用，其余属于依赖服务不可用。
 */
enum PythonOperation {

    CHAT("对话", ErrorCode.AI_UNAVAILABLE),
    TRIAGE("工单分诊", ErrorCode.AI_UNAVAILABLE),
    RAG_SEARCH("知识检索", ErrorCode.DEPENDENCY_UNAVAILABLE),
    DOCUMENT_INDEX("文档索引", ErrorCode.DEPENDENCY_UNAVAILABLE),
    DOCUMENT_DELETE("删除文档向量", ErrorCode.DEPENDENCY_UNAVAILABLE),
    DOCUMENT_METADATA("同步文档元数据", ErrorCode.DEPENDENCY_UNAVAILABLE),
    AGENT_RUN("触发工作流", ErrorCode.DEPENDENCY_UNAVAILABLE);

    private final String action;
    private final ErrorCode failureCode;

    PythonOperation(String action, ErrorCode failureCode) {
        this.action = action;
        this.failureCode = failureCode;
    }

    String getAction() {
        return action;
    }

    ErrorCode getFailureCode() {
        return failureCode;
    }
}
