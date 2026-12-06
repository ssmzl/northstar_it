package com.northstar.it.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.common.exception.ErrorCode;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 解析 Bearer 令牌并加载权限快照。令牌无效、被加入黑名单或账号被禁用时返回 40101/40102。
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";
    public static final String BLACKLIST_KEY_PREFIX = "northstar:auth:blacklist:";

    private final JwtTokenProvider tokenProvider;
    private final PermissionService permissionService;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public JwtAuthFilter(JwtTokenProvider tokenProvider, PermissionService permissionService,
            StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.tokenProvider = tokenProvider;
        this.permissionService = permissionService;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        try {
            JwtTokenProvider.ParsedToken parsed = tokenProvider.parse(token);
            if (!JwtTokenProvider.TYPE_ACCESS.equals(parsed.type())) {
                SecurityResponseWriter.write(response, ErrorCode.UNAUTHORIZED, objectMapper);
                return;
            }
            if (Boolean.TRUE.equals(redisTemplate.hasKey(BLACKLIST_KEY_PREFIX + parsed.jti()))) {
                SecurityResponseWriter.write(response, ErrorCode.UNAUTHORIZED, objectMapper);
                return;
            }
            LoginUser loginUser = permissionService.getLoginUser(parsed.userId());
            if (loginUser == null || !loginUser.isEnabled()) {
                SecurityResponseWriter.write(response, ErrorCode.UNAUTHORIZED, objectMapper);
                return;
            }
            List<SimpleGrantedAuthority> authorities = loginUser.getPermissions().stream()
                    .map(SimpleGrantedAuthority::new)
                    .toList();
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(loginUser, null, authorities);
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
            filterChain.doFilter(request, response);
        } catch (ExpiredJwtException ex) {
            SecurityResponseWriter.write(response, ErrorCode.TOKEN_EXPIRED, objectMapper);
        } catch (JwtException | IllegalArgumentException ex) {
            SecurityResponseWriter.write(response, ErrorCode.UNAUTHORIZED, objectMapper);
        }
    }
}
