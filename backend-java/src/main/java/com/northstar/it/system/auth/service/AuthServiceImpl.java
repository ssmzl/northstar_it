package com.northstar.it.system.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.JwtAuthFilter;
import com.northstar.it.common.security.JwtTokenProvider;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.system.auth.dto.ChangePasswordRequest;
import com.northstar.it.system.auth.dto.LoginRequest;
import com.northstar.it.system.auth.dto.LogoutRequest;
import com.northstar.it.system.auth.dto.RefreshTokenRequest;
import com.northstar.it.system.auth.vo.CurrentUserVO;
import com.northstar.it.system.auth.vo.LoginResponse;
import com.northstar.it.system.auth.vo.TokenResponse;
import com.northstar.it.system.department.entity.SysDepartment;
import com.northstar.it.system.department.mapper.SysDepartmentMapper;
import com.northstar.it.system.role.mapper.SysRoleMapper;
import com.northstar.it.system.user.entity.SysUser;
import com.northstar.it.system.user.mapper.SysUserMapper;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthServiceImpl implements AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysDepartmentMapper departmentMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider tokenProvider;
    private final RefreshTokenStore refreshTokenStore;
    private final LoginAttemptGuard loginAttemptGuard;
    private final StringRedisTemplate redisTemplate;

    public AuthServiceImpl(SysUserMapper userMapper, SysRoleMapper roleMapper,
            SysDepartmentMapper departmentMapper, PasswordEncoder passwordEncoder,
            JwtTokenProvider tokenProvider, RefreshTokenStore refreshTokenStore,
            LoginAttemptGuard loginAttemptGuard, StringRedisTemplate redisTemplate) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.departmentMapper = departmentMapper;
        this.passwordEncoder = passwordEncoder;
        this.tokenProvider = tokenProvider;
        this.refreshTokenStore = refreshTokenStore;
        this.loginAttemptGuard = loginAttemptGuard;
        this.redisTemplate = redisTemplate;
    }

    @Override
    @Transactional
    public LoginResponse login(LoginRequest request, String clientIp) {
        loginAttemptGuard.checkAllowed(clientIp);
        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, request.getUsername().trim()));
        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            loginAttemptGuard.recordFailure(clientIp);
            throw new BizException(ErrorCode.UNAUTHORIZED, "用户名或密码错误");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "账号已被禁用，请联系管理员");
        }
        loginAttemptGuard.clear(clientIp);

        SysUser update = new SysUser();
        update.setId(user.getId());
        update.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(update);

        JwtTokenProvider.IssuedToken access = tokenProvider.issueAccessToken(user.getId(), user.getUsername());
        JwtTokenProvider.IssuedToken refresh = tokenProvider.issueRefreshToken(user.getId(), user.getUsername());
        refreshTokenStore.save(user.getId(), refresh.jti());

        List<LoginResponse.RoleItem> roles = roleMapper.selectEnabledByUserId(user.getId()).stream()
                .map(role -> new LoginResponse.RoleItem(role.getCode(), role.getName()))
                .toList();
        String departmentName = null;
        if (user.getDepartmentId() != null) {
            SysDepartment department = departmentMapper.selectById(user.getDepartmentId());
            departmentName = department == null ? null : department.getName();
        }
        LoginResponse.AuthUserVO userVO = new LoginResponse.AuthUserVO(user.getId(), user.getUsername(),
                user.getRealName(), user.getAvatarUrl(), user.getDepartmentId(), departmentName, roles);
        return new LoginResponse(access.token(), refresh.token(), tokenProvider.getAccessTokenTtlSeconds(), userVO);
    }

    @Override
    public TokenResponse refresh(RefreshTokenRequest request) {
        JwtTokenProvider.ParsedToken parsed;
        try {
            parsed = tokenProvider.parse(request.getRefreshToken());
        } catch (ExpiredJwtException ex) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED, "刷新令牌已过期，请重新登录");
        } catch (JwtException | IllegalArgumentException ex) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "刷新令牌无效");
        }
        if (!JwtTokenProvider.TYPE_REFRESH.equals(parsed.type())
                || !refreshTokenStore.exists(parsed.userId(), parsed.jti())) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "刷新令牌无效或已被使用");
        }
        SysUser user = userMapper.selectById(parsed.userId());
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "账号不可用");
        }
        // 一次性轮换：旧 jti 立即失效
        refreshTokenStore.remove(parsed.userId(), parsed.jti());
        JwtTokenProvider.IssuedToken access = tokenProvider.issueAccessToken(user.getId(), user.getUsername());
        JwtTokenProvider.IssuedToken refresh = tokenProvider.issueRefreshToken(user.getId(), user.getUsername());
        refreshTokenStore.save(user.getId(), refresh.jti());
        return new TokenResponse(access.token(), refresh.token(), tokenProvider.getAccessTokenTtlSeconds());
    }

    @Override
    public void logout(LogoutRequest request, String authorizationHeader) {
        try {
            JwtTokenProvider.ParsedToken refreshToken = tokenProvider.parse(request.getRefreshToken());
            if (JwtTokenProvider.TYPE_REFRESH.equals(refreshToken.type())) {
                refreshTokenStore.remove(refreshToken.userId(), refreshToken.jti());
            }
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("注销时刷新令牌已失效，忽略");
        }
        blacklistAccessToken(authorizationHeader);
    }

    private void blacklistAccessToken(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(BEARER_PREFIX)) {
            return;
        }
        try {
            JwtTokenProvider.ParsedToken accessToken =
                    tokenProvider.parse(authorizationHeader.substring(BEARER_PREFIX.length()).trim());
            long ttlSeconds = Duration.between(Instant.now(), accessToken.expiresAt()).getSeconds();
            if (ttlSeconds > 0) {
                redisTemplate.opsForValue().set(
                        JwtAuthFilter.BLACKLIST_KEY_PREFIX + accessToken.jti(),
                        "1", Duration.ofSeconds(ttlSeconds));
            }
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("注销时访问令牌已失效，无需拉黑");
        }
    }

    @Override
    public CurrentUserVO currentUser() {
        LoginUser loginUser = SecurityUtils.currentUser();
        SysUser user = userMapper.selectById(loginUser.getUserId());
        if (user == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        List<CurrentUserVO.RoleItem> roles = roleMapper.selectEnabledByUserId(user.getId()).stream()
                .map(role -> new CurrentUserVO.RoleItem(role.getCode(), role.getName()))
                .toList();
        CurrentUserVO.Department department = user.getDepartmentId() == null ? null
                : new CurrentUserVO.Department(user.getDepartmentId(), loginUser.getDepartmentName());
        return new CurrentUserVO(user.getId(), user.getUsername(), user.getRealName(), user.getAvatarUrl(),
                department, roles, loginUser.getPermissions(), loginUser.getDataScope());
    }

    @Override
    @Transactional
    public void changePassword(ChangePasswordRequest request) {
        LoginUser loginUser = SecurityUtils.currentUser();
        SysUser user = userMapper.selectById(loginUser.getUserId());
        if (user == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash())) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "原密码不正确");
        }
        if (passwordEncoder.matches(request.getNewPassword(), user.getPasswordHash())) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "新密码不能与原密码相同");
        }
        SysUser update = new SysUser();
        update.setId(user.getId());
        update.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userMapper.updateById(update);
        refreshTokenStore.removeAll(user.getId());
    }
}
