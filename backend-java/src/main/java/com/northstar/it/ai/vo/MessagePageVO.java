package com.northstar.it.ai.vo;

import java.util.List;

/**
 * 消息分页：按 id 倒序取数后反转为正序，hasMore 表示更早的消息是否还有。
 */
public record MessagePageVO(List<MessageVO> list, boolean hasMore) {
}
