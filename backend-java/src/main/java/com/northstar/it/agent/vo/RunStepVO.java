package com.northstar.it.agent.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

/**
 * 运行节点明细：节点类型、耗时与 token 用量，不含节点输入输出正文。
 */
public record RunStepVO(
        String nodeName,
        String nodeType,
        Integer seq,
        String status,
        Integer tokenUsage,
        Integer durationMs,
        String errorMessage,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startedAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime finishedAt) {
}
