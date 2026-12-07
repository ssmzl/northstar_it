package com.northstar.it.internal.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.northstar.it.common.api.Result;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.internal.service.InternalTicketQueryService;
import com.northstar.it.internal.service.InternalUserQueryService;
import com.northstar.it.internal.vo.InternalTicketHistoryVO;
import com.northstar.it.internal.vo.InternalTicketSummaryVO;
import com.northstar.it.internal.vo.InternalUserBriefVO;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InternalControllerTest {

    @Mock
    private InternalTicketQueryService ticketQueryService;

    @Mock
    private InternalUserQueryService userQueryService;

    @InjectMocks
    private InternalTicketController ticketController;

    @InjectMocks
    private InternalUserController userController;

    @Test
    void summaryWrapsResult() {
        when(ticketQueryService.summary(1001L)).thenReturn(new InternalTicketSummaryVO(1001L,
                "INC-202612-0001", "Git 不可用", "无法提交", "INCIDENT", "HIGH", "PROCESSING",
                "陈思远", "周启明", LocalDateTime.of(2026, 12, 5, 10, 42, 11)));

        Result<InternalTicketSummaryVO> result = ticketController.summary(1001L);

        assertThat(result.getCode()).isZero();
        assertThat(result.getData().applicantName()).isEqualTo("陈思远");
    }

    @Test
    void historyDelegatesLimit() {
        when(ticketQueryService.history(1001L, 5)).thenReturn(List.of());

        Result<List<InternalTicketHistoryVO>> result = ticketController.history(1001L, 5);

        assertThat(result.getCode()).isZero();
        verify(ticketQueryService).history(1001L, 5);
    }

    @Test
    void commentsDelegateIncludeInternal() {
        when(ticketQueryService.comments(1001L, true)).thenReturn(List.of());

        ticketController.comments(1001L, true);

        verify(ticketQueryService).comments(1001L, true);
    }

    @Test
    void briefDelegates() {
        when(userQueryService.brief(7L))
                .thenReturn(new InternalUserBriefVO(7L, "陈思远", 3L, "研发部", List.of("EMPLOYEE")));

        Result<InternalUserBriefVO> result = userController.brief(7L);

        assertThat(result.getData().name()).isEqualTo("陈思远");
        assertThat(result.getData().roleCodes()).containsExactly("EMPLOYEE");
    }

    @Test
    void healthHasNoExternalDependency() {
        Result<Map<String, String>> result = new InternalHealthController().health();

        assertThat(result.getCode()).isZero();
        assertThat(result.getData()).containsEntry("status", "ok");
    }

    @Test
    void dataScopeDeniedPropagatesForCaller() {
        when(ticketQueryService.summary(1001L))
                .thenThrow(new BizException(ErrorCode.DATA_SCOPE_DENIED, "无权访问该工单"));

        BizException ex = org.assertj.core.api.Assertions.catchThrowableOfType(
                () -> ticketController.summary(1001L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DATA_SCOPE_DENIED);
    }
}
