package com.northstar.it.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.knowledge.dto.KnowledgeCategoryCreateRequest;
import com.northstar.it.knowledge.entity.KbCategory;
import com.northstar.it.knowledge.mapper.KbCategoryMapper;
import com.northstar.it.knowledge.mapper.KbDocumentMapper;
import com.northstar.it.knowledge.vo.KnowledgeCategoryNodeVO;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class KnowledgeCategoryServiceImplTest {

    private static final String CACHE_KEY = "northstar:kb:category:tree";

    @Mock
    private KbCategoryMapper categoryMapper;

    @Mock
    private KbDocumentMapper documentMapper;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private KnowledgeCategoryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeCategoryServiceImpl(categoryMapper, documentMapper, redisTemplate,
                new ObjectMapper());
    }

    @Test
    void deleteRejectedWhenChildrenExist() {
        when(categoryMapper.selectById(3L)).thenReturn(category(3L));
        when(categoryMapper.selectCount(any())).thenReturn(1L);

        BizException ex = catchThrowableOfType(() -> service.delete(3L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
        verify(categoryMapper, never()).deleteById(any(Long.class));
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void deleteRejectedWhenDocumentsExist() {
        when(categoryMapper.selectById(3L)).thenReturn(category(3L));
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(documentMapper.selectCount(any())).thenReturn(2L);

        BizException ex = catchThrowableOfType(() -> service.delete(3L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
        assertThat(ex.getMessage()).contains("文档");
        verify(categoryMapper, never()).deleteById(any(Long.class));
    }

    @Test
    void deleteEvictsTreeCache() {
        when(categoryMapper.selectById(3L)).thenReturn(category(3L));
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(documentMapper.selectCount(any())).thenReturn(0L);

        service.delete(3L);

        verify(categoryMapper).deleteById(3L);
        verify(redisTemplate).delete(CACHE_KEY);
    }

    @Test
    void createRejectedWhenCodeDuplicated() {
        when(categoryMapper.selectCount(any())).thenReturn(1L);
        KnowledgeCategoryCreateRequest request = new KnowledgeCategoryCreateRequest();
        request.setName("网络");
        request.setCode("NETWORK");

        BizException ex = catchThrowableOfType(() -> service.create(request), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
        verify(categoryMapper, never()).insert(any(KbCategory.class));
    }

    @Test
    void createRejectedWhenParentMissing() {
        when(categoryMapper.selectById(9L)).thenReturn(null);
        KnowledgeCategoryCreateRequest request = new KnowledgeCategoryCreateRequest();
        request.setName("网络");
        request.setCode("NETWORK");
        request.setParentId(9L);

        BizException ex = catchThrowableOfType(() -> service.create(request), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void treeCachesEmptyResultWithShortTtl() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(CACHE_KEY)).thenReturn(null);
        when(categoryMapper.selectList(any())).thenReturn(List.of());

        List<KnowledgeCategoryNodeVO> tree = service.tree();

        assertThat(tree).isEmpty();
        verify(valueOperations).set(CACHE_KEY, "[]", Duration.ofSeconds(60));
    }

    @Test
    void treeReturnsCachedPayload() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(CACHE_KEY)).thenReturn(
                "[{\"id\":1,\"parentId\":0,\"name\":\"网络\",\"code\":\"NETWORK\",\"sort\":1,"
                        + "\"status\":1,\"children\":[]}]");

        List<KnowledgeCategoryNodeVO> tree = service.tree();

        assertThat(tree).hasSize(1);
        assertThat(tree.get(0).getCode()).isEqualTo("NETWORK");
        verify(categoryMapper, never()).selectList(any());
    }

    private KbCategory category(Long id) {
        KbCategory category = new KbCategory();
        category.setId(id);
        category.setParentId(0L);
        category.setName("网络");
        category.setCode("NETWORK");
        category.setSort(1);
        category.setStatus(1);
        return category;
    }
}
