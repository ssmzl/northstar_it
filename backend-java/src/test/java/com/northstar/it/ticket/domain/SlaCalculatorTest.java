package com.northstar.it.ticket.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.northstar.it.ticket.entity.SysSlaPolicy;
import com.northstar.it.ticket.mapper.SysSlaPolicyMapper;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SlaCalculatorTest {

    @Mock
    private SysSlaPolicyMapper slaPolicyMapper;

    @Test
    void usesPolicyFromDatabase() {
        SysSlaPolicy policy = new SysSlaPolicy();
        policy.setPriority("HIGH");
        policy.setFirstResponseMinutes(30);
        policy.setResolveMinutes(480);
        when(slaPolicyMapper.selectOne(any())).thenReturn(policy);

        LocalDateTime createdAt = LocalDateTime.of(2026, 12, 5, 10, 0);
        SlaCalculator.Deadlines deadlines = new SlaCalculator(slaPolicyMapper).calculate("HIGH", createdAt);

        assertThat(deadlines.firstResponseDueAt()).isEqualTo(createdAt.plusMinutes(30));
        assertThat(deadlines.resolveDueAt()).isEqualTo(createdAt.plusMinutes(480));
    }

    @Test
    void fallsBackToDefaultWhenPolicyMissing() {
        when(slaPolicyMapper.selectOne(any())).thenReturn(null);

        LocalDateTime createdAt = LocalDateTime.of(2026, 12, 5, 10, 0);
        SlaCalculator.Deadlines deadlines = new SlaCalculator(slaPolicyMapper).calculate("LOW", createdAt);

        assertThat(deadlines.firstResponseDueAt()).isEqualTo(createdAt.plusMinutes(480));
        assertThat(deadlines.resolveDueAt()).isEqualTo(createdAt.plusMinutes(4320));
    }

    @Test
    void invalidPriorityFallsBackToMedium() {
        assertThat(SlaCalculator.parse("unknown")).isEqualTo(com.northstar.it.ticket.enums.TicketPriority.MEDIUM);
        assertThat(SlaCalculator.parse(null)).isEqualTo(com.northstar.it.ticket.enums.TicketPriority.MEDIUM);
    }
}
