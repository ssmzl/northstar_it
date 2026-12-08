package com.northstar.it.ticket.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.ticket.config.TicketAttachmentProperties;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.entity.SysTicketAttachment;
import com.northstar.it.ticket.mapper.SysTicketAttachmentMapper;
import com.northstar.it.ticket.storage.TicketAttachmentStorage;
import com.northstar.it.ticket.vo.TicketDetailVO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 工单附件实现：先做权限与工单状态校验，再落盘写库。
 * 删除采用逻辑删除并保留物理文件，避免审计与操作历史中出现指向已消失文件的记录。
 */
@Service
public class TicketAttachmentServiceImpl implements TicketAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(TicketAttachmentServiceImpl.class);

    private static final String PERMISSION_ATTACHMENT = "ticket:attachment";

    private final SysTicketAttachmentMapper attachmentMapper;
    private final TicketService ticketService;
    private final TicketAttachmentStorage storage;
    private final TicketAttachmentProperties properties;
    private final TicketActionPolicy actionPolicy;

    public TicketAttachmentServiceImpl(SysTicketAttachmentMapper attachmentMapper, TicketService ticketService,
            TicketAttachmentStorage storage, TicketAttachmentProperties properties,
            TicketActionPolicy actionPolicy) {
        this.attachmentMapper = attachmentMapper;
        this.ticketService = ticketService;
        this.storage = storage;
        this.properties = properties;
        this.actionPolicy = actionPolicy;
    }

    @Override
    @Transactional
    public TicketDetailVO.Attachment upload(Long ticketId, MultipartFile file) {
        LoginUser user = SecurityUtils.currentUser();
        SysTicket ticket = ticketService.getVisibleTicket(ticketId);
        if (!actionPolicy.canUploadAttachment(ticket, user)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无上传附件权限或工单已结束");
        }
        long existing = attachmentMapper.selectCount(Wrappers.<SysTicketAttachment>lambdaQuery()
                .eq(SysTicketAttachment::getTicketId, ticketId));
        if (existing >= properties.getMaxCount()) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "单张工单最多上传 " + properties.getMaxCount() + " 个附件");
        }
        TicketAttachmentStorage.StoredFile stored = storage.store(file);

        SysTicketAttachment entity = new SysTicketAttachment();
        entity.setTicketId(ticketId);
        entity.setUploaderId(user.getUserId());
        entity.setOriginalName(stored.originalName());
        entity.setStoredName(stored.storedName());
        entity.setStoragePath(stored.storagePath());
        entity.setContentType(stored.contentType());
        entity.setFileSize(stored.fileSize());
        entity.setSha256(stored.fileHash());
        entity.setCreatedAt(LocalDateTime.now());
        attachmentMapper.insert(entity);
        log.info("工单附件上传 ticketId={} attachmentId={} size={} uploader={}",
                ticketId, entity.getId(), stored.fileSize(), user.getUserId());

        SysTicketAttachment saved = attachmentMapper.selectById(entity.getId());
        return toVO(saved, user.getRealName(), true);
    }

    @Override
    public AttachmentFile download(Long attachmentId) {
        SysTicketAttachment attachment = requireAttachment(attachmentId);
        // 复用数据范围校验：无权限读取工单即无权下载其附件
        ticketService.getVisibleTicket(attachment.getTicketId());
        Path path = storage.resolvePath(attachment.getStoragePath());
        if (!Files.isRegularFile(path)) {
            log.error("附件文件缺失 attachmentId={} path={}", attachmentId, path);
            throw new BizException(ErrorCode.NOT_FOUND, "附件文件不存在或已被清理");
        }
        return new AttachmentFile(path, attachment.getOriginalName(), attachment.getContentType(),
                attachment.getFileSize() == null ? 0L : attachment.getFileSize());
    }

    @Override
    @Transactional
    public void delete(Long attachmentId) {
        LoginUser user = SecurityUtils.currentUser();
        SysTicketAttachment attachment = requireAttachment(attachmentId);
        SysTicket ticket = ticketService.getVisibleTicket(attachment.getTicketId());
        if (!actionPolicy.canDeleteAttachment(ticket, attachment.getUploaderId(), user)) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能删除本人上传的附件");
        }
        int rows = attachmentMapper.deleteById(attachmentId);
        if (rows == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "附件不存在或已被删除");
        }
        log.info("工单附件删除 ticketId={} attachmentId={} operator={}",
                attachment.getTicketId(), attachmentId, user.getUserId());
    }

    private SysTicketAttachment requireAttachment(Long attachmentId) {
        SysTicketAttachment attachment = attachmentId == null ? null : attachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "附件不存在");
        }
        return attachment;
    }

    private TicketDetailVO.Attachment toVO(SysTicketAttachment attachment, String uploaderName,
            boolean canDelete) {
        return new TicketDetailVO.Attachment(attachment.getId(), attachment.getOriginalName(),
                attachment.getFileSize(), attachment.getContentType(), attachment.getUploaderId(),
                uploaderName, attachment.getCreatedAt(), canDelete);
    }
}
