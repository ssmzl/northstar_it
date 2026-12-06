package com.northstar.it.common.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.web.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class ResultTest {

    @AfterEach
    void clearMdc() {
        MDC.remove(TraceContext.MDC_KEY);
    }

    @Test
    void successCarriesSuccessCodeAndTraceId() {
        MDC.put(TraceContext.MDC_KEY, "trace-123");

        Result<String> result = Result.success("ok");

        assertThat(result.getCode()).isZero();
        assertThat(result.getMessage()).isEqualTo("成功");
        assertThat(result.getData()).isEqualTo("ok");
        assertThat(result.getTraceId()).isEqualTo("trace-123");
        assertThat(result.getTimestamp()).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}");
    }

    @Test
    void failureKeepsErrorCodeAndHidesData() {
        Result<Void> result = Result.failure(ErrorCode.NOT_FOUND, "工单不存在");

        assertThat(result.getCode()).isEqualTo(40401);
        assertThat(result.getMessage()).isEqualTo("工单不存在");
        assertThat(result.getData()).isNull();
    }
}
