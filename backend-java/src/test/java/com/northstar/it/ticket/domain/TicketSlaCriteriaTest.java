package com.northstar.it.ticket.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.enums.TicketStatus;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class TicketSlaCriteriaTest {

    @Test
    void openTicketInLastFifthIsAtRisk() {
        // 总时长 10 小时，剩余 1 小时 = 10% < 20%
        assertThat(TicketSlaCriteria.statusOf(ticket(TicketStatus.PROCESSING, 0, 10, 1)))
                .isEqualTo(TicketSlaCriteria.AT_RISK);
    }

    @Test
    void openTicketWithEnoughTimeLeftIsNormal() {
        // 总时长 10 小时，剩余 5 小时 = 50%
        assertThat(TicketSlaCriteria.statusOf(ticket(TicketStatus.PROCESSING, 0, 10, 5)))
                .isEqualTo(TicketSlaCriteria.NORMAL);
    }

    @Test
    void openTicketPastDueIsBreached() {
        assertThat(TicketSlaCriteria.statusOf(ticket(TicketStatus.PENDING_PROCESS, 0, 10, -1)))
                .isEqualTo(TicketSlaCriteria.BREACHED);
    }

    @Test
    void closedTicketKeepsItsRecordedBreachFlag() {
        // 已关闭且未见超时标记：即使 solution 时限已过也不能在列表里显示成超时
        assertThat(TicketSlaCriteria.statusOf(ticket(TicketStatus.CLOSED, 0, 10, -8)))
                .isEqualTo(TicketSlaCriteria.NORMAL);
        assertThat(TicketSlaCriteria.statusOf(ticket(TicketStatus.CLOSED, 1, 10, -8)))
                .isEqualTo(TicketSlaCriteria.BREACHED);
        assertThat(TicketSlaCriteria.statusOf(ticket(TicketStatus.CANCELLED, 0, 10, -8)))
                .isEqualTo(TicketSlaCriteria.NORMAL);
    }

    @Test
    void openTicketWithBreachFlagIsBreachedEvenIfDueAtIsFuture() {
        assertThat(TicketSlaCriteria.statusOf(ticket(TicketStatus.PROCESSING, 1, 10, 5)))
                .isEqualTo(TicketSlaCriteria.BREACHED);
    }

    @Test
    void missingDueAtIsNormal() {
        SysTicket ticket = new SysTicket();
        ticket.setStatus(TicketStatus.PROCESSING.name());
        ticket.setSlaBreached(0);
        ticket.setCreatedAt(LocalDateTime.now().minusHours(1));
        assertThat(TicketSlaCriteria.statusOf(ticket)).isEqualTo(TicketSlaCriteria.NORMAL);
    }

    @Test
    void blankStatusFilterIsIgnored() {
        QueryWrapper<SysTicket> wrapper = new QueryWrapper<>();
        TicketSlaCriteria.apply(wrapper, " ");
        assertThat(wrapper.getSqlSegment()).isEmpty();
    }

    @Test
    void supportedFiltersProduceExpectedPredicates() {
        assertThat(sqlOf(TicketSlaCriteria.ATTENTION)).contains("status NOT IN ('CLOSED', 'CANCELLED')")
                .contains("resolve_due_at IS NOT NULL");
        assertThat(sqlOf(TicketSlaCriteria.AT_RISK)).contains("sla_breached = 0");
        assertThat(sqlOf(TicketSlaCriteria.BREACHED)).contains("sla_breached = 1");
        assertThat(sqlOf(TicketSlaCriteria.NORMAL)).contains("status IN ('CLOSED', 'CANCELLED')");
    }

    @Test
    void unknownFilterValueIsRejected() {
        BizException ex = catchThrowableOfType(
                () -> TicketSlaCriteria.apply(new QueryWrapper<>(), "WHATEVER"), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PARAM_INVALID);
    }

    private String sqlOf(String slaStatus) {
        QueryWrapper<SysTicket> wrapper = new QueryWrapper<>();
        TicketSlaCriteria.apply(wrapper, slaStatus);
        return wrapper.getSqlSegment();
    }

    /**
     * @param totalHoursAgo 创建时间距今小时数
     * @param remainingHours 剩余小时数，负值表示已超时
     */
    private SysTicket ticket(TicketStatus status, int slaBreached, int totalHoursAgo, int remainingHours) {
        LocalDateTime now = LocalDateTime.now();
        SysTicket ticket = new SysTicket();
        ticket.setStatus(status.name());
        ticket.setSlaBreached(slaBreached);
        ticket.setCreatedAt(now.minusHours(totalHoursAgo));
        ticket.setResolveDueAt(now.plusHours(remainingHours));
        return ticket;
    }
}
