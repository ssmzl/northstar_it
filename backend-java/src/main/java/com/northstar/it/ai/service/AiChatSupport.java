package com.northstar.it.ai.service;

import com.northstar.it.ai.entity.AiMessage;
import com.northstar.it.ai.enums.AiConversationMode;
import com.northstar.it.ai.enums.AiMessageRole;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.dto.PythonChatMessage;
import com.northstar.it.common.integration.dto.PythonChatStep;
import com.northstar.it.common.integration.dto.PythonUserContext;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.web.TraceContext;
import com.northstar.it.agent.service.AgentRunService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 同步与流式问答共用的小工具：运行记录、用户上下文、历史消息转换、模式推导。
 * 运行记录失败不阻断问答：工作流未发布（42201）时只告警。
 */
@Component
public class AiChatSupport {

    private static final Logger log = LoggerFactory.getLogger(AiChatSupport.class);

    static final String WORKFLOW_CODE = "it_chat";
    static final String TRIGGER_TYPE = "USER";
    static final String BIZ_TYPE = "CONVERSATION";
    private static final int MAX_QUESTION_LENGTH = 500;
    private static final int MAX_CONTENT_LENGTH = 2000;

    private final AgentRunService agentRunService;

    public AiChatSupport(AgentRunService agentRunService) {
        this.agentRunService = agentRunService;
    }

    public static String normalizeContent(String content) {
        if (!StringUtils.hasText(content)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "消息内容不能为空");
        }
        String normalized = content.trim();
        if (normalized.length() > MAX_CONTENT_LENGTH) {
            throw new BizException(ErrorCode.PARAM_INVALID, "消息长度不能超过 2000");
        }
        return normalized;
    }

    public String currentTraceId() {
        String traceId = TraceContext.currentTraceId();
        return StringUtils.hasText(traceId) ? traceId : TraceContext.generate();
    }

    /**
     * 创建工作流运行记录；工作流不存在或未发布时返回 null 并告警，不阻断聊天。
     */
    public String startRun(LoginUser user, Long conversationId, String question) {
        try {
            String input = question.length() <= MAX_QUESTION_LENGTH
                    ? question : question.substring(0, MAX_QUESTION_LENGTH);
            return agentRunService.startRun(WORKFLOW_CODE, TRIGGER_TYPE, user.getUserId(), BIZ_TYPE,
                    conversationId, Map.of("question", input));
        } catch (BizException ex) {
            if (ex.getErrorCode() == ErrorCode.BUSINESS_RULE_VIOLATION) {
                log.warn("对话工作流不可用，跳过运行记录 conversationId={}", conversationId);
                return null;
            }
            throw ex;
        }
    }

    public void completeRun(String runNo, String status, Map<String, Object> output, String errorMessage,
            Long latencyMs, List<PythonChatStep> steps) {
        if (!StringUtils.hasText(runNo)) {
            return;
        }
        try {
            agentRunService.completeRun(runNo, status, output, errorMessage, latencyMs, steps);
        } catch (RuntimeException ex) {
            log.warn("回写工作流运行失败 runNo={} status={} error={}", runNo, status,
                    ex.getClass().getSimpleName());
        }
    }

    public void failRun(String runNo, String errorMessage, Long latencyMs) {
        completeRun(runNo, "FAILED", Map.of("degraded", true), errorMessage, latencyMs, null);
    }

    public void cancelRun(String runNo, String reason, Long latencyMs) {
        completeRun(runNo, "CANCELED", Map.of(), reason, latencyMs, null);
    }

    public PythonUserContext userContext(LoginUser user) {
        return new PythonUserContext(user.getUserId(), user.getRealName(), user.getDepartmentName(),
                user.getRoleCodes());
    }

    /**
     * 只把 USER / ASSISTANT 消息传给 Python：系统提示与工具结果由 Python 自行管理。
     */
    public List<PythonChatMessage> toHistory(List<AiMessage> messages) {
        List<PythonChatMessage> history = new ArrayList<>();
        if (messages == null) {
            return history;
        }
        for (AiMessage message : messages) {
            if (message == null || message.getContent() == null) {
                continue;
            }
            if (AiMessageRole.USER.name().equals(message.getRole())) {
                history.add(PythonChatMessage.user(message.getContent()));
            } else if (AiMessageRole.ASSISTANT.name().equals(message.getRole())) {
                history.add(PythonChatMessage.assistant(message.getContent()));
            }
        }
        return history;
    }

    /**
     * 带工单上下文且会话为 AUTO 时切换为 TICKET_ASSIST，其余保持会话模式。
     */
    public String resolveMode(String conversationMode, Long ticketId) {
        AiConversationMode mode = AiConversationMode.parse(conversationMode);
        if (ticketId != null && mode == AiConversationMode.AUTO) {
            return AiConversationMode.TICKET_ASSIST.name();
        }
        return mode.name();
    }
}
