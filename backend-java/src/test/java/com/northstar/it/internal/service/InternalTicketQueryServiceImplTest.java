package com.northstar.it.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.internal.vo.InternalTicketCommentVO;
import com.northstar.it.internal.vo.InternalTicketHistoryVO;
import com.northstar.it.internal.vo.InternalTicketSummaryVO;
import com.northstar.it.system.user.entity.SysUser;
import com.northstar.it.system.user.mapper.SysUserMapper;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.entity.SysTicketHistory;
import com.northstar.it.ticket.mapper.SysTicketHistoryMapper;
import com.northstar.it.ticket.service.TicketCommentService;
import com.northstar.it.ticket.service.TicketService;
import com.northstar.it.ticket.vo.TicketCommentVO;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class InternalTicketQueryServiceImplTest {

    private static final Long TICKET_ID = 1001L;
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 12, 5, 10, 42, 11);

    @Mock
    private TicketService ticketService;

    @Mock
    private TicketCommentService ticketCommentService;

    @Mock
    private SysTicketHistoryMapper historyMapper;

    @Mock
    private SysUserMapper userMapper;

    private InternalTicketQueryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new InternalTicketQueryServiceImpl(ticketService, ticketCommentService,
                historyMapper, userMapper);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void summaryResolvesApplicantAndAssigneeNames() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket());
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(7L, "陈思远"), user(9L, "周启明")));

        InternalTicketSummaryVO summary = service.summary(TICKET_ID);

        assertThat(summary.id()).isEqualTo(TICKET_ID);
        assertThat(summary.ticketNo()).isEqualTo("INC-202612-0001");
        assertThat(summary.applicantName()).isEqualTo("陈思远");
        assertThat(summary.assigneeName()).isEqualTo("周启明");
        assertThat(summary.createdAt()).isEqualTo(CREATED_AT);
    }

    @Test
    void summaryPropagatesDataScopeDenial() {
        when(ticketService.getVisibleTicket(TICKET_ID))
                .thenThrow(new BizException(ErrorCode.DATA_SCOPE_DENIED, "无权访问该工单"));

        BizException ex = catchThrowableOfType(() -> service.summary(TICKET_ID), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DATA_SCOPE_DENIED);
    }

    @Test
    void historyReturnsMostRecentAscending() {
        when(ticketService.getVisibleTicket(TICKET_ID)).thenReturn(ticket());
        when(historyMapper.selectList(any())).thenReturn(List.of(history(3L, "TRANSFER"),
                history(2L, "COMMENT"), history(1L, "CREATE")));

        List<InternalTicketHistoryVO> history = service.history(TICKET_ID, 20);

        assertThat(history).extracting(InternalTicketHistoryVO::action)
                .containsExactly("CREATE", "COMMENT", "TRANSFER");
    }

    @Test
    void historyLimitIsClampedToRange() {
        assertThat(InternalTicketQueryServiceImpl.clampLimit(0)).isEqualTo(1);
        assertThat(InternalTicketQueryServiceImpl.clampLimit(20)).isEqualTo(20);
        assertThat(InternalTicketQueryServiceImpl.clampLimit(1000))
                .isEqualTo(InternalTicketQueryServiceImpl.MAX_HISTORY_LIMIT);
    }

    @Test
    void commentsDropInternalFlagWithoutPermission() {
        authenticate(Set.of());
        when(ticketCommentService.page(eq(TICKET_ID), eq(false), eq(1L), eq(50L)))
                .thenReturn(PageResult.of(List.of(comment(1L, 0), comment(2L, 0)), 2, 1, 50));

        List<InternalTicketCommentVO> comments = service.comments(TICKET_ID, true);

        assertThat(comments).hasSize(2);
        assertThat(comments).allMatch(item -> !item.internal());
        verify(ticketCommentService).page(eq(TICKET_ID), eq(false), eq(1L), eq(50L));
    }

    @Test
    void commentsKeepInternalFlagWithPermission() {
        authenticate(Set.of("ticket:comment:internal"));
        when(ticketCommentService.page(eq(TICKET_ID), eq(true), eq(1L), eq(50L)))
                .thenReturn(PageResult.of(List.of(comment(1L, 1)), 1, 1, 50));

        List<InternalTicketCommentVO> comments = service.comments(TICKET_ID, true);

        assertThat(comments).hasSize(1);
        assertThat(comments.get(0).internal()).isTrue();
        assertThat(comments.get(0).authorName()).isEqualTo("周启明");
    }

    private void authenticate(Set<String> permissions) {
        LoginUser user = new LoginUser();
        user.setUserId(9L);
        user.setStatus(1);
        user.setPermissions(new LinkedHashSet<>(permissions));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    private SysTicket ticket() {
        SysTicket ticket = new SysTicket();
        ticket.setId(TICKET_ID);
        ticket.setTicketNo("INC-202612-0001");
        ticket.setTitle("研发环境无法连接内部 Git 服务");
        ticket.setDescription("执行 git push 时超时");
        ticket.setType("INCIDENT");
        ticket.setPriority("HIGH");
        ticket.setStatus("PROCESSING");
        ticket.setApplicantId(7L);
        ticket.setAssigneeId(9L);
        ticket.setCreatedAt(CREATED_AT);
        return ticket;
    }

    private SysUser user(Long id, String realName) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setRealName(realName);
        return user;
    }

    private SysTicketHistory history(Long id, String action) {
        SysTicketHistory history = new SysTicketHistory();
        history.setId(id);
        history.setTicketId(TICKET_ID);
        history.setAction(action);
        history.setOperatorName("周启明");
        history.setOperatorType("USER");
        history.setCreatedAt(CREATED_AT.plusMinutes(id));
        return history;
    }

    private TicketCommentVO comment(long id, int internal) {
        TicketCommentVO comment = new TicketCommentVO();
        comment.setId(id);
        comment.setUserName("周启明");
        comment.setContent("已联系网络组");
        comment.setInternal(internal);
        comment.setCreatedAt(CREATED_AT);
        return comment;
    }
}
