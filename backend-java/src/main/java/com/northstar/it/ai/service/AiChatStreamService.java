package com.northstar.it.ai.service;

import com.northstar.it.ai.dto.SendMessageRequest;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * AI 流式问答：请求线程只做归属校验、限流与返回 emitter，读取 Python 流在独立线程池完成。
 * 异常时先发 error 再发 done，不得只关闭连接。
 */
public interface AiChatStreamService {

    SseEmitter stream(Long conversationId, SendMessageRequest request);
}
