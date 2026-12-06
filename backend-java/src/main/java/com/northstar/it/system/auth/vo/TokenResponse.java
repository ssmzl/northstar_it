package com.northstar.it.system.auth.vo;

/**
 * 刷新令牌响应：不重复返回用户信息，前端继续使用既有用户态。
 */
public class TokenResponse {

    private final String accessToken;
    private final String refreshToken;
    private final long expiresIn;

    public TokenResponse(String accessToken, String refreshToken, long expiresIn) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.expiresIn = expiresIn;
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
}
