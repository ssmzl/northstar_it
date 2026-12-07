package com.northstar.it.knowledge.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.knowledge.dto.KnowledgeCategoryCreateRequest;
import com.northstar.it.knowledge.dto.KnowledgeCategoryUpdateRequest;
import com.northstar.it.knowledge.entity.KbCategory;
import com.northstar.it.knowledge.entity.KbDocument;
import com.northstar.it.knowledge.mapper.KbCategoryMapper;
import com.northstar.it.knowledge.mapper.KbDocumentMapper;
import com.northstar.it.knowledge.vo.KnowledgeCategoryNodeVO;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 知识分类维护：分类树缓存 10 分钟，空结果短 TTL 占位；增删改在事务提交后删除缓存。
 */
@Service
public class KnowledgeCategoryServiceImpl implements KnowledgeCategoryService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeCategoryServiceImpl.class);

    private static final String CACHE_KEY = "northstar:kb:category:tree";
    private static final Duration CACHE_TTL = Duration.ofMinutes(10);
    private static final Duration EMPTY_CACHE_TTL = Duration.ofSeconds(60);
    private static final long ROOT_PARENT_ID = 0L;

    private final KbCategoryMapper categoryMapper;
    private final KbDocumentMapper documentMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public KnowledgeCategoryServiceImpl(KbCategoryMapper categoryMapper, KbDocumentMapper documentMapper,
            StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.categoryMapper = categoryMapper;
        this.documentMapper = documentMapper;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<KnowledgeCategoryNodeVO> tree() {
        String cached = redisTemplate.opsForValue().get(CACHE_KEY);
        if (cached != null) {
            try {
                return objectMapper.readValue(cached, new TypeReference<List<KnowledgeCategoryNodeVO>>() {
                });
            } catch (Exception ex) {
                log.warn("知识分类缓存反序列化失败，将回源数据库", ex);
                redisTemplate.delete(CACHE_KEY);
            }
        }
        List<KnowledgeCategoryNodeVO> roots = loadTree();
        try {
            Duration ttl = roots.isEmpty() ? EMPTY_CACHE_TTL : CACHE_TTL;
            redisTemplate.opsForValue().set(CACHE_KEY, objectMapper.writeValueAsString(roots), ttl);
        } catch (Exception ex) {
            log.warn("知识分类缓存写入失败", ex);
        }
        return roots;
    }

    @Override
    @Transactional
    public KnowledgeCategoryNodeVO create(KnowledgeCategoryCreateRequest request) {
        Long parentId = request.getParentId() == null ? ROOT_PARENT_ID : request.getParentId();
        if (parentId > 0) {
            getRequired(parentId);
        }
        Long exists = categoryMapper.selectCount(Wrappers.<KbCategory>lambdaQuery()
                .eq(KbCategory::getCode, request.getCode().trim()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "分类编码已存在");
        }
        KbCategory category = new KbCategory();
        category.setParentId(parentId);
        category.setName(request.getName().trim());
        category.setCode(request.getCode().trim());
        category.setSort(request.getSort() == null ? 0 : request.getSort());
        category.setStatus(request.getStatus() == null ? 1 : request.getStatus());
        categoryMapper.insert(category);
        evictAfterCommit();
        return toNode(category);
    }

    @Override
    @Transactional
    public void update(Long id, KnowledgeCategoryUpdateRequest request) {
        KbCategory existing = getRequired(id);
        String code = request.getCode().trim();
        if (!code.equals(existing.getCode())) {
            Long exists = categoryMapper.selectCount(Wrappers.<KbCategory>lambdaQuery()
                    .eq(KbCategory::getCode, code)
                    .ne(KbCategory::getId, id));
            if (exists != null && exists > 0) {
                throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "分类编码已存在");
            }
        }
        KbCategory update = new KbCategory();
        update.setId(id);
        update.setName(request.getName().trim());
        update.setCode(code);
        if (request.getSort() != null) {
            update.setSort(request.getSort());
        }
        if (request.getStatus() != null) {
            update.setStatus(request.getStatus());
        }
        if (request.getParentId() != null && !request.getParentId().equals(existing.getParentId())) {
            update.setParentId(resolveParentId(id, request.getParentId()));
        }
        categoryMapper.updateById(update);
        evictAfterCommit();
    }

    @Override
    @Transactional
    public void delete(Long id) {
        getRequired(id);
        Long children = categoryMapper.selectCount(Wrappers.<KbCategory>lambdaQuery()
                .eq(KbCategory::getParentId, id));
        if (children != null && children > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "存在子分类，无法删除");
        }
        Long documents = documentMapper.selectCount(Wrappers.<KbDocument>lambdaQuery()
                .eq(KbDocument::getCategoryId, id));
        if (documents != null && documents > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "分类下仍有文档，无法删除");
        }
        categoryMapper.deleteById(id);
        evictAfterCommit();
    }

    private List<KnowledgeCategoryNodeVO> loadTree() {
        List<KbCategory> categories = categoryMapper.selectList(Wrappers.<KbCategory>lambdaQuery()
                .orderByAsc(KbCategory::getSort)
                .orderByAsc(KbCategory::getId));
        Map<Long, KnowledgeCategoryNodeVO> nodes = new LinkedHashMap<>();
        for (KbCategory category : categories) {
            KnowledgeCategoryNodeVO node = toNode(category);
            nodes.put(node.getId(), node);
        }
        List<KnowledgeCategoryNodeVO> roots = new ArrayList<>();
        for (KnowledgeCategoryNodeVO node : nodes.values()) {
            KnowledgeCategoryNodeVO parent = nodes.get(node.getParentId());
            if (parent == null) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }

    /**
     * 父分类必须存在，且不能是自身或自身的后代，避免形成环。
     */
    private Long resolveParentId(Long id, Long parentId) {
        if (parentId < ROOT_PARENT_ID) {
            throw new BizException(ErrorCode.PARAM_INVALID, "父分类 ID 不合法");
        }
        if (parentId == ROOT_PARENT_ID) {
            return parentId;
        }
        if (parentId.equals(id)) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "父分类不能是自身");
        }
        getRequired(parentId);
        Map<Long, Long> parentById = new LinkedHashMap<>();
        categoryMapper.selectList(Wrappers.<KbCategory>lambdaQuery()
                .select(KbCategory::getId, KbCategory::getParentId))
                .forEach(item -> parentById.put(item.getId(), item.getParentId()));
        Long cursor = parentId;
        while (cursor != null && cursor > 0) {
            if (cursor.equals(id)) {
                throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "父分类不能是自身的子分类");
            }
            cursor = parentById.get(cursor);
        }
        return parentId;
    }

    private KbCategory getRequired(Long id) {
        if (id == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "分类 ID 不能为空");
        }
        KbCategory category = categoryMapper.selectById(id);
        if (category == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "分类不存在");
        }
        return category;
    }

    private void evictAfterCommit() {
        Runnable task = () -> redisTemplate.delete(CACHE_KEY);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private KnowledgeCategoryNodeVO toNode(KbCategory category) {
        KnowledgeCategoryNodeVO node = new KnowledgeCategoryNodeVO();
        node.setId(category.getId());
        node.setParentId(category.getParentId());
        node.setName(category.getName());
        node.setCode(category.getCode());
        node.setSort(category.getSort());
        node.setStatus(category.getStatus());
        return node;
    }
}
