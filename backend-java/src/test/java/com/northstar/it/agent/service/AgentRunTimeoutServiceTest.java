package com.northstar.it.agent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.northstar.it.agent.entity.AgentWorkflowRun;
import com.northstar.it.agent.mapper.AgentRunTimeoutCandidate;
import com.northstar.it.agent.mapper.AgentWorkflowRunMapper;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AgentRunTimeoutServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 12, 0, 0);

    @Mock
    private AgentWorkflowRunMapper runMapper;

    private AgentRunTimeoutService service;

    @BeforeEach
    void setUp() {
        service = new AgentRunTimeoutService(runMapper);
    }

    @Test
    void onlyRunsBeyondWorkflowTimeoutAndGraceAreMarkedTimedOut() {
        AgentRunTimeoutCandidate expired = candidate(11L, "RUN-20261207-0001", "RUNNING",
                NOW.minusSeconds(181), NOW.minusSeconds(181), 120);
        AgentRunTimeoutCandidate fresh = candidate(12L, "RUN-20261207-0002", "RUNNING",
                NOW.minusSeconds(100), NOW.minusSeconds(100), 120);
        when(runMapper.selectTimeoutCandidates()).thenReturn(List.of(expired, fresh));
        when(runMapper.update(any(AgentWorkflowRun.class), any())).thenReturn(1);

        int updated = service.markTimedOut(NOW);

        assertThat(updated).isEqualTo(1);
        ArgumentCaptor<AgentWorkflowRun> captor = ArgumentCaptor.forClass(AgentWorkflowRun.class);
        verify(runMapper, times(1)).update(captor.capture(), any());
        AgentWorkflowRun update = captor.getValue();
        assertThat(update.getStatus()).isEqualTo("TIMEOUT");
        assertThat(update.getErrorMessage()).isEqualTo("运行超时未回写");
        assertThat(update.getFinishedAt()).isEqualTo(NOW);
        assertThat(update.getDurationMs()).isEqualTo(181_000);
    }

    @Test
    void pendingRunBeyondTimeoutIsMarkedTimedOutByCreatedAt() {
        // PENDING 运行以 created_at 判定：创建已久但 started_at 仅为提交时间，仍应置 TIMEOUT
        AgentRunTimeoutCandidate pending = candidate(21L, "RUN-20261207-0003", "PENDING",
                NOW.minusSeconds(5), NOW.minusSeconds(200), 120);
        when(runMapper.selectTimeoutCandidates()).thenReturn(List.of(pending));
        when(runMapper.update(any(AgentWorkflowRun.class), any())).thenReturn(1);

        int updated = service.markTimedOut(NOW);

        assertThat(updated).isEqualTo(1);
        ArgumentCaptor<AgentWorkflowRun> captor = ArgumentCaptor.forClass(AgentWorkflowRun.class);
        verify(runMapper).update(captor.capture(), any());
        AgentWorkflowRun update = captor.getValue();
        assertThat(update.getStatus()).isEqualTo("TIMEOUT");
        assertThat(update.getErrorMessage()).isEqualTo("运行超时未回写");
        assertThat(update.getDurationMs()).isEqualTo(200_000);
    }

    @Test
    void pendingRunWithinTimeoutIsLeftUntouched() {
        AgentRunTimeoutCandidate pending = candidate(22L, "RUN-20261207-0004", "PENDING",
                NOW.minusSeconds(90), NOW.minusSeconds(90), 120);
        when(runMapper.selectTimeoutCandidates()).thenReturn(List.of(pending));

        assertThat(service.markTimedOut(NOW)).isZero();
        verify(runMapper, never()).update(any(AgentWorkflowRun.class), any());
    }

    @Test
    void runningRunStillUsesStartedAt() {
        // created_at 很旧但 started_at 刚更新：RUNNING 不应按创建时间误判超时
        AgentRunTimeoutCandidate running = candidate(23L, "RUN-20261207-0005", "RUNNING",
                NOW.minusSeconds(30), NOW.minusSeconds(600), 120);
        when(runMapper.selectTimeoutCandidates()).thenReturn(List.of(running));

        assertThat(service.markTimedOut(NOW)).isZero();
        verify(runMapper, never()).update(any(AgentWorkflowRun.class), any());
    }

    @Test
    void repeatedExecutionDoesNotTouchAlreadyFinishedRuns() {
        when(runMapper.selectTimeoutCandidates()).thenReturn(List.of());

        int updated = service.markTimedOut(NOW);

        assertThat(updated).isZero();
        verify(runMapper, never()).update(any(AgentWorkflowRun.class), any());
    }

    @Test
    void conditionUpdateIsSkippedWhenConcurrentCallbackWon() {
        when(runMapper.selectTimeoutCandidates()).thenReturn(List.of(
                candidate(11L, "RUN-20261207-0001", "RUNNING", NOW.minusSeconds(300),
                        NOW.minusSeconds(300), 60)));
        when(runMapper.update(any(AgentWorkflowRun.class), any())).thenReturn(0);

        assertThat(service.markTimedOut(NOW)).isZero();
    }

    @Test
    void timeoutRuleUsesWorkflowTimeoutPlusGrace() {
        assertThat(AgentRunTimeoutService.isTimedOut(NOW.minusSeconds(180), 120, NOW)).isFalse();
        assertThat(AgentRunTimeoutService.isTimedOut(NOW.minusSeconds(181), 120, NOW)).isTrue();
        assertThat(AgentRunTimeoutService.isTimedOut(null, 120, NOW)).isFalse();
        // 超时配置缺失时回落到默认 120 秒，不把运行永久留在中间状态
        assertThat(AgentRunTimeoutService.isTimedOut(NOW.minusSeconds(181), null, NOW)).isTrue();
    }

    @Test
    void referenceTimeDependsOnStatus() {
        assertThat(AgentRunTimeoutService.referenceTime("RUNNING", NOW.minusSeconds(10),
                NOW.minusSeconds(600))).isEqualTo(NOW.minusSeconds(10));
        assertThat(AgentRunTimeoutService.referenceTime("PENDING", NOW.minusSeconds(10),
                NOW.minusSeconds(600))).isEqualTo(NOW.minusSeconds(600));
    }

    private AgentRunTimeoutCandidate candidate(Long runId, String runNo, String status,
            LocalDateTime startedAt, LocalDateTime createdAt, Integer timeoutSeconds) {
        AgentRunTimeoutCandidate candidate = new AgentRunTimeoutCandidate();
        candidate.setRunId(runId);
        candidate.setRunNo(runNo);
        candidate.setStatus(status);
        candidate.setStartedAt(startedAt);
        candidate.setCreatedAt(createdAt);
        candidate.setTimeoutSeconds(timeoutSeconds);
        return candidate;
    }
}
