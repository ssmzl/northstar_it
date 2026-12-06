package com.northstar.it.system.auth.vo;

import java.util.List;

/**
 * 登录响应：令牌与最小用户信息，不含权限码（权限通过 /auth/me 获取）。
 */
public class LoginResponse {

    private final String accessToken;
    private final String refreshToken;
    private final long expiresIn;
    private final AuthUserVO user;

    public LoginResponse(String accessToken, String refreshToken, long expiresIn, AuthUserVO user) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.expiresIn = expiresIn;
        this.user = user;
    }

    public String getAccessToken() {
        return accessToken;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    public long getExpiresIn() {
        return expiresIn;
    }

    public AuthUserVO getUser() {
        return user;
    }

    public record AuthUserVO(Long id, String username, String realName, String avatarUrl,
            Long departmentId, String departmentName, List<RoleItem> roles) {
    }

    public record RoleItem(String code, String name) {
    }
}
