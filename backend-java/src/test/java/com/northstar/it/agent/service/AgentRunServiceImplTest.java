package com.northstar.it.agent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.agent.domain.AgentRunNumberGenerator;
import com.northstar.it.agent.dto.RunTriggerRequest;
import com.northstar.it.agent.entity.AgentWorkflow;
import com.northstar.it.agent.entity.AgentWorkflowRun;
import com.northstar.it.agent.entity.AgentWorkflowRunStep;
import com.northstar.it.agent.mapper.AgentWorkflowMapper;
import com.northstar.it.agent.mapper.AgentWorkflowRunMapper;
import com.northstar.it.agent.mapper.AgentWorkflowRunStepMapper;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonAgentRunRequest;
import com.northstar.it.common.integration.dto.PythonChatStep;
import com.northstar.it.common.security.InternalTokenProperties;
import com.northstar.it.common.security.LoginUser;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class AgentRunServiceImplTest {

    private static final String RUN_NO = "RUN-20261207-0001";

    @Mock
    private AgentWorkflowMapper workflowMapper;
    @Mock
    private AgentWorkflowRunMapper runMapper;
    @Mock
    private AgentWorkflowRunStepMapper stepMapper;
    @Mock
    private AgentRunNumberGenerator numberGenerator;
    @Mock
    private PythonClient pythonClient;
    @Mock
    private InternalTokenProperties internalTokenProperties;

    private AgentRunServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AgentRunServiceImpl(workflowMapper, runMapper, stepMapper, numberGenerator,
                pythonClient, internalTokenProperties, new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void startRunCreatesRunningRunWithWorkflowSnapshot() {
        when(workflowMapper.selectOne(any())).thenReturn(workflow("PUBLISHED"));
        when(numberGenerator.next()).thenReturn(RUN_NO);
        when(runMapper.insert(any(AgentWorkflowRun.class))).thenReturn(1);

        String runNo = service.startRun("it_chat", "USER", 9L, null, null,
                Map.of("question", "VPN 连接不上"));

        ArgumentCaptor<AgentWorkflowRun> captor = ArgumentCaptor.forClass(AgentWorkflowRun.class);
        verify(runMapper).insert(captor.capture());
        AgentWorkflowRun saved = captor.getValue();
        assertThat(runNo).isEqualTo(RUN_NO);
        assertThat(saved.getRunNo()).isEqualTo(RUN_NO);
        assertThat(saved.getStatus()).isEqualTo("RUNNING");
        assertThat(saved.getStartedAt()).isNotNull();
        assertThat(saved.getWorkflowVersion()).isEqualTo(3);
        assertThat(saved.getTriggerType()).isEqualTo("USER");
        assertThat(saved.getTriggerUserId()).isEqualTo(9L);
        assertThat(saved.getInputPayload()).contains("VPN 连接不上");
        assertThat(saved.getTraceId()).isNotBlank();
    }

    @Test
    void startRunRejectsMissingOrUnpublishedWorkflow() {
        when(workflowMapper.selectOne(any())).thenReturn(null);
        BizException missing = catchThrowableOfType(
                () -> service.startRun("it_chat", "USER", 9L, null, null, Map.of()), BizException.class);

        when(workflowMapper.selectOne(any())).thenReturn(workflow("DRAFT"));
        BizException unpublished = catchThrowableOfType(
                () -> service.startRun("it_chat", "USER", 9L, null, null, Map.of()), BizException.class);

        assertThat(missing.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
        assertThat(unpublished.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
        verify(runMapper, never()).insert(any(AgentWorkflowRun.class));
    }

    @Test
    void startRunRetriesRunNumberOnUniqueConflict() {
        when(workflowMapper.selectOne(any())).thenReturn(workflow("PUBLISHED"));
        when(numberGenerator.next()).thenReturn("RUN-20261207-0001", "RUN-20261207-0002");
        when(runMapper.insert(any(AgentWorkflowRun.class)))
                .thenThrow(new DuplicateKeyException("uk_workflow_run_no"))
                .thenReturn(1);

        String runNo = service.startRun("it_chat", "USER", 9L, null, null, Map.of());

        assertThat(runNo).isEqualTo("RUN-20261207-0002");
        verify(numberGenerator, times(2)).next();
    }

    @Test
    void completeRunIgnoresTerminalRun() {
        AgentWorkflowRun run = run(77L, "SUCCESS");
        when(runMapper.selectOne(any())).thenReturn(run);

        service.completeRun(RUN_NO, "FAILED", Map.of("answer", "x"), "重复回调", 100L,
                List.of(step(1, "intent")));

        verify(runMapper, never()).updateById(any(AgentWorkflowRun.class));
        verify(stepMapper, never()).insert(any(AgentWorkflowRunStep.class));
    }

    @Test
    void completeRunWritesResultAndStepsOnce() {
        AgentWorkflowRun run = run(77L, "RUNNING");
        run.setStartedAt(LocalDateTime.now().minusSeconds(2));
        when(runMapper.selectOne(any())).thenReturn(run);
        when(stepMapper.selectCount(any())).thenReturn(0L);
        when(stepMapper.insert(any(AgentWorkflowRunStep.class))).thenReturn(1);

        service.completeRun(RUN_NO, "SUCCESS", Map.of("answer", "已收到"), null, 1200L,
                List.of(step(2, "answer"), step(1, "intent")));

        verify(runMapper).updateById(run);
        assertThat(run.getStatus()).isEqualTo("SUCCESS");
        assertThat(run.getFinishedAt()).isNotNull();
        assertThat(run.getDurationMs()).isEqualTo(1200);
        assertThat(run.getOutputPayload()).contains("已收到");

        ArgumentCaptor<AgentWorkflowRunStep> stepCaptor =
                ArgumentCaptor.forClass(AgentWorkflowRunStep.class);
        verify(stepMapper, times(2)).insert(stepCaptor.capture());
        assertThat(stepCaptor.getAllValues()).extracting(AgentWorkflowRunStep::getSeq)
                .containsExactly(1, 2);
        assertThat(stepCaptor.getAllValues()).extracting(AgentWorkflowRunStep::getNodeName)
                .containsExactly("intent", "answer");
        assertThat(stepCaptor.getAllValues()).extracting(AgentWorkflowRunStep::getNodeType)
                .containsOnly("LLM");
        assertThat(stepCaptor.getAllValues()).extracting(AgentWorkflowRunStep::getRunId)
                .containsOnly(77L);
    }

    @Test
    void completeRunComputesDurationWhenNotProvided() {
        AgentWorkflowRun run = run(77L, "RUNNING");
        run.setStartedAt(LocalDateTime.now().minusSeconds(3));
        when(runMapper.selectOne(any())).thenReturn(run);

        service.completeRun(RUN_NO, "TIMEOUT", null, "运行超时未回写", null, List.of());

        assertThat(run.getDurationMs()).isGreaterThanOrEqualTo(2900);
        assertThat(run.getErrorMessage()).isEqualTo("运行超时未回写");
        verify(stepMapper, never()).insert(any(AgentWorkflowRunStep.class));
    }

    @Test
    void completeRunSkipsStepsWhenAlreadyWritten() {
        AgentWorkflowRun run = run(77L, "RUNNING");
        when(runMapper.selectOne(any())).thenReturn(run);
        when(stepMapper.selectCount(any())).thenReturn(2L);

        service.completeRun(RUN_NO, "SUCCESS", null, null, 500L, List.of(step(1, "intent")));

        verify(stepMapper, never()).insert(any(AgentWorkflowRunStep.class));
    }

    @Test
    void completeRunRejectsUnknownRunNo() {
        when(runMapper.selectOne(any())).thenReturn(null);

        BizException ex = catchThrowableOfType(
                () -> service.completeRun("RUN-20261207-9999", "SUCCESS", null, null, 1L, List.of()),
                BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void triggerCreatesPendingRunAndSubmitsPython() {
        authenticate();
        AgentWorkflow workflow = workflow("PUBLISHED");
        workflow.setId(1L);
        when(workflowMapper.selectById(1L)).thenReturn(workflow);
        when(workflowMapper.selectOne(any())).thenReturn(workflow);
        when(numberGenerator.next()).thenReturn(RUN_NO);
        when(runMapper.insert(any(AgentWorkflowRun.class))).thenReturn(1);
        AgentWorkflowRun persisted = run(77L, "RUNNING");
        when(runMapper.selectOne(any())).thenReturn(persisted);
        when(internalTokenProperties.getBaseUrl()).thenReturn("http://localhost:8080/");

        String runNo = service.trigger(1L, triggerRequest());

        assertThat(runNo).isEqualTo(RUN_NO);
        assertThat(persisted.getStatus()).isEqualTo("PENDING");
        verify(runMapper).updateById(persisted);

        ArgumentCaptor<PythonAgentRunRequest> captor =
                ArgumentCaptor.forClass(PythonAgentRunRequest.class);
        verify(pythonClient).triggerAgentRun(captor.capture());
        PythonAgentRunRequest payload = captor.getValue();
        assertThat(payload.workflowCode()).isEqualTo("it_chat");
        assertThat(payload.runNo()).isEqualTo(RUN_NO);
        assertThat(payload.callbackUrl()).isEqualTo("http://localhost:8080/internal/v1/agent/runs");
        assertThat(payload.timeoutSeconds()).isEqualTo(120);
        assertThat(payload.userContext().userId()).isEqualTo(9L);
        assertThat(payload.input()).containsEntry("question", "VPN 连接不上");
    }

    @Test
    void triggerMarksFailedAndThrowsWhenPythonUnavailable() {
        authenticate();
        AgentWorkflow workflow = workflow("PUBLISHED");
        workflow.setId(1L);
        when(workflowMapper.selectById(1L)).thenReturn(workflow);
        when(workflowMapper.selectOne(any())).thenReturn(workflow);
        when(numberGenerator.next()).thenReturn(RUN_NO);
        when(runMapper.insert(any(AgentWorkflowRun.class))).thenReturn(1);
        AgentWorkflowRun persisted = run(77L, "RUNNING");
        when(runMapper.selectOne(any())).thenReturn(persisted);
        when(internalTokenProperties.getBaseUrl()).thenReturn("http://localhost:8080");
        doThrow(new BizException(ErrorCode.DEPENDENCY_UNAVAILABLE, "触发工作流失败：依赖服务不可用"))
                .when(pythonClient).triggerAgentRun(any());

        BizException ex = catchThrowableOfType(() -> service.trigger(1L, triggerRequest()),
                BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        assertThat(persisted.getStatus()).isEqualTo("FAILED");
        assertThat(persisted.getErrorMessage()).isNotBlank();
        assertThat(persisted.getFinishedAt()).isNotNull();
        verify(runMapper, times(2)).updateById(persisted);
    }

    @Test
    void triggerRejectsUnpublishedWorkflow() {
        AgentWorkflow workflow = workflow("DRAFT");
        workflow.setId(1L);
        when(workflowMapper.selectById(1L)).thenReturn(workflow);

        BizException ex = catchThrowableOfType(() -> service.trigger(1L, triggerRequest()),
                BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
        verify(pythonClient, never()).triggerAgentRun(any());
    }

    private RunTriggerRequest triggerRequest() {
        RunTriggerRequest request = new RunTriggerRequest();
        request.setInput(Map.of("question", "VPN 连接不上"));
        request.setBizType("TICKET");
        request.setBizId(1001L);
        return request;
    }

    private AgentWorkflow workflow(String status) {
        AgentWorkflow workflow = new AgentWorkflow();
        workflow.setId(5L);
        workflow.setCode("it_chat");
        workflow.setName("IT 知识问答");
        workflow.setStatus(status);
        workflow.setVersion(3);
        workflow.setTimeoutSeconds(120);
        workflow.setMaxRetries(1);
        return workflow;
    }

    private AgentWorkflowRun run(Long id, String status) {
        AgentWorkflowRun run = new AgentWorkflowRun();
        run.setId(id);
        run.setRunNo(RUN_NO);
        run.setWorkflowId(5L);
        run.setWorkflowVersion(3);
        run.setStatus(status);
        run.setTraceId("trace-1");
        run.setStartedAt(LocalDateTime.now().minusSeconds(1));
        return run;
    }

    private PythonChatStep step(int seq, String nodeName) {
        return new PythonChatStep(nodeName, null, seq, "SUCCESS", 120L, 60);
    }

    private void authenticate() {
        LoginUser user = new LoginUser();
        user.setUserId(9L);
        user.setRealName("周启明");
        user.setDepartmentName("IT 支持部");
        user.setStatus(1);
        user.setRoleCodes(List.of("IT_ENGINEER"));
        user.setPermissions(new LinkedHashSet<>(Set.of("agent:run:execute")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }
}
