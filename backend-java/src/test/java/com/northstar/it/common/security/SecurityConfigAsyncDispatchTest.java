package com.northstar.it.common.security;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * SSE 异步分发回归：流结束后容器会以 ASYNC 分发再次进入过滤链，此时 JWT 过滤器不再执行。
 * 该分发类型必须放行，否则已提交的响应会被判为拒绝，连接被容器直接中断，前端会误报“流式响应中断”。
 */
@WebMvcTest(controllers = SecurityConfigAsyncDispatchTest.StreamController.class)
@Import({SecurityConfig.class, SecurityConfigAsyncDispatchTest.StreamController.class})
class SecurityConfigAsyncDispatchTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtTokenProvider tokenProvider;

    @MockitoBean
    private PermissionService permissionService;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @Test
    void completedSseStreamIsNotRejectedOnAsyncDispatch() throws Exception {
        when(tokenProvider.parse("access-token")).thenReturn(new JwtTokenProvider.ParsedToken(
                1L, "admin", "jti-1", JwtTokenProvider.TYPE_ACCESS, Instant.now().plusSeconds(60)));
        when(permissionService.getLoginUser(1L)).thenReturn(user());

        MvcResult result = mockMvc.perform(post("/test/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer access-token"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk());
    }

    private LoginUser user() {
        LoginUser user = new LoginUser();
        user.setUserId(1L);
        user.setUsername("admin");
        user.setStatus(1);
        user.setPermissions(new LinkedHashSet<>(List.of("ai:chat")));
        return user;
    }

    /**
     * 只用于触发真实 SseEmitter 异步分发的最小控制器。
     */
    @RestController
    public static class StreamController {

        @PostMapping(value = "/test/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        SseEmitter stream() {
            SseEmitter emitter = new SseEmitter(3_000L);
            Thread worker = new Thread(() -> {
                try {
                    emitter.send(SseEmitter.event().name("message").data("{}", MediaType.APPLICATION_JSON));
                    emitter.complete();
                } catch (IOException | IllegalStateException ex) {
                    emitter.completeWithError(ex);
                }
            }, "test-sse-writer");
            worker.setDaemon(true);
            worker.start();
            return emitter;
        }
    }
}
