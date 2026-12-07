package com.northstar.it.ai.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.ai.entity.AiConversation;
import com.northstar.it.ai.entity.AiMessage;
import com.northstar.it.ai.enums.AiMessageRole;
import com.northstar.it.ai.mapper.AiConversationMapper;
import com.northstar.it.ai.mapper.AiMessageMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 会话消息写入与历史读取。
 *
 * <p>写入使用独立事务（REQUIRES_NEW）：调用方在调用 Python 时不得持有数据库事务，
 * 消息落库必须自己提交，避免远程调用过久占用连接。</p>
 */
@Component
public class AiMessageWriter {

    private static final int TITLE_MAX_LENGTH = 30;

    private final AiMessageMapper messageMapper;
    private final AiConversationMapper conversationMapper;

    public AiMessageWriter(AiMessageMapper messageMapper, AiConversationMapper conversationMapper) {
        this.messageMapper = messageMapper;
        this.conversationMapper = conversationMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AiMessage appendUserMessage(Long conversationId, String content) {
        return append(conversationId, AiMessageRole.USER.name(), content, null, null, null, null, null, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AiMessage appendAssistantMessage(Long conversationId, String content, String citationsJson,
            String modelName, Integer promptTokens, Integer completionTokens, Long latencyMs, String traceId) {
        return append(conversationId, AiMessageRole.ASSISTANT.name(), content, citationsJson, modelName,
                promptTokens, completionTokens, latencyMs, traceId);
    }

    private AiMessage append(Long conversationId, String role, String content, String citationsJson,
            String modelName, Integer promptTokens, Integer completionTokens, Long latencyMs, String traceId) {
        AiMessage message = new AiMessage();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setCitations(citationsJson);
        message.setModelName(modelName);
        message.setPromptTokens(promptTokens);
        message.setCompletionTokens(completionTokens);
        message.setLatencyMs(latencyMs == null ? null : (int) Math.min(Integer.MAX_VALUE, Math.max(0L, latencyMs)));
        message.setTraceId(traceId);
        message.setCreatedAt(LocalDateTime.now());
        messageMapper.insert(message);
        return message;
    }

    /**
     * 最近 N 条消息（含刚保存的用户消息），按 id 正序返回，供 Python 组装多轮上下文。
     */
    public List<AiMessage> recentHistory(Long conversationId, int limit) {
        int size = Math.max(1, limit);
        List<AiMessage> records = messageMapper.selectList(Wrappers.<AiMessage>lambdaQuery()
                .eq(AiMessage::getConversationId, conversationId)
                .orderByDesc(AiMessage::getId)
                .last("LIMIT " + size));
        if (records == null || records.isEmpty()) {
            return List.of();
        }
        List<AiMessage> ordered = new ArrayList<>(records);
        Collections.reverse(ordered);
        return ordered;
    }

    /**
     * 更新会话消息数、最近消息时间，标题为空时用首条用户消息补全。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void updateConversationStats(AiConversation conversation, String titleCandidate, int delta) {
        int increment = Math.max(0, delta);
        LambdaUpdateWrapper<AiConversation> update = Wrappers.lambdaUpdate();
        update.eq(AiConversation::getId, conversation.getId())
                .setSql("message_count = message_count + " + increment)
                .set(AiConversation::getLastMessageAt, LocalDateTime.now());
        if (!StringUtils.hasText(conversation.getTitle()) && StringUtils.hasText(titleCandidate)) {
            update.set(AiConversation::getTitle, truncate(titleCandidate.trim(), TITLE_MAX_LENGTH));
        }
        conversationMapper.update(null, update);
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
