package com.northstar.it.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class InternalTokenFilterTest {

    private static final String TOKEN = "internal-token-for-test";
    private static final String ACTOR_ID = "12";

    @Mock
    private PermissionService permissionService;

    private InternalTokenFilter filter;

    @BeforeEach
    void setUp() {
        InternalTokenProperties properties = new InternalTokenProperties();
        properties.setToken(TOKEN);
        filter = new InternalTokenFilter(properties, permissionService, new ObjectMapper());
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void missingTokenReturnsUnauthorizedAndStopsChain() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request(null, ACTOR_ID), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("40101");
        assertThat(chain.getRequest()).isNull();
        verify(permissionService, never()).getLoginUser(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void wrongTokenReturnsUnauthorizedAndStopsChain() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request("wrong-token", ACTOR_ID), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("40101");
        assertThat(chain.getRequest()).isNull();
        verify(permissionService, never()).getLoginUser(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void missingActorUserIdReturnsUnauthorized() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request(TOKEN, "not-a-number"), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("40101");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void disabledActorReturnsUnauthorized() throws Exception {
        LoginUser disabled = new LoginUser();
        disabled.setUserId(12L);
        disabled.setStatus(0);
        when(permissionService.getLoginUser(12L)).thenReturn(disabled);
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request(TOKEN, ACTOR_ID), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("40101");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void unknownActorReturnsUnauthorized() throws Exception {
        when(permissionService.getLoginUser(12L)).thenReturn(null);
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request(TOKEN, ACTOR_ID), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void validTokenGrantsInternalRoleAndClearsContext() throws Exception {
        when(permissionService.getLoginUser(12L)).thenReturn(loginUser());
        AtomicReference<Authentication> captured = new AtomicReference<>();
        MockFilterChain chain = new MockFilterChain(new jakarta.servlet.http.HttpServlet() {
            @Override
            protected void service(jakarta.servlet.http.HttpServletRequest req,
                    jakarta.servlet.http.HttpServletResponse resp) {
                captured.set(SecurityContextHolder.getContext().getAuthentication());
            }
        });
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request(TOKEN, ACTOR_ID), response, chain);

        assertThat(captured.get()).isNotNull();
        Set<String> authorities = captured.get().getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        assertThat(authorities).contains(InternalTokenFilter.INTERNAL_ROLE, "ticket:read");
        assertThat(((LoginUser) captured.get().getPrincipal()).getUserId()).isEqualTo(12L);
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void actorParserRejectsInvalidValues() {
        assertThat(InternalTokenFilter.parseActorUserId(null)).isNull();
        assertThat(InternalTokenFilter.parseActorUserId(" ")).isNull();
        assertThat(InternalTokenFilter.parseActorUserId("0")).isNull();
        assertThat(InternalTokenFilter.parseActorUserId("-3")).isNull();
        assertThat(InternalTokenFilter.parseActorUserId("abc")).isNull();
        assertThat(InternalTokenFilter.parseActorUserId(" 7 ")).isEqualTo(7L);
    }

    private MockHttpServletRequest request(String token, String actorUserId) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal/v1/tickets/1");
        if (token != null) {
            request.addHeader(InternalTokenFilter.TOKEN_HEADER, token);
        }
        if (actorUserId != null) {
            request.addHeader(InternalTokenFilter.ACTOR_HEADER, actorUserId);
        }
        return request;
    }

    private LoginUser loginUser() {
        LoginUser user = new LoginUser();
        user.setUserId(12L);
        user.setUsername("engineer");
        user.setRealName("周启明");
        user.setStatus(1);
        user.setPermissions(new LinkedHashSet<>(List.of("ticket:read")));
        return user;
    }
}
