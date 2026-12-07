package com.northstar.it.ai.service;

import com.northstar.it.ai.entity.AiTask;
import com.northstar.it.ai.vo.AiTaskVO;
import java.util.Map;

/**
 * 异步 AI 任务：编号生成、状态流转与摘要落库。
 */
public interface AiTaskService {

    /**
     * 创建待执行的工单分诊任务（PENDING）。
     */
    AiTask createTicketTriageTask(Long ticketId, Map<String, Object> requestPayload);

    AiTask findById(Long taskId);

    void markRunning(AiTask task);

    void markSuccess(AiTask task, Map<String, Object> resultPayload, String modelName, Long latencyMs);

    void markFailed(AiTask task, String errorMessage);

    AiTaskVO toVO(AiTask task);
}
