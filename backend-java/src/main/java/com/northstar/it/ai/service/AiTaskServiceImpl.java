package com.northstar.it.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.ai.domain.AiTaskNoGenerator;
import com.northstar.it.ai.entity.AiTask;
import com.northstar.it.ai.enums.AiTaskStatus;
import com.northstar.it.ai.enums.AiTaskType;
import com.northstar.it.ai.mapper.AiTaskMapper;
import com.northstar.it.ai.vo.AiTaskVO;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AiTaskServiceImpl implements AiTaskService {

    private static final Logger log = LoggerFactory.getLogger(AiTaskServiceImpl.class);

    static final int MAX_NO_RETRY = 3;
    private static final int MAX_ERROR_LENGTH = 1000;
    private static final String BIZ_TYPE_TICKET = "TICKET";

    private final AiTaskMapper taskMapper;
    private final AiTaskNoGenerator numberGenerator;
    private final ObjectMapper objectMapper;

    public AiTaskServiceImpl(AiTaskMapper taskMapper, AiTaskNoGenerator numberGenerator,
            ObjectMapper objectMapper) {
        this.taskMapper = taskMapper;
        this.numberGenerator = numberGenerator;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public AiTask createTicketTriageTask(Long ticketId, Map<String, Object> requestPayload) {
        AiTask task = new AiTask();
        task.setType(AiTaskType.TICKET_TRIAGE.name());
        task.setBizType(BIZ_TYPE_TICKET);
        task.setBizId(ticketId);
        task.setStatus(AiTaskStatus.PENDING.name());
        task.setRequestPayload(toJson(requestPayload));
        task.setRetryCount(0);
        task.setCreatedAt(LocalDateTime.now());
        insertWithRetry(task);
        return task;
    }

    @Override
    public AiTask findById(Long taskId) {
        return taskId == null ? null : taskMapper.selectById(taskId);
    }

    @Override
    public void markRunning(AiTask task) {
        if (task == null || task.getId() == null) {
            return;
        }
        taskMapper.update(null, Wrappers.<AiTask>lambdaUpdate()
                .eq(AiTask::getId, task.getId())
                .set(AiTask::getStatus, AiTaskStatus.RUNNING.name())
                .set(AiTask::getStartedAt, LocalDateTime.now()));
        task.setStatus(AiTaskStatus.RUNNING.name());
    }

    @Override
    public void markSuccess(AiTask task, Map<String, Object> resultPayload, String modelName, Long latencyMs) {
        if (task == null || task.getId() == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        taskMapper.update(null, Wrappers.<AiTask>lambdaUpdate()
                .eq(AiTask::getId, task.getId())
                .set(AiTask::getStatus, AiTaskStatus.SUCCESS.name())
                .set(AiTask::getResultPayload, toJson(resultPayload))
                .set(AiTask::getModelName, modelName)
                .set(AiTask::getLatencyMs, latencyMs == null ? null : toIntMillis(latencyMs))
                .set(AiTask::getErrorMessage, null)
                .set(AiTask::getFinishedAt, now));
        task.setStatus(AiTaskStatus.SUCCESS.name());
    }

    @Override
    public void markFailed(AiTask task, String errorMessage) {
        if (task == null || task.getId() == null) {
            return;
        }
        taskMapper.update(null, Wrappers.<AiTask>lambdaUpdate()
                .eq(AiTask::getId, task.getId())
                .set(AiTask::getStatus, AiTaskStatus.FAILED.name())
                .set(AiTask::getErrorMessage, truncate(errorMessage, MAX_ERROR_LENGTH))
                .set(AiTask::getFinishedAt, LocalDateTime.now())
                .setSql("retry_count = retry_count + 1"));
        task.setStatus(AiTaskStatus.FAILED.name());
    }

    @Override
    public AiTaskVO toVO(AiTask task) {
        return new AiTaskVO(task.getId(), task.getTaskNo());
    }

    /**
     * 编号冲突时重新取号，最多重试 3 次；数据库唯一约束是最后防线。
     */
    private void insertWithRetry(AiTask task) {
        for (int attempt = 1; attempt <= MAX_NO_RETRY; attempt++) {
            task.setId(null);
            task.setTaskNo(numberGenerator.next());
            try {
                taskMapper.insert(task);
                return;
            } catch (DuplicateKeyException ex) {
                log.warn("任务编号冲突，重新取号 attempt={} taskNo={}", attempt, task.getTaskNo());
            }
        }
        throw new BizException(ErrorCode.DUPLICATE_KEY, "任务编号生成冲突，请稍后重试");
    }

    private String toJson(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new BizException(ErrorCode.PARAM_INVALID, "任务摘要无法序列化");
        }
    }

    private static int toIntMillis(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, value));
    }

    private static String truncate(String value, int max) {
        String text = value == null ? "" : value.replaceAll("[\\r\\n]", " ").trim();
        if (text.isEmpty()) {
            return "AI 任务执行失败";
        }
        return text.length() > max ? text.substring(0, max) : text;
    }
}
