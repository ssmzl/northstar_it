package com.northstar.it.analytics.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.northstar.it.analytics.mapper.AnalyticsMapper;
import com.northstar.it.analytics.vo.AiMetricsVO;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.system.department.mapper.SysDepartmentMapper;
import com.northstar.it.ticket.domain.TicketDataScopeResolver;
import com.northstar.it.ticket.mapper.SysTicketMapper;
import com.northstar.it.ticket.service.TicketAssembler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AnalyticsAiMetricsTest {

    @Mock
    private SysTicketMapper ticketMapper;
    @Mock
    private SysDepartmentMapper departmentMapper;
    @Mock
    private AnalyticsMapper analyticsMapper;
    @Mock
    private TicketAssembler ticketAssembler;
    @Mock
    private TicketDataScopeResolver dataScopeResolver;

    private AnalyticsServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AnalyticsServiceImpl(ticketMapper, departmentMapper, analyticsMapper,
                ticketAssembler, dataScopeResolver);
    }

    @Test
    void emptyDataReturnsZeroCountsAndNullRates() {
        when(analyticsMapper.countAiSuggestions(any(), any())).thenReturn(0L);
        when(analyticsMapper.countAdoptedAiSuggestions(any(), any())).thenReturn(0L);
        when(analyticsMapper.countAiTasks(any(), any())).thenReturn(0L);
        when(analyticsMapper.countSuccessfulAiTasks(any(), any())).thenReturn(0L);
        when(analyticsMapper.countAgentRuns(any(), any())).thenReturn(0L);
        when(analyticsMapper.countSuccessfulAgentRuns(any(), any())).thenReturn(0L);

        AiMetricsVO metrics = service.aiMetrics("7d");

        assertThat(metrics.getSuggestionCount()).isZero();
        assertThat(metrics.getAdoptedCount()).isZero();
        assertThat(metrics.getTaskCount()).isZero();
        assertThat(metrics.getRunCount()).isZero();
        assertThat(metrics.getAdoptionRate()).isNull();
        assertThat(metrics.getTaskSuccessRate()).isNull();
        assertThat(metrics.getRunSuccessRate()).isNull();
    }

    @Test
    void ratesAreComputedFromRealCounts() {
        when(analyticsMapper.countAiSuggestions(any(), any())).thenReturn(10L);
        when(analyticsMapper.countAdoptedAiSuggestions(any(), any())).thenReturn(5L);
        when(analyticsMapper.countAiTasks(any(), any())).thenReturn(4L);
        when(analyticsMapper.countSuccessfulAiTasks(any(), any())).thenReturn(3L);
        when(analyticsMapper.countAgentRuns(any(), any())).thenReturn(8L);
        when(analyticsMapper.countSuccessfulAgentRuns(any(), any())).thenReturn(6L);

        AiMetricsVO metrics = service.aiMetrics("30d");

        assertThat(metrics.getAdoptionRate()).isEqualTo(0.5);
        assertThat(metrics.getTaskSuccessRate()).isEqualTo(0.75);
        assertThat(metrics.getRunSuccessRate()).isEqualTo(0.75);
    }

    @Test
    void rangeOutsideSupportedWindowIsRejected() {
        BizException ex = catchThrowableOfType(() -> service.aiMetrics("120d"), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PARAM_INVALID);
    }
}
