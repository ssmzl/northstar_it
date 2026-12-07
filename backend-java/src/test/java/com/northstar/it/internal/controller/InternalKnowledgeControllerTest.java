package com.northstar.it.internal.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import com.northstar.it.common.api.Result;
import com.northstar.it.knowledge.dto.KnowledgeParseResultRequest;
import com.northstar.it.knowledge.service.KnowledgeDocumentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InternalKnowledgeControllerTest {

    @Mock
    private KnowledgeDocumentService documentService;

    @InjectMocks
    private InternalKnowledgeController controller;

    @Test
    void parseResultDelegatesToServiceWithPathId() {
        KnowledgeParseResultRequest request = new KnowledgeParseResultRequest();
        request.setDocumentId(21L);
        request.setVersion(1);
        request.setStatus("PARSED");
        request.setChunkCount(18);

        Result<Void> result = controller.parseResult(21L, request);

        assertThat(result.getCode()).isZero();
        verify(documentService).applyParseResult(eq(21L), any(KnowledgeParseResultRequest.class));
    }
}
