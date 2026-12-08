package com.northstar.it.analytics.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.northstar.it.analytics.mapper.AnalyticsMapper;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.system.department.mapper.SysDepartmentMapper;
import com.northstar.it.ticket.domain.TicketDataScopeResolver;
import com.northstar.it.ticket.mapper.SysTicketMapper;
import com.northstar.it.ticket.service.TicketAssembler;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * 导出只做聚合，不导出工单明细；这里校验 CSV 结构与公式注入防护。
 */
@ExtendWith(MockitoExtension.class)
class AnalyticsExportCsvTest {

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
    void csvContainsBomHeaderAndOverviewRows() {
        stubTicketCounts();
        stubAiCounts();
        when(ticketMapper.selectMaps(any())).thenReturn(List.of());

        AnalyticsService.ExportFile file = service.exportCsv("30d");

        assertThat(file.fileName()).startsWith("northstar-analytics-近30天-").endsWith(".csv");
        assertThat(file.content()).startsWith("\uFEFF分类,指标,数值");
        assertThat(file.content()).contains("概览,工单总数,0");
        assertThat(file.content()).contains("SLA,已关闭工单,0");
        // 行尾统一 CRLF，Excel 打开不会全部挤在一行
        assertThat(file.content()).contains("\r\n");
    }

    @Test
    void valuesStartingWithFormulaCharacterAreEscaped() {
        stubTicketCounts();
        stubAiCounts();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("dimension", "=1+1");
        row.put("total", 3);
        when(ticketMapper.selectMaps(any())).thenReturn(List.of(row));

        AnalyticsService.ExportFile file = service.exportCsv("7d");

        // 以 = 开头的取值前补单引号，避免被 Excel 当成公式执行
        assertThat(file.content()).contains("'=1+1");
    }

    @Test
    void unsupportedRangeIsRejected() {
        BizException ex = catchThrowableOfType(() -> service.exportCsv("120d"), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PARAM_INVALID);
    }

    private void stubTicketCounts() {
        when(ticketMapper.selectCount(any())).thenReturn(0L);
    }

    private void stubAiCounts() {
        when(analyticsMapper.countAiSuggestions(any(), any())).thenReturn(0L);
        when(analyticsMapper.countAdoptedAiSuggestions(any(), any())).thenReturn(0L);
    }
}
