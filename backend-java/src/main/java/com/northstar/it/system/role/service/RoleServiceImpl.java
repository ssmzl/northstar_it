package com.northstar.it.system.role.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.PermissionService;
import com.northstar.it.system.permission.entity.SysPermission;
import com.northstar.it.system.permission.mapper.SysPermissionMapper;
import com.northstar.it.system.role.dto.RoleCreateRequest;
import com.northstar.it.system.role.dto.RoleUpdateRequest;
import com.northstar.it.system.role.entity.SysRole;
import com.northstar.it.system.role.entity.SysRolePermission;
import com.northstar.it.system.role.mapper.SysRoleMapper;
import com.northstar.it.system.role.mapper.SysRolePermissionMapper;
import com.northstar.it.system.role.vo.RoleVO;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoleServiceImpl implements RoleService {

    private final SysRoleMapper roleMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final SysPermissionMapper permissionMapper;
    private final PermissionService permissionService;

    public RoleServiceImpl(SysRoleMapper roleMapper, SysRolePermissionMapper rolePermissionMapper,
            SysPermissionMapper permissionMapper, PermissionService permissionService) {
        this.roleMapper = roleMapper;
        this.rolePermissionMapper = rolePermissionMapper;
        this.permissionMapper = permissionMapper;
        this.permissionService = permissionService;
    }

    @Override
    public PageResult<RoleVO> page(String keyword, long pageNum, long pageSize) {
        Page<SysRole> page = new Page<>(pageNum, pageSize);
        roleMapper.selectPage(page, Wrappers.<SysRole>lambdaQuery()
                .and(keyword != null && !keyword.isBlank(), wrapper -> wrapper
                        .like(SysRole::getName, keyword.trim())
                        .or()
                        .like(SysRole::getCode, keyword.trim()))
                .orderByAsc(SysRole::getSort)
                .orderByAsc(SysRole::getId));
        List<RoleVO> items = page.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(items, page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public List<RoleVO> listEnabled() {
        return roleMapper.selectList(Wrappers.<SysRole>lambdaQuery()
                        .eq(SysRole::getStatus, 1)
                        .orderByAsc(SysRole::getSort)
                        .orderByAsc(SysRole::getId))
                .stream().map(this::toVO).toList();
    }

    @Override
    @Transactional
    public RoleVO create(RoleCreateRequest request) {
        Long exists = roleMapper.selectCount(Wrappers.<SysRole>lambdaQuery()
                .eq(SysRole::getCode, request.getCode().trim()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "角色编码已存在");
        }
        SysRole role = new SysRole();
        role.setCode(request.getCode().trim());
        role.setName(request.getName().trim());
        role.setDescription(request.getDescription());
        role.setDataScope(request.getDataScope());
        role.setBuiltin(0);
        role.setSort(0);
        role.setStatus(1);
        roleMapper.insert(role);
        return detail(role.getId());
    }

    @Override
    public RoleVO detail(Long id) {
        SysRole role = getRequired(id);
        RoleVO vo = toVO(role);
        vo.setPermissionIds(rolePermissionMapper.selectList(Wrappers.<SysRolePermission>lambdaQuery()
                        .eq(SysRolePermission::getRoleId, id))
                .stream().map(SysRolePermission::getPermissionId).toList());
        return vo;
    }

    @Override
    @Transactional
    public void update(Long id, RoleUpdateRequest request) {
        getRequired(id);
        SysRole update = new SysRole();
        update.setId(id);
        update.setName(request.getName().trim());
        update.setDescription(request.getDescription());
        update.setDataScope(request.getDataScope());
        roleMapper.updateById(update);
        permissionService.evictAfterCommit(roleMapper.selectUserIdsByRoleId(id));
    }

    @Override
    @Transactional
    public void delete(Long id) {
        SysRole role = getRequired(id);
        if (role.getBuiltin() != null && role.getBuiltin() == 1) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "内置角色不可删除");
        }
        if (roleMapper.countUsersByRoleId(id) > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "角色仍有关联用户，无法删除");
        }
        List<Long> affectedUserIds = roleMapper.selectUserIdsByRoleId(id);
        rolePermissionMapper.delete(Wrappers.<SysRolePermission>lambdaQuery()
                .eq(SysRolePermission::getRoleId, id));
        roleMapper.deleteById(id);
        permissionService.evictAfterCommit(affectedUserIds);
    }

    @Override
    @Transactional
    public void assignPermissions(Long id, List<Long> permissionIds) {
        getRequired(id);
        Set<Long> distinctIds = new LinkedHashSet<>(permissionIds);
        if (!distinctIds.isEmpty()) {
            Long existing = permissionMapper.selectCount(Wrappers.<SysPermission>lambdaQuery()
                    .in(SysPermission::getId, distinctIds));
            if (existing == null || existing != distinctIds.size()) {
                throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "存在无效的权限点");
            }
        }
        rolePermissionMapper.delete(Wrappers.<SysRolePermission>lambdaQuery()
                .eq(SysRolePermission::getRoleId, id));
        for (Long permissionId : distinctIds) {
            rolePermissionMapper.insert(new SysRolePermission(id, permissionId));
        }
        permissionService.evictAfterCommit(roleMapper.selectUserIdsByRoleId(id));
    }

    private SysRole getRequired(Long id) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        return role;
    }

    private RoleVO toVO(SysRole role) {
        RoleVO vo = new RoleVO();
        vo.setId(role.getId());
        vo.setCode(role.getCode());
        vo.setName(role.getName());
        vo.setDescription(role.getDescription());
        vo.setDataScope(role.getDataScope());
        vo.setBuiltin(role.getBuiltin());
        vo.setStatus(role.getStatus());
        vo.setUserCount(roleMapper.countUsersByRoleId(role.getId()));
        vo.setCreatedAt(role.getCreatedAt());
        return vo;
    }
}
