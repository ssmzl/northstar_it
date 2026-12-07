package com.northstar.it.internal.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.InternalSecurityConfig;
import com.northstar.it.common.security.InternalTokenFilter;
import com.northstar.it.common.security.InternalTokenProperties;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.PermissionService;
import com.northstar.it.internal.service.InternalTicketQueryService;
import java.util.LinkedHashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 内部过滤链真实装配校验：无令牌 40101、令牌+操作人可访问、越权 40302。
 */
@WebMvcTest(controllers = {InternalHealthController.class, InternalTicketController.class})
@Import(InternalSecurityConfig.class)
@EnableConfigurationProperties(InternalTokenProperties.class)
@TestPropertySource(properties = "northstar.internal.token=test-internal-token")
class InternalSecurityChainTest {

    private static final String TOKEN = "test-internal-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PermissionService permissionService;

    @MockitoBean
    private InternalTicketQueryService ticketQueryService;

    @Test
    void healthWithoutTokenIsRejected() throws Exception {
        mockMvc.perform(get("/internal/v1/health"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED.getCode()));
    }

    @Test
    void healthWithTokenAndActorIsAllowed() throws Exception {
        when(permissionService.getLoginUser(7L)).thenReturn(actor());

        mockMvc.perform(get("/internal/v1/health")
                        .header(InternalTokenFilter.TOKEN_HEADER, TOKEN)
                        .header(InternalTokenFilter.ACTOR_HEADER, "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("ok"));
    }

    @Test
    void tokenWithoutActorIsRejected() throws Exception {
        mockMvc.perform(get("/internal/v1/health")
                        .header(InternalTokenFilter.TOKEN_HEADER, TOKEN))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED.getCode()));
    }

    @Test
    void invisibleTicketReturnsDataScopeDenied() throws Exception {
        when(permissionService.getLoginUser(7L)).thenReturn(actor());
        when(ticketQueryService.summary(1001L))
                .thenThrow(new BizException(ErrorCode.DATA_SCOPE_DENIED, "无权访问该工单"));

        mockMvc.perform(get("/internal/v1/tickets/1001")
                        .header(InternalTokenFilter.TOKEN_HEADER, TOKEN)
                        .header(InternalTokenFilter.ACTOR_HEADER, "7"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ErrorCode.DATA_SCOPE_DENIED.getCode()));
    }

    private LoginUser actor() {
        LoginUser user = new LoginUser();
        user.setUserId(7L);
        user.setRealName("陈思远");
        user.setStatus(1);
        user.setPermissions(new LinkedHashSet<>(List.of("ticket:read")));
        return user;
    }
}
