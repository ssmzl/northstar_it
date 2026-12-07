package com.northstar.it.internal.vo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 内部 VO 序列化：时间必须是 yyyy-MM-dd HH:mm:ss，且不包含联系方式等敏感字段。
 */
class InternalVoSerializationTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();

    @Test
    void summarySerializesLocalDateTimeWithSpacePattern() throws Exception {
        InternalTicketSummaryVO summary = new InternalTicketSummaryVO(1001L, "INC-202612-0001",
                "Git 不可用", "无法提交", "INCIDENT", "HIGH", "PROCESSING", "陈思远", "周启明",
                LocalDateTime.of(2026, 12, 5, 10, 42, 11));

        String json = objectMapper.writeValueAsString(summary);

        assertThat(json).contains("\"createdAt\":\"2026-12-05 10:42:11\"");
        assertThat(json).contains("\"applicantName\":\"陈思远\"");
        assertThat(json).doesNotContain("phone").doesNotContain("email").doesNotContain("passwordHash");
    }

    @Test
    void historyAndCommentSerializeMinimalFields() throws Exception {
        InternalTicketHistoryVO history = new InternalTicketHistoryVO("TRANSFER", "PENDING_ASSIGN",
                "PENDING_PROCESS", "周启明", "USER", "转派研发组",
                LocalDateTime.of(2026, 12, 5, 11, 0, 0));
        InternalTicketCommentVO comment = new InternalTicketCommentVO(1L, "周启明", "已联系网络组", true,
                LocalDateTime.of(2026, 12, 5, 11, 5, 0));

        String historyJson = objectMapper.writeValueAsString(history);
        String commentJson = objectMapper.writeValueAsString(comment);

        assertThat(historyJson).contains("\"createdAt\":\"2026-12-05 11:00:00\"");
        assertThat(historyJson).doesNotContain("operatorId");
        assertThat(commentJson).contains("\"internal\":true");
        assertThat(commentJson).contains("\"createdAt\":\"2026-12-05 11:05:00\"");
        assertThat(commentJson).doesNotContain("userId");
    }

    @Test
    void briefHasNoContactFields() throws Exception {
        InternalUserBriefVO brief = new InternalUserBriefVO(7L, "陈思远", 3L, "研发部",
                List.of("EMPLOYEE"));

        String json = objectMapper.writeValueAsString(brief);

        assertThat(json).isEqualTo("{\"userId\":7,\"name\":\"陈思远\",\"departmentId\":3,"
                + "\"departmentName\":\"研发部\",\"roleCodes\":[\"EMPLOYEE\"]}");
    }
}
