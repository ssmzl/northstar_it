package com.northstar.it.knowledge.service;

import com.northstar.it.knowledge.dto.KnowledgeCategoryCreateRequest;
import com.northstar.it.knowledge.dto.KnowledgeCategoryUpdateRequest;
import com.northstar.it.knowledge.vo.KnowledgeCategoryNodeVO;
import java.util.List;

public interface KnowledgeCategoryService {

    /**
     * 分类树，带 Redis 缓存（空结果短 TTL 占位）。
     */
    List<KnowledgeCategoryNodeVO> tree();

    KnowledgeCategoryNodeVO create(KnowledgeCategoryCreateRequest request);

    void update(Long id, KnowledgeCategoryUpdateRequest request);

    void delete(Long id);
}
