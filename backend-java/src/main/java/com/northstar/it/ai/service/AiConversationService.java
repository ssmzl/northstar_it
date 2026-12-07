package com.northstar.it.ai.service;

import com.northstar.it.ai.dto.ConversationCreateRequest;
import com.northstar.it.ai.entity.AiConversation;
import com.northstar.it.ai.vo.ConversationVO;
import com.northstar.it.ai.vo.MessagePageVO;
import com.northstar.it.common.api.PageResult;

/**
 * AI 会话服务：所有读写都在服务层校验归属，非本人一律 40302。
 */
public interface AiConversationService {

    ConversationVO create(ConversationCreateRequest request);

    PageResult<ConversationVO> page(long pageNum, long pageSize);

    ConversationVO detail(Long id);

    /**
     * 逻辑删除本人会话；不存在 40401，非本人 40302。
     */
    void delete(Long id);

    /**
     * 消息分页：beforeId 向前翻页，结果按时间正序返回。
     */
    MessagePageVO messages(Long conversationId, Long beforeId, Integer pageSize);

    /**
     * 按归属获取会话；不存在 40401，非本人 40302。
     */
    AiConversation getOwned(Long id);
}
