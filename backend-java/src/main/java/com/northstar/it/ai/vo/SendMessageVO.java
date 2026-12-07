package com.northstar.it.ai.vo;

import java.util.List;

/**
 * 同步问答结果：degraded=true 表示回答来自降级路径（未命中知识库或模型失败）。
 */
public record SendMessageVO(
        Long userMessageId,
        Long assistantMessageId,
        String content,
        List<CitationVO> citations,
        String modelName,
        Long latencyMs,
        String runNo,
        Boolean degraded) {
}
