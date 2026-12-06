package com.northstar.it.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.system.department.entity.SysDepartment;
import com.northstar.it.system.department.mapper.SysDepartmentMapper;
import com.northstar.it.system.permission.mapper.SysPermissionMapper;
import com.northstar.it.system.role.entity.SysRole;
import com.northstar.it.system.role.mapper.SysRoleMapper;
import com.northstar.it.system.user.entity.SysUser;
import com.northstar.it.system.user.mapper.SysUserMapper;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 权限快照服务：登录后每次请求从 Redis 读取，未命中回源数据库。
 * 角色、授权或账号状态变化后必须在事务提交后删除缓存，避免读到未提交数据。
 */
@Service
public class PermissionService {

    private static final Logger log = LoggerFactory.getLogger(PermissionService.class);

    private static final String CACHE_KEY_PREFIX = "northstar:user:perm:";
    private static final Duration CACHE_TTL = Duration.ofMinutes(30);

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysPermissionMapper permissionMapper;
    private final SysDepartmentMapper departmentMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public PermissionService(SysUserMapper userMapper, SysRoleMapper roleMapper,
            SysPermissionMapper permissionMapper, SysDepartmentMapper departmentMapper,
            StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.permissionMapper = permissionMapper;
        this.departmentMapper = departmentMapper;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 读取登录用户快照；用户不存在或被禁用时返回 null。
     */
    public LoginUser getLoginUser(Long userId) {
        if (userId == null) {
            return null;
        }
        String cacheKey = CACHE_KEY_PREFIX + userId;
        String cached = redisTemplate.opsForValue().get(cacheKey);
        if (cached != null) {
            try {
                return objectMapper.readValue(cached, LoginUser.class);
            } catch (Exception ex) {
                log.warn("权限缓存反序列化失败，将回源数据库 userId={}", userId);
                redisTemplate.delete(cacheKey);
            }
        }
        LoginUser loginUser = loadFromDatabase(userId);
        if (loginUser != null) {
            try {
                redisTemplate.opsForValue().set(cacheKey, objectMapper.writeValueAsString(loginUser), CACHE_TTL);
            } catch (Exception ex) {
                log.warn("权限缓存写入失败 userId={}", userId, ex);
            }
        }
        return loginUser;
    }

    private LoginUser loadFromDatabase(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            return null;
        }
        List<SysRole> roles = roleMapper.selectEnabledByUserId(userId);
        Set<String> permissions = new LinkedHashSet<>(permissionMapper.selectCodesByUserId(userId));
        DataScope dataScope = DataScope.SELF;
        List<String> roleCodes = roles.stream().map(SysRole::getCode).toList();
        for (SysRole role : roles) {
            dataScope = DataScope.widest(dataScope, parseDataScope(role.getDataScope()));
        }
        LoginUser loginUser = new LoginUser();
        loginUser.setUserId(user.getId());
        loginUser.setUsername(user.getUsername());
        loginUser.setRealName(user.getRealName());
        loginUser.setAvatarUrl(user.getAvatarUrl());
        loginUser.setDepartmentId(user.getDepartmentId());
        if (user.getDepartmentId() != null) {
            SysDepartment department = departmentMapper.selectById(user.getDepartmentId());
            loginUser.setDepartmentName(department == null ? null : department.getName());
        }
        loginUser.setRoleCodes(roleCodes);
        loginUser.setPermissions(permissions);
        loginUser.setDataScope(dataScope);
        loginUser.setStatus(user.getStatus());
        return loginUser;
    }

    private DataScope parseDataScope(String value) {
        try {
            return value == null ? DataScope.SELF : DataScope.valueOf(value);
        } catch (IllegalArgumentException ex) {
            return DataScope.SELF;
        }
    }

    public void evict(Long userId) {
        if (userId != null) {
            redisTemplate.delete(CACHE_KEY_PREFIX + userId);
        }
    }

    /**
     * 事务内调用时延迟到提交后删除缓存；无事务时立即删除。
     */
    public void evictAfterCommit(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        Set<Long> targets = new LinkedHashSet<>(userIds);
        Runnable task = () -> targets.forEach(this::evict);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }
}
