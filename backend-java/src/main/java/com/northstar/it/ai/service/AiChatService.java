package com.northstar.it.ai.service;

import com.northstar.it.ai.dto.SendMessageRequest;
import com.northstar.it.ai.vo.SendMessageVO;

/**
 * AI 同步问答：保存用户消息 → 调用 Python /chat → 保存助手消息并记录工作流运行。
 * AI 不可用时返回 50301，不写入助手消息，不生成编造回答。
 */
public interface AiChatService {

    SendMessageVO sendMessage(Long conversationId, SendMessageRequest request);
}
