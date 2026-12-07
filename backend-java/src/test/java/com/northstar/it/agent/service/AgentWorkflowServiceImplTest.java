package com.northstar.it.agent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.agent.dto.WorkflowCreateRequest;
import com.northstar.it.agent.dto.WorkflowStatusRequest;
import com.northstar.it.agent.entity.AgentWorkflow;
import com.northstar.it.agent.mapper.AgentWorkflowMapper;
import com.northstar.it.agent.vo.WorkflowDetailVO;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class AgentWorkflowServiceImplTest {

    @Mock
    private AgentWorkflowMapper workflowMapper;

    private AgentWorkflowServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AgentWorkflowServiceImpl(workflowMapper, new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createCopiesTemplateGraphSpecWithDefaults() {
        authenticate();
        when(workflowMapper.selectCount(any())).thenReturn(0L);
        when(workflowMapper.insert(any(AgentWorkflow.class))).thenReturn(1);

        service.create(createRequest());

        ArgumentCaptor<AgentWorkflow> captor = ArgumentCaptor.forClass(AgentWorkflow.class);
        verify(workflowMapper).insert(captor.capture());
        AgentWorkflow saved = captor.getValue();
        assertThat(saved.getCode()).isEqualTo("it_chat_copy");
        assertThat(saved.getStatus()).isEqualTo("DRAFT");
        assertThat(saved.getVersion()).isEqualTo(1);
        assertThat(saved.getTimeoutSeconds()).isEqualTo(120);
        assertThat(saved.getMaxRetries()).isEqualTo(1);
        assertThat(saved.getCreatedBy()).isEqualTo(9L);
        assertThat(saved.getGraphSpec()).contains("intent", "retrieve", "ticket_context", "finalize");
    }

    @Test
    void createRejectsDuplicateCode() {
        authenticate();
        when(workflowMapper.selectCount(any())).thenReturn(1L);

        BizException ex = catchThrowableOfType(() -> service.create(createRequest()), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DUPLICATE_KEY);
        verify(workflowMapper, never()).insert(any(AgentWorkflow.class));
    }

    @Test
    void createRejectsUnknownTemplate() {
        authenticate();
        WorkflowCreateRequest request = createRequest();
        request.setTemplate("CUSTOM");

        BizException ex = catchThrowableOfType(() -> service.create(request), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PARAM_INVALID);
        verify(workflowMapper, never()).insert(any(AgentWorkflow.class));
    }

    @Test
    void changeStatusRejectsIllegalTransition() {
        AgentWorkflow workflow = workflow("DRAFT");
        when(workflowMapper.selectById(1L)).thenReturn(workflow);

        BizException ex = catchThrowableOfType(
                () -> service.changeStatus(1L, statusRequest("DISABLED")), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
        verify(workflowMapper, never()).updateById(any(AgentWorkflow.class));
    }

    @Test
    void changeStatusPublishesDraft() {
        AgentWorkflow workflow = workflow("DRAFT");
        when(workflowMapper.selectById(1L)).thenReturn(workflow);
        when(workflowMapper.updateById(any(AgentWorkflow.class))).thenReturn(1);

        service.changeStatus(1L, statusRequest("PUBLISHED"));

        assertThat(workflow.getStatus()).isEqualTo("PUBLISHED");
        verify(workflowMapper).updateById(workflow);
    }

    @Test
    void detailReturnsGraphSpecAndMissingWorkflowIsNotFound() {
        AgentWorkflow workflow = workflow("PUBLISHED");
        workflow.setGraphSpec("{\"nodes\":[{\"name\":\"intent\"}]}");
        when(workflowMapper.selectById(1L)).thenReturn(workflow);
        when(workflowMapper.selectById(2L)).thenReturn(null);

        WorkflowDetailVO detail = service.detail(1L);
        BizException ex = catchThrowableOfType(() -> service.detail(2L), BizException.class);

        assertThat(detail.graphSpec()).isNotNull();
        assertThat(detail.graphSpec().get("nodes").get(0).get("name").asText()).isEqualTo("intent");
        assertThat(detail.status()).isEqualTo("PUBLISHED");
        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    private WorkflowCreateRequest createRequest() {
        WorkflowCreateRequest request = new WorkflowCreateRequest();
        request.setCode("it_chat_copy");
        request.setName("IT 知识问答副本");
        request.setDescription("按内置模板创建");
        request.setTemplate("chat");
        return request;
    }

    private WorkflowStatusRequest statusRequest(String status) {
        WorkflowStatusRequest request = new WorkflowStatusRequest();
        request.setStatus(status);
        return request;
    }

    private AgentWorkflow workflow(String status) {
        AgentWorkflow workflow = new AgentWorkflow();
        workflow.setId(1L);
        workflow.setCode("it_chat");
        workflow.setName("IT 知识问答");
        workflow.setStatus(status);
        workflow.setVersion(1);
        workflow.setTimeoutSeconds(120);
        workflow.setMaxRetries(1);
        return workflow;
    }

    private void authenticate() {
        LoginUser user = new LoginUser();
        user.setUserId(9L);
        user.setStatus(1);
        user.setPermissions(new LinkedHashSet<>(Set.of("agent:workflow:manage")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }
}
