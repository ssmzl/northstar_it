package com.northstar.it.knowledge.service;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.knowledge.dto.KnowledgeDocumentQuery;
import com.northstar.it.knowledge.dto.KnowledgeDocumentUpdateRequest;
import com.northstar.it.knowledge.dto.KnowledgeParseResultRequest;
import com.northstar.it.knowledge.vo.KnowledgeDocumentDetailVO;
import com.northstar.it.knowledge.vo.KnowledgeDocumentListItemVO;
import com.northstar.it.knowledge.vo.KnowledgeDocumentUploadVO;
import org.springframework.web.multipart.MultipartFile;

public interface KnowledgeDocumentService {

    /**
     * 上传文档：校验并落盘后写元数据，返回后由消息队列异步索引。
     */
    KnowledgeDocumentUploadVO upload(MultipartFile file, String title, Long categoryId);

    PageResult<KnowledgeDocumentListItemVO> page(KnowledgeDocumentQuery query);

    KnowledgeDocumentDetailVO detail(Long id);

    void update(Long id, KnowledgeDocumentUpdateRequest request);

    /**
     * 启停：先同步 Qdrant payload，失败直接抛出且不修改数据库。
     */
    void setEnabled(Long id, boolean enabled);

    void delete(Long id);

    /**
     * 重新解析：版本 +1 并重新发布上传事件。
     */
    void reparse(Long id);

    /**
     * Python 解析结果回写：版本不一致时忽略，不覆盖新版本状态。
     *
     * @param documentId 路径中的文档 ID，与请求体 documentId 必须一致
     */
    void applyParseResult(Long documentId, KnowledgeParseResultRequest request);

    /**
     * 解析超时兜底：PARSING 超过 10 分钟置 FAILED，可重复执行。
     */
    int markParsingTimeout();
}
