package com.northstar.it.ticket.service;

import com.northstar.it.ticket.vo.TicketDetailVO;
import java.nio.file.Path;
import org.springframework.web.multipart.MultipartFile;

/**
 * 工单附件：上传、下载、删除。可见性由 {@link TicketService#getVisibleTicket(Long)} 统一校验。
 */
public interface TicketAttachmentService {

    /**
     * 上传附件。单工单数量与单文件大小受配置限制，工单进入终态后不再允许上传。
     */
    TicketDetailVO.Attachment upload(Long ticketId, MultipartFile file);

    /**
     * 下载所需的文件信息；文件不存在时抛业务异常。
     */
    AttachmentFile download(Long attachmentId);

    /**
     * 删除附件本人上传的附件（全局数据范围可删除任意附件）。
     */
    void delete(Long attachmentId);

    /**
     * 下载描述：物理路径 + 原始文件名 + 内容类型。
     */
    record AttachmentFile(Path path, String fileName, String contentType, long fileSize) {
    }
}
