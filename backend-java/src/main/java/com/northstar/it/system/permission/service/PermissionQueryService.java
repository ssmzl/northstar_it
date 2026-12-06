package com.northstar.it.system.permission.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.system.permission.entity.SysPermission;
import com.northstar.it.system.permission.mapper.SysPermissionMapper;
import com.northstar.it.system.permission.vo.PermissionNodeVO;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class PermissionQueryService {

    private final SysPermissionMapper permissionMapper;

    public PermissionQueryService(SysPermissionMapper permissionMapper) {
        this.permissionMapper = permissionMapper;
    }

    public List<PermissionNodeVO> tree() {
        List<SysPermission> permissions = permissionMapper.selectList(Wrappers.<SysPermission>lambdaQuery()
                .eq(SysPermission::getStatus, 1)
                .orderByAsc(SysPermission::getSort)
                .orderByAsc(SysPermission::getId));
        Map<Long, PermissionNodeVO> nodes = new LinkedHashMap<>();
        for (SysPermission permission : permissions) {
            PermissionNodeVO node = new PermissionNodeVO();
            node.setId(permission.getId());
            node.setParentId(permission.getParentId());
            node.setCode(permission.getCode());
            node.setName(permission.getName());
            node.setType(permission.getType());
            node.setModule(permission.getModule());
            node.setSort(permission.getSort());
            nodes.put(node.getId(), node);
        }
        List<PermissionNodeVO> roots = new ArrayList<>();
        for (PermissionNodeVO node : nodes.values()) {
            PermissionNodeVO parent = nodes.get(node.getParentId());
            if (parent == null) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }
}
