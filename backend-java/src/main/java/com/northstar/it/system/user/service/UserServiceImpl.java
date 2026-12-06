package com.northstar.it.system.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.PermissionService;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.system.department.mapper.SysDepartmentMapper;
import com.northstar.it.system.department.service.DepartmentService;
import com.northstar.it.system.role.entity.SysRole;
import com.northstar.it.system.role.mapper.SysRoleMapper;
import com.northstar.it.system.user.dto.UserCreateRequest;
import com.northstar.it.system.user.dto.UserQuery;
import com.northstar.it.system.user.dto.UserUpdateRequest;
import com.northstar.it.system.user.entity.SysUser;
import com.northstar.it.system.user.entity.SysUserRole;
import com.northstar.it.system.user.mapper.SysUserMapper;
import com.northstar.it.system.user.mapper.SysUserRoleMapper;
import com.northstar.it.system.user.mapper.UserRoleView;
import com.northstar.it.system.user.vo.PasswordResetVO;
import com.northstar.it.system.user.vo.UserVO;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserServiceImpl implements UserService {

    private static final String ADMIN_ROLE_CODE = "ADMIN";
    private static final String PASSWORD_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SysUserMapper userMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysRoleMapper roleMapper;
    private final SysDepartmentMapper departmentMapper;
    private final DepartmentService departmentService;
    private final PasswordEncoder passwordEncoder;
    private final PermissionService permissionService;
    private final com.northstar.it.system.auth.service.RefreshTokenStore refreshTokenStore;

    public UserServiceImpl(SysUserMapper userMapper, SysUserRoleMapper userRoleMapper, SysRoleMapper roleMapper,
            SysDepartmentMapper departmentMapper, DepartmentService departmentService,
            PasswordEncoder passwordEncoder, PermissionService permissionService,
            com.northstar.it.system.auth.service.RefreshTokenStore refreshTokenStore) {
        this.userMapper = userMapper;
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.departmentMapper = departmentMapper;
        this.departmentService = departmentService;
        this.passwordEncoder = passwordEncoder;
        this.permissionService = permissionService;
        this.refreshTokenStore = refreshTokenStore;
    }

    @Override
    public PageResult<UserVO> page(UserQuery query) {
        long pageNum = Math.max(1, query.getPageNum());
        long pageSize = Math.min(100, Math.max(1, query.getPageSize()));
        Page<SysUser> page = new Page<>(pageNum, pageSize);
        userMapper.selectPage(page, Wrappers.<SysUser>lambdaQuery()
                .and(query.getKeyword() != null && !query.getKeyword().isBlank(), wrapper -> wrapper
                        .like(SysUser::getUsername, query.getKeyword().trim())
                        .or()
                        .like(SysUser::getRealName, query.getKeyword().trim()))
                .eq(query.getDepartmentId() != null, SysUser::getDepartmentId, query.getDepartmentId())
                .eq(query.getStatus() != null, SysUser::getStatus, query.getStatus())
                .inSql(query.getRoleId() != null, SysUser::getId,
                        "SELECT user_id FROM sys_user_role WHERE role_id = " + query.getRoleId())
                .orderByDesc(SysUser::getId));
        return PageResult.of(toVOList(page.getRecords()), page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    @Transactional
    public UserVO create(UserCreateRequest request) {
        String username = request.getUsername().trim();
        Long exists = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, username));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "用户名已存在");
        }
        String email = normalizeEmail(request.getEmail());
        assertEmailAvailable(email, null);
        if (request.getDepartmentId() != null) {
            departmentService.getRequired(request.getDepartmentId());
        }
        Set<Long> roleIds = request.getRoleIds() == null ? Set.of() : new LinkedHashSet<>(request.getRoleIds());
        validateRoles(roleIds);

        SysUser user = new SysUser();
        user.setUsername(username);
        user.setRealName(request.getRealName().trim());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setEmail(email);
        user.setPhone(request.getPhone());
        user.setDepartmentId(request.getDepartmentId());
        user.setJobTitle(request.getJobTitle());
        user.setStatus(1);
        userMapper.insert(user);
        roleIds.forEach(roleId -> userRoleMapper.insert(new SysUserRole(user.getId(), roleId)));
        return detail(user.getId());
    }

    @Override
    public UserVO detail(Long id) {
        SysUser user = getRequired(id);
        return toVOList(List.of(user)).get(0);
    }

    @Override
    @Transactional
    public void update(Long id, UserUpdateRequest request) {
        getRequired(id);
        String email = normalizeEmail(request.getEmail());
        assertEmailAvailable(email, id);
        if (request.getDepartmentId() != null) {
            departmentService.getRequired(request.getDepartmentId());
        }
        SysUser update = new SysUser();
        update.setId(id);
        update.setRealName(request.getRealName().trim());
        update.setEmail(email);
        update.setPhone(request.getPhone());
        update.setDepartmentId(request.getDepartmentId());
        update.setJobTitle(request.getJobTitle());
        userMapper.updateById(update);
        // 姓名与部门会进入权限快照与历史快照，变更后刷新缓存
        permissionService.evictAfterCommit(List.of(id));
    }

    @Override
    @Transactional
    public void updateStatus(Long id, Integer status) {
        getRequired(id);
        SysUser update = new SysUser();
        update.setId(id);
        update.setStatus(status);
        userMapper.updateById(update);
        if (status != null && status == 0) {
            refreshTokenStore.removeAll(id);
        }
        permissionService.evictAfterCommit(List.of(id));
    }

    @Override
    @Transactional
    public void updateRoles(Long id, List<Long> roleIds) {
        getRequired(id);
        Set<Long> distinctIds = roleIds == null ? Set.of() : new LinkedHashSet<>(roleIds);
        validateRoles(distinctIds);
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, id));
        distinctIds.forEach(roleId -> userRoleMapper.insert(new SysUserRole(id, roleId)));
        permissionService.evictAfterCommit(List.of(id));
    }

    @Override
    @Transactional
    public PasswordResetVO resetPassword(Long id) {
        getRequired(id);
        String rawPassword = generatePassword(12);
        SysUser update = new SysUser();
        update.setId(id);
        update.setPasswordHash(passwordEncoder.encode(rawPassword));
        userMapper.updateById(update);
        refreshTokenStore.removeAll(id);
        return new PasswordResetVO(rawPassword);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        SysUser user = getRequired(id);
        Long currentUserId = SecurityUtils.currentUserId();
        if (currentUserId.equals(id)) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "不能删除当前登录账号");
        }
        boolean isAdmin = userMapper.selectUserRoles(List.of(id)).stream()
                .anyMatch(role -> ADMIN_ROLE_CODE.equals(role.getCode()));
        if (isAdmin && userMapper.countOtherEnabledUsersByRoleCode(ADMIN_ROLE_CODE, user.getId()) == 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "必须保留至少一名启用状态的管理员");
        }
        refreshTokenStore.removeAll(id);
        userMapper.deleteById(id);
        permissionService.evictAfterCommit(List.of(id));
    }

    private SysUser getRequired(Long id) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        return user;
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.trim();
    }

    private void assertEmailAvailable(String email, Long excludeUserId) {
        if (email == null) {
            return;
        }
        Long count = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getEmail, email)
                .ne(excludeUserId != null, SysUser::getId, excludeUserId));
        if (count != null && count > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "邮箱已被使用");
        }
    }

    private void validateRoles(Set<Long> roleIds) {
        if (roleIds.isEmpty()) {
            return;
        }
        Long existing = roleMapper.selectCount(Wrappers.<SysRole>lambdaQuery()
                .in(SysRole::getId, roleIds));
        if (existing == null || existing != roleIds.size()) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "存在无效的角色");
        }
    }

    private List<UserVO> toVOList(List<SysUser> users) {
        if (users.isEmpty()) {
            return List.of();
        }
        List<Long> userIds = users.stream().map(SysUser::getId).toList();
        Set<Long> departmentIds = users.stream()
                .map(SysUser::getDepartmentId)
                .filter(id -> id != null)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, String> departmentNames = new LinkedHashMap<>();
        if (!departmentIds.isEmpty()) {
            departmentMapper.selectBatchIds(departmentIds)
                    .forEach(dept -> departmentNames.put(dept.getId(), dept.getName()));
        }
        Map<Long, List<UserRoleView>> roleMap = userMapper.selectUserRoles(userIds).stream()
                .collect(Collectors.groupingBy(UserRoleView::getUserId));

        List<UserVO> result = new ArrayList<>(users.size());
        for (SysUser user : users) {
            UserVO vo = new UserVO();
            vo.setId(user.getId());
            vo.setUsername(user.getUsername());
            vo.setRealName(user.getRealName());
            vo.setEmail(user.getEmail());
            vo.setPhone(user.getPhone());
            vo.setDepartmentId(user.getDepartmentId());
            vo.setDepartmentName(departmentNames.get(user.getDepartmentId()));
            vo.setJobTitle(user.getJobTitle());
            vo.setStatus(user.getStatus());
            vo.setLastLoginAt(user.getLastLoginAt());
            vo.setCreatedAt(user.getCreatedAt());
            List<UserRoleView> roles = roleMap.getOrDefault(user.getId(), List.of());
            vo.setRoles(roles.stream()
                    .map(role -> new UserVO.RoleItem(role.getRoleId(), role.getCode(), role.getName()))
                    .toList());
            vo.setRoleIds(roles.stream().map(UserRoleView::getRoleId).toList());
            result.add(vo);
        }
        return result;
    }

    private String generatePassword(int length) {
        StringBuilder builder = new StringBuilder(length);
        builder.append("ABCDEFGHJKLMNPQRSTUVWXYZ".charAt(RANDOM.nextInt(24)));
        builder.append("abcdefghijkmnpqrstuvwxyz".charAt(RANDOM.nextInt(24)));
        builder.append("23456789".charAt(RANDOM.nextInt(8)));
        for (int i = 3; i < length; i++) {
            builder.append(PASSWORD_CHARS.charAt(RANDOM.nextInt(PASSWORD_CHARS.length())));
        }
        List<Character> chars = new ArrayList<>();
        for (char c : builder.toString().toCharArray()) {
            chars.add(c);
        }
        java.util.Collections.shuffle(chars, RANDOM);
        StringBuilder shuffled = new StringBuilder(length);
        chars.forEach(shuffled::append);
        return shuffled.toString();
    }
}
