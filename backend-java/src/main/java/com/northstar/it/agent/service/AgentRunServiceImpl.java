package com.northstar.it.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.agent.domain.AgentRunNumberGenerator;
import com.northstar.it.agent.dto.RunQuery;
import com.northstar.it.agent.dto.RunTriggerRequest;
import com.northstar.it.agent.entity.AgentWorkflow;
import com.northstar.it.agent.entity.AgentWorkflowRun;
import com.northstar.it.agent.entity.AgentWorkflowRunStep;
import com.northstar.it.agent.enums.RunStatus;
import com.northstar.it.agent.enums.TriggerType;
import com.northstar.it.agent.enums.WorkflowStatus;
import com.northstar.it.agent.mapper.AgentWorkflowMapper;
import com.northstar.it.agent.mapper.AgentWorkflowRunMapper;
import com.northstar.it.agent.mapper.AgentWorkflowRunStepMapper;
import com.northstar.it.agent.vo.RunDetailVO;
import com.northstar.it.agent.vo.RunListItemVO;
import com.northstar.it.agent.vo.RunStepVO;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonAgentRunRequest;
import com.northstar.it.common.integration.dto.PythonChatStep;
import com.northstar.it.common.integration.dto.PythonUserContext;
import com.northstar.it.common.security.InternalTokenProperties;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.common.web.TraceContext;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 运行记录服务实现。
 *
 * <p>状态语义：{@code startRun} 创建 RUNNING（同步对话调用），{@code trigger} 通过 startRun 创建后
 * 立即回退为 PENDING（异步执行，终态由 Python 回写）。异步运行的 {@code started_at} 记录提交时间，
 * 用于耗时兜底与排障。</p>
 */
@Service
public class AgentRunServiceImpl implements AgentRunService {

    private static final Logger log = LoggerFactory.getLogger(AgentRunServiceImpl.class);

    static final int MAX_NO_RETRY = 3;
    static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_ERROR_LENGTH = 1000;
    private static final int MAX_NODE_NAME_LENGTH = 64;
    private static final String DEFAULT_NODE_TYPE = "LLM";
    private static final String NODE_STATUS_SUCCESS = "SUCCESS";
    private static final String CALLBACK_PATH = "/internal/v1/agent/runs";

    private final AgentWorkflowMapper workflowMapper;
    private final AgentWorkflowRunMapper runMapper;
    private final AgentWorkflowRunStepMapper stepMapper;
    private final AgentRunNumberGenerator numberGenerator;
    private final PythonClient pythonClient;
    private final InternalTokenProperties internalTokenProperties;
    private final ObjectMapper objectMapper;

