package com.northstar.it.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.ai.entity.AiSuggestion;
import com.northstar.it.ai.entity.AiTask;
import com.northstar.it.ai.enums.AiSuggestionType;
import com.northstar.it.ai.event.AiEvents;
import com.northstar.it.ai.mapper.AiSuggestionMapper;
import com.northstar.it.ai.vo.AiTaskVO;
import com.northstar.it.ai.vo.SuggestionVO;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonTriageRequest;
import com.northstar.it.common.integration.dto.PythonTriageResponse;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.common.web.TraceContext;
import com.northstar.it.notification.event.DomainEventPublisher;
import com.northstar.it.ticket.dto.TicketCommentRequest;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.mapper.SysTicketMapper;
import com.northstar.it.ticket.service.TicketCommentService;
import com.northstar.it.ticket.service.TicketService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 工单 AI 分析实现。
 *
 * <p>分诊执行不开启事务：调用 Python 时不得持有数据库事务，建议写入与任务状态更新各自提交。
 * 越权与工单不存在由 {@link TicketService#getVisibleTicket} 统一处理（40302 / 40401）。</p>
 */
@Service
public class TicketAiServiceImpl implements TicketAiService {

    private static final Logger log = LoggerFactory.getLogger(TicketAiServiceImpl.class);

    private static final Duration REUSE_WINDOW = Duration.ofHours(1);
    private static final int MAX_ERROR_LENGTH = 1000;
    private static final int MAX_COMMENT_LENGTH = 2000;

    private final SysTicketMapper ticketMapper;
    private final AiSuggestionMapper suggestionMapper;
    private final AiTaskService taskService;
    private final TicketService ticketService;
    private final TicketCommentService commentService;
    private final PythonClient pythonClient;
    private final DomainEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    public TicketAiServiceImpl(SysTicketMapper ticketMapper, AiSuggestionMapper suggestionMapper,
            AiTaskService taskService, TicketService ticketService, TicketCommentService commentService,
            PythonClient pythonClient, DomainEventPublisher eventPublisher, ObjectMapper objectMapper) {
        this.ticketMapper = ticketMapper;
        this.suggestionMapper = suggestionMapper;
        this.taskService = taskService;
        this.ticketService = ticketService;
        this.commentService = commentService;
        this.pythonClient = pythonClient;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public AiTaskVO analyze(Long ticketId) {
        SysTicket ticket = ticketService.getVisibleTicket(ticketId);
        Long existingTaskId = findRecentUnadoptedClassifyTaskId(ticketId);
        if (existingTaskId != null) {
            AiTask existing = taskService.findById(existingTaskId);
            if (existing != null) {
                log.info("复用 1 小时内未采纳的分类建议 ticketId={} taskId={}", ticketId, existingTaskId);
                return taskService.toVO(existing);
            }
        }
        AiTask task = taskService.createTicketTriageTask(ticketId, requestPayload(ticketId, "MANUAL"));
        eventPublisher.publishAfterCommit(
                AiEvents.ticketAiRequested(task.getId(), ticketId, ticket.getApplicantId()));
        return taskService.toVO(task);
    }

    @Override
    public List<SuggestionVO> suggestions(Long ticketId) {
        ticketService.getVisibleTicket(ticketId);
        List<AiSuggestion> records = suggestionMapper.selectList(Wrappers.<AiSuggestion>lambdaQuery()
                .eq(AiSuggestion::getTicketId, ticketId)
                .orderByDesc(AiSuggestion::getCreatedAt)
                .orderByDesc(AiSuggestion::getId));
        if (records == null || records.isEmpty()) {
            return List.of();
        }
        return records.stream().map(this::toVO).toList();
    }

    @Override
    @Transactional
    public SuggestionVO adopt(Long ticketId, Long suggestionId) {
        ticketService.getVisibleTicket(ticketId);
        LoginUser user = SecurityUtils.currentUser();
        AiSuggestion suggestion = suggestionId == null ? null : suggestionMapper.selectById(suggestionId);
        if (suggestion == null || !ticketId.equals(suggestion.getTicketId())) {
            throw new BizException(ErrorCode.NOT_FOUND, "AI 建议不存在");
        }
        if (suggestion.getAdopted() != null && suggestion.getAdopted() == 1) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "该建议已被采纳");
        }
        JsonNode content = parseContent(suggestion.getContent());
        if (AiSuggestionType.CLASSIFY.name().equals(suggestion.getType())) {
            ticketService.applyAiClassification(ticketId, text(content, "suggestedPriority"),
                    text(content, "issueCategory"), text(content, "reason"));
        } else if (AiSuggestionType.DIAGNOSIS.name().equals(suggestion.getType())) {
            TicketCommentRequest request = new TicketCommentRequest();
            request.setContent(truncate(diagnosisSummary(content), MAX_COMMENT_LENGTH));
            request.setInternal(true);
            commentService.create(ticketId, request);
        } else {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "该类型建议暂不支持一键采纳");
        }

        LocalDateTime now = LocalDateTime.now();
        suggestionMapper.update(null, Wrappers.<AiSuggestion>lambdaUpdate()
                .eq(AiSuggestion::getId, suggestion.getId())
                .eq(AiSuggestion::getAdopted, 0)
                .set(AiSuggestion::getAdopted, 1)
                .set(AiSuggestion::getAdoptedBy, user.getUserId())
                .set(AiSuggestion::getAdoptedAt, now));
        suggestion.setAdopted(1);
        suggestion.setAdoptedBy(user.getUserId());
        suggestion.setAdoptedAt(now);
        return toVO(suggestion);
    }

    @Override
    public void executeTriage(AiTask task) {
        SysTicket ticket = task == null || task.getBizId() == null ? null
                : ticketMapper.selectById(task.getBizId());
        if (ticket == null) {
            log.info("工单不存在或已删除，任务标记失败 taskId={}", task == null ? null : task.getId());
            taskService.markFailed(task, "工单不存在或已删除");
            return;
        }
        taskService.markRunning(task);
        long startedAt = System.currentTimeMillis();
        PythonTriageResponse response;
        try {
            response = pythonClient.triage(new PythonTriageRequest(ticket.getId(), ticket.getTitle(),
                    ticket.getDescription(), ticket.getType(), currentTraceId()));
        } catch (RuntimeException ex) {
            long latencyMs = System.currentTimeMillis() - startedAt;
            taskService.markFailed(task, errorSummary(ex, "AI 分诊调用失败"));
            log.warn("工单 AI 分诊失败 taskId={} ticketId={} latencyMs={} error={}", task.getId(),
                    ticket.getId(), latencyMs, ex.getClass().getSimpleName());
            throw ex;
        }
        if (response == null) {
            taskService.markFailed(task, "AI 服务未返回分诊结果");
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务暂不可用");
        }
        long latencyMs = response.latencyMs() == null ? System.currentTimeMillis() - startedAt
                : response.latencyMs();
        AiSuggestion suggestion = new AiSuggestion();
        suggestion.setTicketId(ticket.getId());
        suggestion.setTaskId(task.getId());
        suggestion.setType(AiSuggestionType.CLASSIFY.name());
        suggestion.setContent(toJson(classifyContent(response)));
        suggestion.setConfidence(confidenceOf(response.confidence()));
        suggestion.setAdopted(0);
        suggestion.setCreatedAt(LocalDateTime.now());
        suggestionMapper.insert(suggestion);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("suggestionId", suggestion.getId());
        result.put("suggestedType", response.suggestedType());
        result.put("suggestedPriority", response.suggestedPriority());
        result.put("issueCategory", response.issueCategory());
        result.put("degraded", Boolean.TRUE.equals(response.degraded()));
        taskService.markSuccess(task, result, response.modelName(), latencyMs);
    }

    @Override
    public Long findRecentUnadoptedClassifyTaskId(Long ticketId) {
        if (ticketId == null) {
            return null;
        }
        List<AiSuggestion> recent = suggestionMapper.selectList(Wrappers.<AiSuggestion>lambdaQuery()
                .eq(AiSuggestion::getTicketId, ticketId)
                .eq(AiSuggestion::getType, AiSuggestionType.CLASSIFY.name())
                .eq(AiSuggestion::getAdopted, 0)
                .ge(AiSuggestion::getCreatedAt, LocalDateTime.now().minus(REUSE_WINDOW))
                .orderByDesc(AiSuggestion::getId)
                .last("LIMIT 1"));
        if (recent == null || recent.isEmpty()) {
            return null;
        }
        return recent.get(0).getTaskId();
    }

    private Map<String, Object> requestPayload(Long ticketId, String source) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ticketId", ticketId);
        payload.put("source", source);
        return payload;
    }

    private Map<String, Object> classifyContent(PythonTriageResponse response) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("suggestedType", response.suggestedType());
        content.put("suggestedPriority", response.suggestedPriority());
        content.put("issueCategory", response.issueCategory());
        content.put("reason", response.reason());
        return content;
    }

    private SuggestionVO toVO(AiSuggestion suggestion) {
        return new SuggestionVO(suggestion.getId(), suggestion.getType(),
                parseContent(suggestion.getContent()), suggestion.getConfidence(),
                suggestion.getAdopted() != null && suggestion.getAdopted() == 1,
                suggestion.getCreatedAt());
    }

    private String diagnosisSummary(JsonNode content) {
        String summary = text(content, "summary");
        if (!StringUtils.hasText(summary)) {
            summary = text(content, "advice");
        }
        if (!StringUtils.hasText(summary)) {
            summary = text(content, "reason");
        }
        if (!StringUtils.hasText(summary)) {
            summary = content == null ? "无详细说明" : content.toString();
        }
        return "AI 诊断建议：" + summary;
    }

    private static String text(JsonNode content, String field) {
        if (content == null) {
            return null;
        }
        JsonNode node = content.path(field);
        return node.isTextual() ? node.asText() : null;
    }

    private JsonNode parseContent(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException ex) {
            log.warn("AI 建议内容无法解析为 JSON");
            return null;
        }
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "AI 建议内容序列化失败");
        }
    }

    /**
     * 置信度限制在 0-1 并保留三位小数，与 DECIMAL(4,3) 对齐。
     */
    private static BigDecimal confidenceOf(Double confidence) {
        if (confidence == null) {
            return null;
        }
        double clamped = Math.min(1D, Math.max(0D, confidence));
        return BigDecimal.valueOf(clamped).setScale(3, RoundingMode.HALF_UP);
    }

    private static String currentTraceId() {
        String traceId = TraceContext.currentTraceId();
        return StringUtils.hasText(traceId) ? traceId : TraceContext.generate();
    }

    private static String errorSummary(RuntimeException ex, String fallback) {
        String message = ex.getMessage() == null ? "" : ex.getMessage().replaceAll("[\\r\\n]", " ").trim();
        if (message.isEmpty()) {
            message = fallback;
        }
        return message.length() > MAX_ERROR_LENGTH ? message.substring(0, MAX_ERROR_LENGTH) : message;
    }

    private static String truncate(String value, int max) {
        String text = value == null ? "" : value.trim();
        return text.length() > max ? text.substring(0, max) : text;
    }
}
