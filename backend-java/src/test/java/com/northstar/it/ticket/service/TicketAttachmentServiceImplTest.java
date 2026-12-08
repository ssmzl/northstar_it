package com.northstar.it.ticket.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.DataScope;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.ticket.config.TicketAttachmentProperties;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.entity.SysTicketAttachment;
import com.northstar.it.ticket.enums.TicketStatus;
import com.northstar.it.ticket.mapper.SysTicketAttachmentMapper;
import com.northstar.it.ticket.storage.TicketAttachmentStorage;
import com.northstar.it.ticket.vo.TicketDetailVO;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class TicketAttachmentServiceImplTest {

    private static final long TICKET_ID = 100L;
    private static final long APPLICANT_ID = 10L;

    @Mock
    private SysTicketAttachmentMapper attachmentMapper;
    @Mock
    private TicketService ticketService;
    @Mock
    private TicketAttachmentStorage storage;
    @Mock
    private TicketActionPolicy actionPolicy;

    private TicketAttachmentProperties properties;
    private TicketAttachmentServiceImpl service;

    @BeforeEach
    void setUp() {
        properties = new TicketAttachmentProperties();
        properties.setMaxCount(2);
        service = new TicketAttachmentServiceImpl(attachmentMapper, ticketService, storage, properties,
                actionPolicy);
        login(APPLICANT_ID);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void uploadIsRejectedWhenTicketIsClosed() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket(TicketStatus.CLOSED));
        when(actionPolicy.canUploadAttachment(any(), any())).thenReturn(false);

        BizException ex = catchThrowableOfType(() -> service.upload(TICKET_ID, file()), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        verify(attachmentMapper, never()).insert(any(SysTicketAttachment.class));
    }

    @Test
    void uploadIsRejectedWhenAttachmentLimitReached() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket(TicketStatus.PROCESSING));
        when(actionPolicy.canUploadAttachment(any(), any())).thenReturn(true);
        when(attachmentMapper.selectCount(any())).thenReturn(2L);

        BizException ex = catchThrowableOfType(() -> service.upload(TICKET_ID, file()), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
        verify(storage, never()).store(any());
    }

    @Test
    void uploadPersistsMetadataAndReturnsAttachment() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket(TicketStatus.PROCESSING));
        when(actionPolicy.canUploadAttachment(any(), any())).thenReturn(true);
        when(attachmentMapper.selectCount(any())).thenReturn(0L);
        when(storage.store(any())).thenReturn(new TicketAttachmentStorage.StoredFile(
                "screenshot.png", "uuid.png", "ticket/202612/uuid.png", "image/png", 1024L, "hash"));
        doAnswer(invocation -> {
            SysTicketAttachment entity = invocation.getArgument(0);
            entity.setId(7L);
            return 1;
        }).when(attachmentMapper).insert(any(SysTicketAttachment.class));
        when(attachmentMapper.selectById(7L)).thenAnswer(invocation -> storedAttachment(7L));

        TicketDetailVO.Attachment attachment = service.upload(TICKET_ID, file());

        assertThat(attachment.id()).isEqualTo(7L);
        assertThat(attachment.fileName()).isEqualTo("screenshot.png");
        assertThat(attachment.canDelete()).isTrue();
        assertThat(attachment.uploaderId()).isEqualTo(APPLICANT_ID);
    }

    @Test
    void downloadFailsWhenPhysicalFileIsMissing() {
        when(attachmentMapper.selectById(7L)).thenReturn(storedAttachment(7L));
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket(TicketStatus.PROCESSING));
        when(storage.resolvePath(any())).thenReturn(Path.of("definitely-not-exists", "uuid.png"));

        BizException ex = catchThrowableOfType(() -> service.download(7L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void deleteIsRejectedForOtherUsersAttachment() {
        when(attachmentMapper.selectById(7L)).thenReturn(storedAttachment(7L));
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket(TicketStatus.PROCESSING));
        when(actionPolicy.canDeleteAttachment(any(), eq(APPLICANT_ID), any())).thenReturn(false);

        BizException ex = catchThrowableOfType(() -> service.delete(7L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        verify(attachmentMapper, never()).deleteById(anyLong());
    }

    @Test
    void deleteRemovesAttachmentWhenAllowed() {
        when(attachmentMapper.selectById(7L)).thenReturn(storedAttachment(7L));
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket(TicketStatus.PROCESSING));
        when(actionPolicy.canDeleteAttachment(any(), eq(APPLICANT_ID), any())).thenReturn(true);
        when(attachmentMapper.deleteById(7L)).thenReturn(1);

        service.delete(7L);

        verify(attachmentMapper).deleteById(7L);
    }

    private MockMultipartFile file() {
        return new MockMultipartFile("file", "screenshot.png", "image/png", new byte[] {1, 2, 3});
    }

    private SysTicketAttachment storedAttachment(Long id) {
        SysTicketAttachment entity = new SysTicketAttachment();
        entity.setId(id);
        entity.setTicketId(TICKET_ID);
        entity.setUploaderId(APPLICANT_ID);
        entity.setOriginalName("screenshot.png");
        entity.setStoragePath("ticket/202612/uuid.png");
        entity.setContentType("image/png");
        entity.setFileSize(1024L);
        entity.setCreatedAt(LocalDateTime.now());
        return entity;
    }

    private SysTicket ticket(TicketStatus status) {
        SysTicket ticket = new SysTicket();
        ticket.setId(TICKET_ID);
        ticket.setApplicantId(APPLICANT_ID);
        ticket.setStatus(status.name());
        return ticket;
    }

    private void login(Long userId) {
        LoginUser user = new LoginUser();
        user.setUserId(userId);
        user.setRealName("测试用户");
        user.setDataScope(DataScope.SELF);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }
}
