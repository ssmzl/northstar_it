package com.northstar.it.knowledge.service;

import com.northstar.it.knowledge.dto.KnowledgeSearchRequest;
import com.northstar.it.knowledge.vo.KnowledgeSearchResultVO;

public interface KnowledgeSearchService {

    /**
     * 代理 Python RAG 检索；Python 不可用时抛 50302，不返回空列表伪装成功。
     */
    KnowledgeSearchResultVO search(KnowledgeSearchRequest request);
}
