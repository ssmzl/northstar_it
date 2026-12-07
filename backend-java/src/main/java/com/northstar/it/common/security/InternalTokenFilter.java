package com.northstar.it.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.common.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 内部接口令牌过滤器：校验 X-Internal-Token，并按 X-Actor-User-Id 重新加载权限快照。
 * 不信任调用方传入的角色；令牌、操作人、账号状态任一不合法即返回 40101。
 */
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String TOKEN_HEADER = "X-Internal-Token";
    public static final String ACTOR_HEADER = "X-Actor-User-Id";
    public static final String INTERNAL_ROLE = "ROLE_INTERNAL";

    private static final Logger log = LoggerFactory.getLogger(InternalTokenFilter.class);

    private final InternalTokenProperties properties;
    private final PermissionService permissionService;
    private final ObjectMapper objectMapper;

    public InternalTokenFilter(InternalTokenProperties properties, PermissionService permissionService,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.permissionService = permissionService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!tokenMatches(request.getHeader(TOKEN_HEADER))) {
            log.warn("内部请求令牌缺失或不匹配 uri={}", request.getRequestURI());
            SecurityResponseWriter.write(response, ErrorCode.UNAUTHORIZED, objectMapper);
            return;
        }
        Long actorUserId = parseActorUserId(request.getHeader(ACTOR_HEADER));
        if (actorUserId == null) {
            log.warn("内部请求缺少合法的操作人标识 uri={}", request.getRequestURI());
            SecurityResponseWriter.write(response, ErrorCode.UNAUTHORIZED, objectMapper);
            return;
        }
        LoginUser loginUser = permissionService.getLoginUser(actorUserId);
        if (loginUser == null || !loginUser.isEnabled()) {
            log.warn("内部请求操作人不存在或已禁用 actorUserId={}", actorUserId);
            SecurityResponseWriter.write(response, ErrorCode.UNAUTHORIZED, objectMapper);
            return;
        }
        List<SimpleGrantedAuthority> authorities = new ArrayList<>(loginUser.getPermissions().size() + 1);
        loginUser.getPermissions().forEach(code -> authorities.add(new SimpleGrantedAuthority(code)));
        authorities.add(new SimpleGrantedAuthority(INTERNAL_ROLE));
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(loginUser, null, authorities);
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        try {
            filterChain.doFilter(request, response);
        } finally {
            // 异步请求（如 SSE）由容器线程继续持有上下文，普通请求立即清理
            if (!request.isAsyncStarted()) {
                SecurityContextHolder.clearContext();
            }
        }
    }

    private boolean tokenMatches(String provided) {
        String expected = properties.getToken();
        if (expected == null || expected.isBlank() || provided == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 解析操作人主键；缺失、非数字或非正数均视为非法。
     */
    static Long parseActorUserId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            long userId = Long.parseLong(value.trim());
            return userId > 0 ? userId : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
