package com.northstar.it.agent.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.agent.domain.WorkflowTemplate;
import com.northstar.it.agent.dto.WorkflowCreateRequest;
import com.northstar.it.agent.dto.WorkflowStatusRequest;
import com.northstar.it.agent.dto.WorkflowUpdateRequest;
import com.northstar.it.agent.entity.AgentWorkflow;
import com.northstar.it.agent.enums.WorkflowStatus;
import com.northstar.it.agent.mapper.AgentWorkflowMapper;
import com.northstar.it.agent.vo.WorkflowDetailVO;
import com.northstar.it.agent.vo.WorkflowVO;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 工作流定义管理实现：创建时复制内置模板的图结构，状态只允许 DRAFT → PUBLISHED → DISABLED → PUBLISHED。
 */
@Service
public class AgentWorkflowServiceImpl implements AgentWorkflowService {

    private static final Logger log = LoggerFactory.getLogger(AgentWorkflowServiceImpl.class);

    static final int DEFAULT_TIMEOUT_SECONDS = 120;
    static final int DEFAULT_MAX_RETRIES = 1;

    private final AgentWorkflowMapper workflowMapper;
    private final ObjectMapper objectMapper;

    public AgentWorkflowServiceImpl(AgentWorkflowMapper workflowMapper, ObjectMapper objectMapper) {
        this.workflowMapper = workflowMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<WorkflowVO> list() {
        List<AgentWorkflow> workflows = workflowMapper.selectList(
                Wrappers.<AgentWorkflow>lambdaQuery().orderByAsc(AgentWorkflow::getCode));
        if (workflows == null || workflows.isEmpty()) {
            return List.of();
        }
        return workflows.stream()
                .sorted(Comparator.comparing(AgentWorkflow::getCode,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(this::toVO)
                .toList();
    }

    @Override
    public WorkflowDetailVO detail(Long id) {
        AgentWorkflow workflow = requireWorkflow(id);
        return new WorkflowDetailVO(workflow.getId(), workflow.getCode(), workflow.getName(),
                workflow.getDescription(), workflow.getStatus(), workflow.getVersion(),
                workflow.getTimeoutSeconds(), workflow.getMaxRetries(),
                parseGraphSpec(workflow.getGraphSpec()),
                workflow.getCreatedAt(), workflow.getUpdatedAt());
    }

    @Override
    public WorkflowVO create(WorkflowCreateRequest request) {
        WorkflowTemplate template = WorkflowTemplate.parse(request.getTemplate());
        LoginUser user = SecurityUtils.currentUser();
        String code = request.getCode().trim();
        Long exists = workflowMapper.selectCount(
                Wrappers.<AgentWorkflow>lambdaQuery().eq(AgentWorkflow::getCode, code));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.DUPLICATE_KEY, "工作流编码已存在");
        }

        LocalDateTime now = LocalDateTime.now();
        AgentWorkflow workflow = new AgentWorkflow();
        workflow.setCode(code);
        workflow.setName(StringUtils.hasText(request.getName()) ? request.getName().trim()
                : template.getDisplayName());
        workflow.setDescription(StringUtils.hasText(request.getDescription())
                ? request.getDescription().trim() : template.getDescription());
        workflow.setVersion(1);
        workflow.setGraphSpec(template.getGraphSpec());
        workflow.setStatus(WorkflowStatus.DRAFT.name());
        workflow.setTimeoutSeconds(DEFAULT_TIMEOUT_SECONDS);
        workflow.setMaxRetries(DEFAULT_MAX_RETRIES);
        workflow.setCreatedBy(user.getUserId());
        workflow.setDeleted(0);
        workflow.setCreatedAt(now);
        try {
            workflowMapper.insert(workflow);
        } catch (DuplicateKeyException ex) {
            // 并发创建时预检查可能同时通过，唯一约束是最后防线
            throw new BizException(ErrorCode.DUPLICATE_KEY, "工作流编码已存在");
        }
        return toVO(workflow);
    }

    @Override
    public void update(Long id, WorkflowUpdateRequest request) {
        AgentWorkflow workflow = requireWorkflow(id);
        if (StringUtils.hasText(request.getName())) {
            workflow.setName(request.getName().trim());
        }
        if (request.getDescription() != null) {
            workflow.setDescription(request.getDescription().trim());
        }
        if (request.getTimeoutSeconds() != null) {
            workflow.setTimeoutSeconds(request.getTimeoutSeconds());
        }
        if (request.getMaxRetries() != null) {
            workflow.setMaxRetries(request.getMaxRetries());
        }
        workflowMapper.updateById(workflow);
    }

    @Override
    public void changeStatus(Long id, WorkflowStatusRequest request) {
        AgentWorkflow workflow = requireWorkflow(id);
        WorkflowStatus current = WorkflowStatus.parse(workflow.getStatus());
        WorkflowStatus target = WorkflowStatus.parse(request.getStatus());
        if (!current.canTransitionTo(target)) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "非法状态流转：" + current.name() + " → " + target.name());
        }
        workflow.setStatus(target.name());
        workflowMapper.updateById(workflow);
    }

    private AgentWorkflow requireWorkflow(Long id) {
        AgentWorkflow workflow = id == null ? null : workflowMapper.selectById(id);
        if (workflow == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "工作流不存在");
        }
        return workflow;
    }

    /**
     * 图结构以 JSON 保存；历史数据损坏时降级为 null，避免列表/详情整体不可用。
     */
    private JsonNode parseGraphSpec(String graphSpec) {
        if (!StringUtils.hasText(graphSpec)) {
            return null;
        }
        try {
            return objectMapper.readTree(graphSpec);
        } catch (JsonProcessingException ex) {
            log.warn("工作流图结构无法解析，已降级为 null");
            return null;
        }
    }

    private WorkflowVO toVO(AgentWorkflow workflow) {
        return new WorkflowVO(workflow.getId(), workflow.getCode(), workflow.getName(),
                workflow.getDescription(), workflow.getStatus(), workflow.getVersion(),
                workflow.getTimeoutSeconds(), workflow.getMaxRetries(),
                workflow.getCreatedAt(), workflow.getUpdatedAt());
    }
}
