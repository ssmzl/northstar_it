package com.northstar.it.system.auth.controller;

import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import com.northstar.it.system.auth.dto.ChangePasswordRequest;
import com.northstar.it.system.auth.dto.LoginRequest;
import com.northstar.it.system.auth.dto.LogoutRequest;
import com.northstar.it.system.auth.dto.RefreshTokenRequest;
import com.northstar.it.system.auth.service.AuthService;
import com.northstar.it.system.auth.vo.CurrentUserVO;
import com.northstar.it.system.auth.vo.LoginResponse;
import com.northstar.it.system.auth.vo.TokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "认证", description = "登录、刷新、注销、当前用户与修改密码")
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @Operation(summary = "登录")
    @AuditLog(action = "LOGIN", resourceType = "USER")
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest servletRequest) {
        return Result.success(authService.login(request, servletRequest.getRemoteAddr()));
    }

    @Operation(summary = "刷新令牌")
    @PostMapping("/refresh")
    public Result<TokenResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return Result.success(authService.refresh(request));
    }

    @Operation(summary = "注销")
    @AuditLog(action = "LOGOUT", resourceType = "USER")
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/logout")
    public Result<Void> logout(@Valid @RequestBody LogoutRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        authService.logout(request, authorization);
        return Result.success();
    }

    @Operation(summary = "当前用户信息")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/me")
    public Result<CurrentUserVO> me() {
        return Result.success(authService.currentUser());
    }

    @Operation(summary = "修改密码")
    @AuditLog(action = "CHANGE_PASSWORD", resourceType = "USER")
    @PreAuthorize("isAuthenticated()")
    @PutMapping("/password")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(request);
        return Result.success();
    }
}
