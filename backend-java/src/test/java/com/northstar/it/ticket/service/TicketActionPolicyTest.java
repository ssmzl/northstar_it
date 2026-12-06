package com.northstar.it.ticket.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.northstar.it.common.security.DataScope;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.ticket.domain.TicketStateMachine;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.enums.TicketStatus;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TicketActionPolicyTest {

    private final TicketActionPolicy policy = new TicketActionPolicy(new TicketStateMachine());

    @Test
    void applicantSeesConfirmAndReopenWhenPendingConfirm() {
        SysTicket ticket = ticket(1L, 10L, 20L, TicketStatus.PENDING_CONFIRM);
        LoginUser employee = user(10L, DataScope.SELF, "ticket:confirm", "ticket:reopen", "ticket:comment");

        assertThat(policy.allowedActions(ticket, employee)).contains("CONFIRM", "REOPEN", "COMMENT")
                .doesNotContain("RESOLVE", "ASSIGN");
    }

    @Test
    void assigneeSeesResolveButNotConfirmWhileProcessing() {
        SysTicket ticket = ticket(1L, 10L, 20L, TicketStatus.PROCESSING);
        LoginUser engineer = user(20L, DataScope.SELF, "ticket:resolve", "ticket:reject", "ticket:close");

        assertThat(policy.allowedActions(ticket, engineer)).contains("RESOLVE", "REJECT", "CLOSE")
                .doesNotContain("CONFIRM");
    }

    @Test
    void unrelatedEmployeeCannotReopenOthersTicket() {
        SysTicket ticket = ticket(1L, 10L, 20L, TicketStatus.CLOSED);
        LoginUser otherEmployee = user(30L, DataScope.SELF, "ticket:reopen", "ticket:comment");

        assertThat(policy.allowedActions(ticket, otherEmployee)).doesNotContain("REOPEN");
    }

    @Test
    void globalScopeCanReopenAnyTicket() {
        SysTicket ticket = ticket(1L, 10L, 20L, TicketStatus.CLOSED);
        LoginUser admin = user(99L, DataScope.ALL, "ticket:reopen", "ticket:close");

        assertThat(policy.allowedActions(ticket, admin)).contains("REOPEN");
    }

    @Test
    void applicantCanEditOnlyBeforeProcessing() {
        LoginUser employee = user(10L, DataScope.SELF, "ticket:update");
        assertThat(policy.canEditContent(ticket(1L, 10L, null, TicketStatus.PENDING_ASSIGN), employee)).isTrue();
        assertThat(policy.canEditContent(ticket(1L, 10L, null, TicketStatus.PROCESSING), employee)).isFalse();
    }

    private SysTicket ticket(Long id, Long applicantId, Long assigneeId, TicketStatus status) {
        SysTicket ticket = new SysTicket();
        ticket.setId(id);
        ticket.setApplicantId(applicantId);
        ticket.setAssigneeId(assigneeId);
        ticket.setStatus(status.name());
        ticket.setPriority("MEDIUM");
        return ticket;
    }

    private LoginUser user(Long userId, DataScope scope, String... permissions) {
        LoginUser user = new LoginUser();
        user.setUserId(userId);
        user.setStatus(1);
        user.setDataScope(scope);
        Set<String> codes = new LinkedHashSet<>(Set.of(permissions));
        user.setPermissions(codes);
        return user;
    }
}
