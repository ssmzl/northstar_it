package com.northstar.it.agent.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.agent.entity.AgentWorkflowRun;
import com.northstar.it.agent.enums.RunStatus;
import com.northstar.it.agent.mapper.AgentRunTimeoutCandidate;
import com.northstar.it.agent.mapper.AgentWorkflowRunMapper;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 运行超时巡检：RUNNING 以 {@code started_at}、PENDING 以 {@code created_at} 为基准，
 * 超过（工作流超时 + 60 秒宽限）仍无回写则置 TIMEOUT。
 * 条件更新保证重复执行与并发回写不会互相覆盖。
 */
@Service
public class AgentRunTimeoutService {

    private static final Logger log = LoggerFactory.getLogger(AgentRunTimeoutService.class);

    static final int GRACE_SECONDS = 60;
    static final int FALLBACK_TIMEOUT_SECONDS = 120;
    static final String TIMEOUT_MESSAGE = "运行超时未回写";

    private final AgentWorkflowRunMapper runMapper;

    public AgentRunTimeoutService(AgentWorkflowRunMapper runMapper) {
        this.runMapper = runMapper;
    }

    /**
     * 标记超时运行，返回实际更新的条数；可重复执行。
     */
    public int markTimedOut(LocalDateTime now) {
        List<AgentRunTimeoutCandidate> candidates = runMapper.selectTimeoutCandidates();
        if (candidates == null || candidates.isEmpty()) {
            return 0;
        }
        int updated = 0;
        for (AgentRunTimeoutCandidate candidate : candidates) {
            if (candidate == null || candidate.getRunId() == null || candidate.getStatus() == null) {
                continue;
            }
            boolean running = RunStatus.RUNNING.name().equals(candidate.getStatus());
            boolean pending = RunStatus.PENDING.name().equals(candidate.getStatus());
            if (!running && !pending) {
                continue;
            }
            LocalDateTime reference = referenceTime(candidate.getStatus(), candidate.getStartedAt(),
                    candidate.getCreatedAt());
            if (!isTimedOut(reference, candidate.getTimeoutSeconds(), now)) {
                continue;
            }
            AgentWorkflowRun update = new AgentWorkflowRun();
            update.setStatus(RunStatus.TIMEOUT.name());
            update.setErrorMessage(TIMEOUT_MESSAGE);
            update.setFinishedAt(now);
            update.setDurationMs((int) Math.min(Integer.MAX_VALUE,
                    Math.max(0L, Duration.between(reference, now).toMillis())));
            // 仅当状态仍与候选一致时才更新，避免覆盖并发回写的终态
            int rows = runMapper.update(update, Wrappers.<AgentWorkflowRun>lambdaUpdate()
                    .eq(AgentWorkflowRun::getId, candidate.getRunId())
                    .eq(AgentWorkflowRun::getStatus, candidate.getStatus()));
            if (rows > 0) {
                updated++;
                log.warn("工作流运行超时置 TIMEOUT runNo={} status={}", candidate.getRunNo(),
                        candidate.getStatus());
            }
        }
        return updated;
    }

    /**
     * 判定基准时间：RUNNING 取开始时间，PENDING（Python 尚未接受任务）取创建时间。
     */
    static LocalDateTime referenceTime(String status, LocalDateTime startedAt,
            LocalDateTime createdAt) {
        return RunStatus.PENDING.name().equals(status) ? createdAt : startedAt;
    }

    /**
     * 超时判定：基准时间早于（now - 工作流超时秒数 - 60 秒宽限）。
     */
    static boolean isTimedOut(LocalDateTime referenceTime, Integer timeoutSeconds,
            LocalDateTime now) {
        if (referenceTime == null || now == null) {
            return false;
        }
        int timeout = timeoutSeconds == null || timeoutSeconds <= 0
                ? FALLBACK_TIMEOUT_SECONDS : timeoutSeconds;
        return referenceTime.isBefore(now.minusSeconds((long) timeout + GRACE_SECONDS));
    }
}
