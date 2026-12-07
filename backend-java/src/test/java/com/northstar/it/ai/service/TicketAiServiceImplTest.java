package com.northstar.it.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.ai.entity.AiSuggestion;
import com.northstar.it.ai.entity.AiTask;
import com.northstar.it.ai.mapper.AiSuggestionMapper;
import com.northstar.it.ai.vo.AiTaskVO;
import com.northstar.it.ai.vo.SuggestionVO;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonTriageRequest;
import com.northstar.it.common.integration.dto.PythonTriageResponse;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.notification.event.DomainEventPublisher;
import com.northstar.it.notification.event.EventEnvelope;
import com.northstar.it.ticket.dto.TicketCommentRequest;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.mapper.SysTicketMapper;
import com.northstar.it.ticket.service.TicketCommentService;
import com.northstar.it.ticket.service.TicketService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class TicketAiServiceImplTest {

    private static final Long USER_ID = 9L;
    private static final Long TICKET_ID = 77L;

    @Mock
    private SysTicketMapper ticketMapper;
    @Mock
    private AiSuggestionMapper suggestionMapper;
    @Mock
    private AiTaskService taskService;
    @Mock
    private TicketService ticketService;
    @Mock
    private TicketCommentService commentService;
    @Mock
    private PythonClient pythonClient;
    @Mock
    private DomainEventPublisher eventPublisher;

    private TicketAiServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                AiSuggestion.class);
    }

    @BeforeEach
    void setUp() {
        service = new TicketAiServiceImpl(ticketMapper, suggestionMapper, taskService, ticketService,
                commentService, pythonClient, eventPublisher, new ObjectMapper());
        LoginUser user = new LoginUser();
        user.setUserId(USER_ID);
        user.setRealName("李工");
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void adoptClassifyUpdatesTicketAndMarksSuggestionAdopted() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket());
        when(suggestionMapper.selectById(501L)).thenReturn(suggestion(501L, TICKET_ID, "CLASSIFY", 0,
                "{\"suggestedPriority\":\"HIGH\",\"issueCategory\":\"网络\",\"reason\":\"VPN 故障\"}"));
        when(suggestionMapper.update(isNull(), any())).thenReturn(1);

        SuggestionVO result = service.adopt(TICKET_ID, 501L);

        verify(ticketService).applyAiClassification(TICKET_ID, "HIGH", "网络", "VPN 故障");
        assertThat(result.adopted()).isTrue();
        assertThat(result.content().path("suggestedPriority").asText()).isEqualTo("HIGH");
        LambdaUpdateWrapper<AiSuggestion> wrapper = capturedSuggestionUpdate();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(1, USER_ID);
    }

    @Test
    void adoptDiagnosisWritesInternalComment() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket());
        when(suggestionMapper.selectById(502L)).thenReturn(suggestion(502L, TICKET_ID, "DIAGNOSIS", 0,
                "{\"summary\":\"重启 VPN 客户端后重连\"}"));
        when(suggestionMapper.update(isNull(), any())).thenReturn(1);

        service.adopt(TICKET_ID, 502L);

        ArgumentCaptor<TicketCommentRequest> captor = ArgumentCaptor.forClass(TicketCommentRequest.class);
        verify(commentService).create(eq(TICKET_ID), captor.capture());
        assertThat(captor.getValue().getInternal()).isTrue();
        assertThat(captor.getValue().getContent()).contains("重启 VPN 客户端后重连");
        verify(ticketService, never()).applyAiClassification(any(), any(), any(), any());
    }

    @Test
    void duplicateAdoptIsRejected() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket());
        when(suggestionMapper.selectById(503L)).thenReturn(suggestion(503L, TICKET_ID, "CLASSIFY", 1, "{}"));

        BizException ex = catchThrowableOfType(() -> service.adopt(TICKET_ID, 503L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
        verify(ticketService, never()).applyAiClassification(any(), any(), any(), any());
    }

    @Test
    void suggestionOfAnotherTicketIsRejected() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket());
        when(suggestionMapper.selectById(504L)).thenReturn(suggestion(504L, 88L, "CLASSIFY", 0, "{}"));

        BizException ex = catchThrowableOfType(() -> service.adopt(TICKET_ID, 504L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void analyzeReusesRecentUnadoptedSuggestionTask() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket());
        AiSuggestion recent = suggestion(601L, TICKET_ID, "CLASSIFY", 0, "{}");
        recent.setTaskId(42L);
        when(suggestionMapper.selectList(any())).thenReturn(List.of(recent));
        AiTask existing = task(42L, "TASK-20261207-000042");
        when(taskService.findById(42L)).thenReturn(existing);
        when(taskService.toVO(existing)).thenReturn(new AiTaskVO(42L, "TASK-20261207-000042"));

        AiTaskVO result = service.analyze(TICKET_ID);

        assertThat(result.taskId()).isEqualTo(42L);
        verify(taskService, never()).createTicketTriageTask(any(), anyMap());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void analyzeCreatesTaskAndPublishesEventAfterCommit() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket());
        when(suggestionMapper.selectList(any())).thenReturn(List.of());
        AiTask task = task(43L, "TASK-20261207-000043");
        when(taskService.createTicketTriageTask(eq(TICKET_ID), anyMap())).thenReturn(task);
        when(taskService.toVO(task)).thenReturn(new AiTaskVO(43L, "TASK-20261207-000043"));

        AiTaskVO result = service.analyze(TICKET_ID);

        assertThat(result.taskNo()).isEqualTo("TASK-20261207-000043");
        ArgumentCaptor<EventEnvelope> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(eventPublisher).publishAfterCommit(captor.capture());
        assertThat(captor.getValue().getEventType()).isEqualTo("ticket.ai.requested");
        assertThat(captor.getValue().getPayload()).containsEntry("ticketId", TICKET_ID)
                .containsEntry("taskId", 43L);
    }

    @Test
    void triageSuccessWritesClassifySuggestionAndCompletesTask() {
        when(ticketMapper.selectById(TICKET_ID)).thenReturn(ticket());
        AiTask task = task(44L, "TASK-20261207-000044");
        when(pythonClient.triage(any(PythonTriageRequest.class))).thenReturn(new PythonTriageResponse(
                "INCIDENT", "HIGH", "网络", 0.8213, "VPN 客户端版本过低", "mock", 900L, false));

        service.executeTriage(task);

        ArgumentCaptor<AiSuggestion> captor = ArgumentCaptor.forClass(AiSuggestion.class);
        verify(suggestionMapper).insert(captor.capture());
        AiSuggestion saved = captor.getValue();
        assertThat(saved.getTicketId()).isEqualTo(TICKET_ID);
        assertThat(saved.getTaskId()).isEqualTo(44L);
        assertThat(saved.getType()).isEqualTo("CLASSIFY");
        assertThat(saved.getAdopted()).isZero();
        assertThat(saved.getContent()).contains("suggestedPriority").contains("HIGH");
        assertThat(saved.getConfidence()).isEqualByComparingTo(new BigDecimal("0.821"));
        verify(taskService).markRunning(task);
        verify(taskService).markSuccess(eq(task), anyMap(), eq("mock"), eq(900L));
    }

    @Test
    void triageFailureMarksTaskFailedAndRethrows() {
        when(ticketMapper.selectById(TICKET_ID)).thenReturn(ticket());
        AiTask task = task(45L, "TASK-20261207-000045");
        when(pythonClient.triage(any(PythonTriageRequest.class)))
                .thenThrow(new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务调用失败"));

        BizException ex = catchThrowableOfType(() -> service.executeTriage(task), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        verify(taskService).markFailed(eq(task), anyString());
        verify(suggestionMapper, never()).insert(any(AiSuggestion.class));
        verify(taskService, never()).markSuccess(any(), anyMap(), any(), any());
    }

    @Test
    void deletedTicketMarksTaskFailedWithoutCallingPython() {
        when(ticketMapper.selectById(TICKET_ID)).thenReturn(null);
        AiTask task = task(46L, "TASK-20261207-000046");

        service.executeTriage(task);

        verify(taskService).markFailed(task, "工单不存在或已删除");
        verify(taskService, never()).markRunning(any());
        verify(pythonClient, never()).triage(any());
    }

    private SysTicket ticket() {
        SysTicket ticket = new SysTicket();
        ticket.setId(TICKET_ID);
        ticket.setTicketNo("INC-202612-0001");
        ticket.setTitle("VPN 无法连接");
        ticket.setDescription("客户端提示认证失败");
        ticket.setType("INCIDENT");
        ticket.setStatus("PENDING_ASSIGN");
        ticket.setApplicantId(31L);
        return ticket;
    }

    private AiSuggestion suggestion(Long id, Long ticketId, String type, int adopted, String content) {
        AiSuggestion suggestion = new AiSuggestion();
        suggestion.setId(id);
        suggestion.setTicketId(ticketId);
        suggestion.setType(type);
        suggestion.setContent(content);
        suggestion.setAdopted(adopted);
        suggestion.setConfidence(new BigDecimal("0.800"));
        suggestion.setCreatedAt(LocalDateTime.now());
        return suggestion;
    }

    private AiTask task(Long id, String taskNo) {
        AiTask task = new AiTask();
        task.setId(id);
        task.setTaskNo(taskNo);
        task.setBizId(TICKET_ID);
        task.setStatus("PENDING");
        return task;
    }

    @SuppressWarnings("unchecked")
    private LambdaUpdateWrapper<AiSuggestion> capturedSuggestionUpdate() {
        ArgumentCaptor<Wrapper<AiSuggestion>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(suggestionMapper).update(isNull(), captor.capture());
        return (LambdaUpdateWrapper<AiSuggestion>) captor.getValue();
    }
}
