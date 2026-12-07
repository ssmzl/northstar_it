package com.northstar.it.knowledge.service;

import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonRagChunk;
import com.northstar.it.common.integration.dto.PythonRagSearchRequest;
import com.northstar.it.common.integration.dto.PythonRagSearchResponse;
import com.northstar.it.knowledge.dto.KnowledgeSearchRequest;
import com.northstar.it.knowledge.vo.KnowledgeSearchItemVO;
import com.northstar.it.knowledge.vo.KnowledgeSearchResultVO;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 知识检索调试：只做参数透传与结果裁剪，检索本身由 Python + Qdrant 完成。
 */
@Service
public class KnowledgeSearchServiceImpl implements KnowledgeSearchService {

    private static final int DEFAULT_TOP_K = 5;
    private static final int SNIPPET_LENGTH = 240;

    private final PythonClient pythonClient;

    public KnowledgeSearchServiceImpl(PythonClient pythonClient) {
        this.pythonClient = pythonClient;
    }

    @Override
    public KnowledgeSearchResultVO search(KnowledgeSearchRequest request) {
        PythonRagSearchRequest searchRequest = new PythonRagSearchRequest(
                request.getQuery().trim(),
                request.getTopK() == null ? DEFAULT_TOP_K : request.getTopK(),
                request.getCategoryIds(),
                request.getScoreThreshold());
        PythonRagSearchResponse response = pythonClient.searchRag(searchRequest);
        if (response == null || response.chunks() == null) {
            return new KnowledgeSearchResultVO(List.of());
        }
        List<KnowledgeSearchItemVO> list = response.chunks().stream()
                .filter(Objects::nonNull)
                .map(this::toItem)
                .toList();
        return new KnowledgeSearchResultVO(list);
    }

    private KnowledgeSearchItemVO toItem(PythonRagChunk chunk) {
        return new KnowledgeSearchItemVO(chunk.documentId(), chunk.documentTitle(), chunk.chunkIndex(),
                chunk.score(), snippet(chunk.content()));
    }

    private String snippet(String content) {
        if (content == null) {
            return "";
        }
        String text = content.trim();
        return text.length() > SNIPPET_LENGTH ? text.substring(0, SNIPPET_LENGTH) : text;
    }
}
