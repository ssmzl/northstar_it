package com.northstar.it.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonRagChunk;
import com.northstar.it.common.integration.dto.PythonRagSearchRequest;
import com.northstar.it.common.integration.dto.PythonRagSearchResponse;
import com.northstar.it.knowledge.dto.KnowledgeSearchRequest;
import com.northstar.it.knowledge.vo.KnowledgeSearchResultVO;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class KnowledgeSearchServiceImplTest {

    @Mock
    private PythonClient pythonClient;

    @InjectMocks
    private KnowledgeSearchServiceImpl service;

    @Test
    void mapsChunksAndTruncatesSnippet() {
        when(pythonClient.searchRag(any())).thenReturn(new PythonRagSearchResponse(List.of(
                new PythonRagChunk(21L, "VPN 指南", 3, 0.82, "x".repeat(300)))));
        KnowledgeSearchRequest request = new KnowledgeSearchRequest();
        request.setQuery(" VPN 连接不上 ");

        KnowledgeSearchResultVO result = service.search(request);

        assertThat(result.list()).hasSize(1);
        assertThat(result.list().get(0).documentId()).isEqualTo(21L);
        assertThat(result.list().get(0).documentTitle()).isEqualTo("VPN 指南");
        assertThat(result.list().get(0).chunkIndex()).isEqualTo(3);
        assertThat(result.list().get(0).snippet()).hasSize(240);

        ArgumentCaptor<PythonRagSearchRequest> captor = ArgumentCaptor.forClass(PythonRagSearchRequest.class);
        verify(pythonClient).searchRag(captor.capture());
        assertThat(captor.getValue().query()).isEqualTo("VPN 连接不上");
        assertThat(captor.getValue().topK()).isEqualTo(5);
    }

    @Test
    void emptyChunksReturnEmptyList() {
        when(pythonClient.searchRag(any())).thenReturn(new PythonRagSearchResponse(List.of()));
        KnowledgeSearchRequest request = new KnowledgeSearchRequest();
        request.setQuery("VPN");

        assertThat(service.search(request).list()).isEmpty();
    }

    @Test
    void pythonFailurePropagatesDependencyUnavailable() {
        when(pythonClient.searchRag(any()))
                .thenThrow(new BizException(ErrorCode.DEPENDENCY_UNAVAILABLE, "知识检索失败：依赖服务不可用"));
        KnowledgeSearchRequest request = new KnowledgeSearchRequest();
        request.setQuery("VPN");

        BizException ex = catchThrowableOfType(() -> service.search(request), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DEPENDENCY_UNAVAILABLE);
    }
}
