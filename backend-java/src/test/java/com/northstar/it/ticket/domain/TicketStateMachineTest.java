package com.northstar.it.ticket.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.ticket.enums.TicketAction;
import com.northstar.it.ticket.enums.TicketStatus;
import org.junit.jupiter.api.Test;

class TicketStateMachineTest {

    private final TicketStateMachine stateMachine = new TicketStateMachine();

    @Test
    void assignAndClaimLeadToPendingProcess() {
        assertThat(stateMachine.target(TicketAction.ASSIGN, TicketStatus.PENDING_ASSIGN))
                .isEqualTo(TicketStatus.PENDING_PROCESS);
        assertThat(stateMachine.target(TicketAction.CLAIM, TicketStatus.PENDING_ASSIGN))
                .isEqualTo(TicketStatus.PENDING_PROCESS);
        assertThat(stateMachine.target(TicketAction.START, TicketStatus.PENDING_PROCESS))
                .isEqualTo(TicketStatus.PROCESSING);
    }

    @Test
    void resolveAndConfirmFollowHappyPath() {
        assertThat(stateMachine.target(TicketAction.RESOLVE, TicketStatus.PROCESSING))
                .isEqualTo(TicketStatus.PENDING_CONFIRM);
        assertThat(stateMachine.target(TicketAction.CONFIRM, TicketStatus.PENDING_CONFIRM))
                .isEqualTo(TicketStatus.RESOLVED);
        assertThat(stateMachine.target(TicketAction.CLOSE, TicketStatus.RESOLVED))
                .isEqualTo(TicketStatus.CLOSED);
    }

    @Test
    void reopenAllowedFromTerminalStates() {
        assertThat(stateMachine.target(TicketAction.REOPEN, TicketStatus.PENDING_CONFIRM))
                .isEqualTo(TicketStatus.PENDING_ASSIGN);
        assertThat(stateMachine.target(TicketAction.REOPEN, TicketStatus.RESOLVED))
                .isEqualTo(TicketStatus.PENDING_ASSIGN);
        assertThat(stateMachine.target(TicketAction.REOPEN, TicketStatus.CLOSED))
                .isEqualTo(TicketStatus.PENDING_ASSIGN);
        assertThat(stateMachine.target(TicketAction.REOPEN, TicketStatus.REJECTED))
                .isEqualTo(TicketStatus.PENDING_ASSIGN);
    }

    @Test
    void illegalTransitionsAreRejected() {
        assertThatThrownBy(() -> stateMachine.target(TicketAction.START, TicketStatus.PENDING_ASSIGN))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("不允许");
        assertThatThrownBy(() -> stateMachine.target(TicketAction.ASSIGN, TicketStatus.CLOSED))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> stateMachine.target(TicketAction.RESOLVE, TicketStatus.CANCELLED))
                .isInstanceOf(BizException.class);
    }

    @Test
    void closedTicketHasNoActions() {
        assertThat(stateMachine.actionsFrom(TicketStatus.CANCELLED)).isEmpty();
    }

    @Test
    void scheduledActionsAreAllowed() {
        assertThat(stateMachine.target(TicketAction.AUTO_CONFIRM, TicketStatus.PENDING_CONFIRM))
                .isEqualTo(TicketStatus.RESOLVED);
        assertThat(stateMachine.target(TicketAction.AUTO_CLOSE, TicketStatus.RESOLVED))
                .isEqualTo(TicketStatus.CLOSED);
    }
}
