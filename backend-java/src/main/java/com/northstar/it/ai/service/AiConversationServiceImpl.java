package com.northstar.it.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.ai.dto.ConversationCreateRequest;
import com.northstar.it.ai.entity.AiConversation;
import com.northstar.it.ai.entity.AiMessage;
import com.northstar.it.ai.enums.AiConversationMode;
import com.northstar.it.ai.mapper.AiConversationMapper;
import com.northstar.it.ai.mapper.AiMessageMapper;
import com.northstar.it.ai.vo.ConversationVO;
import com.northstar.it.ai.vo.MessagePageVO;
import com.northstar.it.ai.vo.MessageVO;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class AiConversationServiceImpl implements AiConversationService {

    private static final Logger log = LoggerFactory.getLogger(AiConversationServiceImpl.class);

    private static final int MAX_PAGE_SIZE = 100;
    private static final int DEFAULT_MESSAGE_PAGE_SIZE = 20;
    private static final int MAX_MESSAGE_PAGE_SIZE = 50;
    private static final int MAX_TITLE_LENGTH = 200;

    private final AiConversationMapper conversationMapper;
    private final AiMessageMapper messageMapper;
    private final ObjectMapper objectMapper;

    public AiConversationServiceImpl(AiConversationMapper conversationMapper, AiMessageMapper messageMapper,
            ObjectMapper objectMapper) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public ConversationVO create(ConversationCreateRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        AiConversation conversation = new AiConversation();
        conversation.setUserId(user.getUserId());
        conversation.setTitle(StringUtils.hasText(request.getTitle())
                ? truncate(request.getTitle().trim(), MAX_TITLE_LENGTH) : null);
        conversation.setMode(AiConversationMode.parse(request.getMode()).name());
        conversation.setMessageCount(0);
        conversation.setDeleted(0);
        conversation.setCreatedAt(LocalDateTime.now());
        conversationMapper.insert(conversation);
        return toVO(conversation);
    }

    @Override
    public PageResult<ConversationVO> page(long pageNum, long pageSize) {
        LoginUser user = SecurityUtils.currentUser();
        long current = Math.max(1, pageNum);
        long size = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<AiConversation> page = new Page<>(current, size);
        conversationMapper.selectPage(page, Wrappers.<AiConversation>lambdaQuery()
                .eq(AiConversation::getUserId, user.getUserId())
                .orderByDesc(AiConversation::getUpdatedAt)
                .orderByDesc(AiConversation::getId));
        List<ConversationVO> items = page.getRecords() == null ? List.of()
                : page.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(items, page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public ConversationVO detail(Long id) {
        return toVO(getOwned(id));
    }

    @Override
    @Transactional
    public void delete(Long id) {
        AiConversation conversation = getOwned(id);
        conversationMapper.deleteById(conversation.getId());
    }

    @Override
    public MessagePageVO messages(Long conversationId, Long beforeId, Integer pageSize) {
        AiConversation conversation = getOwned(conversationId);
        int size = pageSize == null ? DEFAULT_MESSAGE_PAGE_SIZE
                : Math.min(MAX_MESSAGE_PAGE_SIZE, Math.max(1, pageSize));
        List<AiMessage> records = messageMapper.selectList(Wrappers.<AiMessage>lambdaQuery()
                .eq(AiMessage::getConversationId, conversation.getId())
                .lt(beforeId != null, AiMessage::getId, beforeId)
                .orderByDesc(AiMessage::getId)
                .last("LIMIT " + (size + 1)));
        List<AiMessage> fetched = records == null ? List.of() : records;
        boolean hasMore = fetched.size() > size;
        List<AiMessage> page = new ArrayList<>(hasMore ? fetched.subList(0, size) : fetched);
        // 单页内按时间正序返回，翻页仍以 id 倒序向前取数
        Collections.reverse(page);
        return new MessagePageVO(page.stream().map(this::toMessageVO).toList(), hasMore);
    }

    @Override
    public AiConversation getOwned(Long id) {
        AiConversation conversation = id == null ? null : conversationMapper.selectById(id);
        if (conversation == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        LoginUser user = SecurityUtils.currentUser();
        if (!user.getUserId().equals(conversation.getUserId())) {
            throw new BizException(ErrorCode.DATA_SCOPE_DENIED, "无权访问该会话");
        }
        return conversation;
    }

    private ConversationVO toVO(AiConversation conversation) {
        return new ConversationVO(conversation.getId(), conversation.getTitle(), conversation.getMode(),
                conversation.getMessageCount(), conversation.getLastMessageAt(),
                conversation.getCreatedAt());
    }

    private MessageVO toMessageVO(AiMessage message) {
        return new MessageVO(message.getId(), message.getRole(), message.getContent(),
                parseJson(message.getCitations()), message.getModelName(), message.getPromptTokens(),
                message.getCompletionTokens(), message.getLatencyMs(), message.getCreatedAt());
    }

    private JsonNode parseJson(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException ex) {
            log.warn("消息引用来源无法解析，已降级为 null");
            return null;
        }
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
