package com.northstar.it.system.auth.service;

import com.northstar.it.system.auth.dto.ChangePasswordRequest;
import com.northstar.it.system.auth.dto.LoginRequest;
import com.northstar.it.system.auth.dto.LogoutRequest;
import com.northstar.it.system.auth.dto.RefreshTokenRequest;
import com.northstar.it.system.auth.vo.CurrentUserVO;
import com.northstar.it.system.auth.vo.LoginResponse;
import com.northstar.it.system.auth.vo.TokenResponse;

public interface AuthService {

    LoginResponse login(LoginRequest request, String clientIp);

    TokenResponse refresh(RefreshTokenRequest request);

    void logout(LogoutRequest request, String authorizationHeader);

    CurrentUserVO currentUser();

    void changePassword(ChangePasswordRequest request);
}
