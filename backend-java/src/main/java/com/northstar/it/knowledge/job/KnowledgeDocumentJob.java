package com.northstar.it.knowledge.job;

import com.northstar.it.knowledge.service.KnowledgeDocumentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 知识文档定时任务：解析回调超时兜底，状态条件驱动，可重复执行。
 */
@Component
public class KnowledgeDocumentJob {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeDocumentJob.class);

    private final KnowledgeDocumentService documentService;

    public KnowledgeDocumentJob(KnowledgeDocumentService documentService) {
        this.documentService = documentService;
    }

    @Scheduled(fixedDelayString = "${northstar.schedule.knowledge-parse-timeout-interval-ms:300000}",
            initialDelayString = "${northstar.schedule.knowledge-parse-timeout-initial-delay-ms:180000}")
    public void markParsingTimeout() {
        try {
            documentService.markParsingTimeout();
        } catch (RuntimeException ex) {
            log.error("知识解析超时任务执行失败", ex);
        }
    }
}
