package com.northstar.it.ai.enums;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import java.util.Locale;

/**
 * 会话模式：AUTO 由后端按是否带工单上下文决定，KNOWLEDGE_QA 只做知识问答，TICKET_ASSIST 结合工单排查。
 */
public enum AiConversationMode {

    AUTO,
    KNOWLEDGE_QA,
    TICKET_ASSIST;

    public static AiConversationMode parse(String value) {
        if (value == null || value.isBlank()) {
            return AUTO;
        }
        try {
            return AiConversationMode.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            throw new BizException(ErrorCode.PARAM_INVALID, "会话模式取值非法");
        }
    }
}