    public AgentRunServiceImpl(AgentWorkflowMapper workflowMapper, AgentWorkflowRunMapper runMapper,
            AgentWorkflowRunStepMapper stepMapper, AgentRunNumberGenerator numberGenerator,
            PythonClient pythonClient, InternalTokenProperties internalTokenProperties,
            ObjectMapper objectMapper) {
        this.workflowMapper = workflowMapper;
        this.runMapper = runMapper;
        this.stepMapper = stepMapper;
        this.numberGenerator = numberGenerator;
        this.pythonClient = pythonClient;
        this.internalTokenProperties = internalTokenProperties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String startRun(String workflowCode, String triggerType, Long triggerUserId, String bizType,
            Long bizId, Map<String, Object> input) {
        AgentWorkflow workflow = findPublishedWorkflow(workflowCode);
        LocalDateTime now = LocalDateTime.now();
        AgentWorkflowRun run = new AgentWorkflowRun();
        run.setWorkflowId(workflow.getId());
        run.setWorkflowVersion(workflow.getVersion() == null ? 1 : workflow.getVersion());
        run.setTriggerType(StringUtils.hasText(triggerType) ? triggerType : TriggerType.API.name());
        run.setTriggerUserId(triggerUserId);
        run.setBizType(bizType);
        run.setBizId(bizId);
        run.setInputPayload(toJson(input));
        run.setStatus(RunStatus.RUNNING.name());
        run.setTraceId(currentTraceId());
        run.setStartedAt(now);
        run.setCreatedAt(now);
        insertWithRetry(run);
        return run.getRunNo();
    }

    @Override
    @Transactional
    public void completeRun(String runNo, String status, Map<String, Object> output, String errorMessage,
            Long durationMs, List<PythonChatStep> steps) {
        AgentWorkflowRun run = findByRunNo(runNo);
        if (RunStatus.isTerminal(run.getStatus())) {
            log.info("运行已是终态，忽略回写 runNo={} status={}", runNo, run.getStatus());
            return;
        }
        RunStatus target = RunStatus.parse(status);
        LocalDateTime now = LocalDateTime.now();
        run.setStatus(target.name());
        if (StringUtils.hasText(errorMessage)) {
            run.setErrorMessage(truncate(errorMessage, MAX_ERROR_LENGTH));
        }
        if (target.isTerminal()) {
            run.setFinishedAt(now);
            if (durationMs != null) {
                run.setDurationMs(toIntMillis(durationMs));
            } else if (run.getStartedAt() != null) {
                run.setDurationMs(toIntMillis(
                        Duration.between(run.getStartedAt(), now).toMillis()));
            }
        }
        if (output != null && !output.isEmpty()) {
            run.setOutputPayload(toJson(output));
        }
        runMapper.updateById(run);
        appendSteps(run.getId(), steps, now);
    }

    @Override
    public String trigger(Long workflowId, RunTriggerRequest request) {
        AgentWorkflow workflow = workflowId == null ? null : workflowMapper.selectById(workflowId);
        if (workflow == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "工作流不存在");
        }
        if (!WorkflowStatus.PUBLISHED.name().equals(workflow.getStatus())) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "工作流未发布，无法触发运行");
        }
        LoginUser user = SecurityUtils.currentUser();
        Map<String, Object> input = request.getInput() == null ? Map.of() : request.getInput();
        String runNo = startRun(workflow.getCode(), TriggerType.USER.name(), user.getUserId(),
                request.getBizType(), request.getBizId(), input);

        // 异步运行：Python 收到请求前状态为 PENDING，终态与耗时由回调写入
        AgentWorkflowRun run = findByRunNo(runNo);
        run.setStatus(RunStatus.PENDING.name());
        run.setInputPayload(toJson(input));
        run.setBizType(request.getBizType());
        run.setBizId(request.getBizId());
        runMapper.updateById(run);

        PythonAgentRunRequest payload = new PythonAgentRunRequest(workflow.getCode(), input,
                userContext(user), run.getTraceId(), runNo, callbackUrl(),
                workflow.getTimeoutSeconds());
        try {
            pythonClient.triggerAgentRun(payload);
        } catch (RuntimeException ex) {
            log.warn("触发工作流失败 runNo={} error={}", runNo, ex.getClass().getSimpleName());
            markFailed(run, ex.getMessage());
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "工作流触发失败，请稍后重试");
        }
        return runNo;
    }

    @Override
    public PageResult<RunListItemVO> page(RunQuery query) {
        long pageNum = Math.max(1, query.getPageNum());
        long pageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, query.getPageSize()));
        QueryWrapper<AgentWorkflowRun> wrapper = Wrappers.query();
        if (StringUtils.hasText(query.getWorkflowCode())) {
            AgentWorkflow workflow = workflowMapper.selectOne(Wrappers.<AgentWorkflow>lambdaQuery()
                    .eq(AgentWorkflow::getCode, query.getWorkflowCode().trim()));
            if (workflow == null) {
                return PageResult.of(List.of(), 0, pageNum, pageSize);
            }
            wrapper.eq("workflow_id", workflow.getId());
        }
        if (StringUtils.hasText(query.getStatus())) {
            wrapper.eq("status", RunStatus.parse(query.getStatus()).name());
        }
        if (StringUtils.hasText(query.getBizType())) {
            wrapper.eq("biz_type", query.getBizType().trim());
        }
        if (query.getBizId() != null) {
            wrapper.eq("biz_id", query.getBizId());
        }
        if (query.getStartTime() != null) {
            wrapper.ge("created_at", query.getStartTime());
        }
        if (query.getEndTime() != null) {
            wrapper.lt("created_at", query.getEndTime());
        }
        wrapper.orderByDesc("id");

        IPage<AgentWorkflowRun> result = runMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<AgentWorkflowRun> records = result.getRecords() == null ? List.of() : result.getRecords();
        Map<Long, AgentWorkflow> workflows = loadWorkflows(records);
        List<RunListItemVO> items = records.stream()
                .map(run -> toListItem(run, workflows.get(run.getWorkflowId())))
                .toList();
        return PageResult.of(items, result.getTotal(), pageNum, pageSize);
    }

    @Override
    public RunDetailVO detail(String runNo) {
        AgentWorkflowRun run = findByRunNo(runNo);
        AgentWorkflow workflow = run.getWorkflowId() == null ? null
                : workflowMapper.selectById(run.getWorkflowId());
        return new RunDetailVO(run.getId(), run.getRunNo(),
                workflow == null ? null : workflow.getCode(),
                workflow == null ? null : workflow.getName(),
                run.getWorkflowVersion(), run.getTriggerType(), run.getTriggerUserId(),
                run.getBizType(), run.getBizId(), run.getStatus(), run.getCurrentNode(),
                run.getErrorMessage(), run.getTraceId(),
                parseJson(run.getInputPayload()), parseJson(run.getOutputPayload()),
                run.getStartedAt(), run.getFinishedAt(), run.getDurationMs(), run.getCreatedAt());
    }

    @Override
    public List<RunStepVO> steps(String runNo) {
        AgentWorkflowRun run = findByRunNo(runNo);
        List<AgentWorkflowRunStep> records = stepMapper.selectList(
                Wrappers.<AgentWorkflowRunStep>lambdaQuery()
                        .eq(AgentWorkflowRunStep::getRunId, run.getId())
                        .orderByAsc(AgentWorkflowRunStep::getSeq)
                        .orderByAsc(AgentWorkflowRunStep::getId));
        if (records == null || records.isEmpty()) {
            return List.of();
        }
        return records.stream()
                .map(step -> new RunStepVO(step.getNodeName(), step.getNodeType(), step.getSeq(),
                        step.getStatus(), step.getTokenUsage(), step.getDurationMs(),
                        step.getErrorMessage(), step.getStartedAt(), step.getFinishedAt()))
                .toList();
    }

    private AgentWorkflow findPublishedWorkflow(String workflowCode) {
        if (!StringUtils.hasText(workflowCode)) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "工作流不存在或未发布");
        }
        AgentWorkflow workflow = workflowMapper.selectOne(Wrappers.<AgentWorkflow>lambdaQuery()
                .eq(AgentWorkflow::getCode, workflowCode.trim()));
        if (workflow == null || !WorkflowStatus.PUBLISHED.name().equals(workflow.getStatus())) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "工作流不存在或未发布");
        }
        return workflow;
    }

    /**
     * 编号冲突时重新取号，最多重试 3 次；数据库唯一约束是最后防线。
     */
    private void insertWithRetry(AgentWorkflowRun run) {
        for (int attempt = 1; attempt <= MAX_NO_RETRY; attempt++) {
            run.setId(null);
            run.setRunNo(numberGenerator.next());
            try {
                runMapper.insert(run);
                return;
            } catch (DuplicateKeyException ex) {
                log.warn("运行编号冲突，重新取号 attempt={} runNo={}", attempt, run.getRunNo());
            }
        }
        throw new BizException(ErrorCode.DUPLICATE_KEY, "运行编号生成冲突，请稍后重试");
    }

    private void appendSteps(Long runId, List<PythonChatStep> steps, LocalDateTime now) {
        if (runId == null || steps == null || steps.isEmpty()) {
            return;
        }
        Long existing = stepMapper.selectCount(
                Wrappers.<AgentWorkflowRunStep>lambdaQuery().eq(AgentWorkflowRunStep::getRunId, runId));
        if (existing != null && existing > 0) {
            log.info("运行节点已存在，忽略重复回写 runId={}", runId);
            return;
        }
        List<PythonChatStep> ordered = new ArrayList<>(steps);
        ordered.removeIf(Objects::isNull);
        ordered.sort(Comparator.comparing(PythonChatStep::seq,
                Comparator.nullsLast(Comparator.naturalOrder())));
        int fallbackSeq = 1;
        for (PythonChatStep step : ordered) {
            AgentWorkflowRunStep entity = new AgentWorkflowRunStep();
            entity.setRunId(runId);
            entity.setNodeName(truncate(StringUtils.hasText(step.nodeName()) ? step.nodeName() : "node",
                    MAX_NODE_NAME_LENGTH));
            entity.setNodeType(StringUtils.hasText(step.nodeType()) ? step.nodeType() : DEFAULT_NODE_TYPE);
            entity.setSeq(step.seq() == null ? fallbackSeq : step.seq());
            entity.setStatus(StringUtils.hasText(step.status()) ? step.status() : NODE_STATUS_SUCCESS);
            entity.setDurationMs(step.durationMs() == null ? null : toIntMillis(step.durationMs()));
            entity.setTokenUsage(step.tokenUsage());
            entity.setCreatedAt(now);
            stepMapper.insert(entity);
            fallbackSeq++;
        }
    }

    private void markFailed(AgentWorkflowRun run, String message) {
        LocalDateTime now = LocalDateTime.now();
        run.setStatus(RunStatus.FAILED.name());
        run.setErrorMessage(truncate(StringUtils.hasText(message) ? message : "工作流触发失败",
                MAX_ERROR_LENGTH));
        run.setFinishedAt(now);
        if (run.getStartedAt() != null) {
            run.setDurationMs(toIntMillis(Duration.between(run.getStartedAt(), now).toMillis()));
        }
        runMapper.updateById(run);
    }

    private AgentWorkflowRun findByRunNo(String runNo) {
        AgentWorkflowRun run = StringUtils.hasText(runNo)
                ? runMapper.selectOne(Wrappers.<AgentWorkflowRun>lambdaQuery()
                        .eq(AgentWorkflowRun::getRunNo, runNo.trim()))
                : null;
        if (run == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "运行记录不存在");
        }
        return run;
    }

    private Map<Long, AgentWorkflow> loadWorkflows(List<AgentWorkflowRun> records) {
        Set<Long> ids = new HashSet<>();
        for (AgentWorkflowRun run : records) {
            if (run.getWorkflowId() != null) {
                ids.add(run.getWorkflowId());
            }
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, AgentWorkflow> workflows = new HashMap<>();
        for (AgentWorkflow workflow : workflowMapper.selectBatchIds(ids)) {
            workflows.put(workflow.getId(), workflow);
        }
        return workflows;
    }

    private RunListItemVO toListItem(AgentWorkflowRun run, AgentWorkflow workflow) {
        return new RunListItemVO(run.getId(), run.getRunNo(),
                workflow == null ? null : workflow.getCode(),
                workflow == null ? null : workflow.getName(),
                run.getWorkflowVersion(), run.getTriggerType(), run.getTriggerUserId(),
                run.getBizType(), run.getBizId(), run.getStatus(), run.getCurrentNode(),
                run.getErrorMessage(), run.getTraceId(), run.getStartedAt(), run.getFinishedAt(),
                run.getDurationMs(), run.getCreatedAt());
    }

    private PythonUserContext userContext(LoginUser user) {
        return new PythonUserContext(user.getUserId(), user.getRealName(),
                user.getDepartmentName(), user.getRoleCodes());
    }

    private String callbackUrl() {
        String base = internalTokenProperties.getBaseUrl();
        String normalized = StringUtils.hasText(base) ? base.trim() : "";
        if (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized + CALLBACK_PATH;
    }

    private String currentTraceId() {
        String traceId = TraceContext.currentTraceId();
        return StringUtils.hasText(traceId) ? traceId : TraceContext.generate();
    }

    private String toJson(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new BizException(ErrorCode.PARAM_INVALID, "input/output 摘要无法序列化");
        }
    }

    private JsonNode parseJson(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException ex) {
            log.warn("运行摘要无法解析为 JSON，已降级为 null");
            return null;
        }
    }

    private static int toIntMillis(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, value));
    }

    private static String truncate(String value, int max) {
        String text = value == null ? "" : value.replaceAll("[\\r\\n]", " ").trim();
        return text.length() > max ? text.substring(0, max) : text;
    }
}
