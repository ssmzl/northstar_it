package com.northstar.it.knowledge.vo;

import java.util.List;

/**
 * 检索调试响应体（data.list）。
 */
public record KnowledgeSearchResultVO(List<KnowledgeSearchItemVO> list) {
}
