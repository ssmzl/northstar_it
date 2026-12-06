package com.northstar.it.system.department.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.system.department.dto.DepartmentCreateRequest;
import com.northstar.it.system.department.dto.DepartmentUpdateRequest;
import com.northstar.it.system.department.entity.SysDepartment;
import com.northstar.it.system.department.mapper.SysDepartmentMapper;
import com.northstar.it.system.department.vo.DepartmentNodeVO;
import com.northstar.it.system.user.entity.SysUser;
import com.northstar.it.system.user.mapper.SysUserMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DepartmentServiceImpl implements DepartmentService {

    private final SysDepartmentMapper departmentMapper;
    private final SysUserMapper userMapper;

    public DepartmentServiceImpl(SysDepartmentMapper departmentMapper, SysUserMapper userMapper) {
        this.departmentMapper = departmentMapper;
        this.userMapper = userMapper;
    }

    @Override
    public List<DepartmentNodeVO> tree() {
        List<SysDepartment> departments = departmentMapper.selectList(Wrappers.<SysDepartment>lambdaQuery()
                .orderByAsc(SysDepartment::getSort)
                .orderByAsc(SysDepartment::getId));
        Map<Long, String> leaderNames = new LinkedHashMap<>();
        List<Long> leaderIds = departments.stream()
                .map(SysDepartment::getLeaderUserId)
                .filter(id -> id != null)
                .distinct()
                .toList();
        if (!leaderIds.isEmpty()) {
            userMapper.selectBatchIds(leaderIds).forEach(user -> leaderNames.put(user.getId(), user.getRealName()));
        }
        Map<Long, DepartmentNodeVO> nodes = new LinkedHashMap<>();
        for (SysDepartment department : departments) {
            DepartmentNodeVO node = toNode(department, leaderNames.get(department.getLeaderUserId()));
            nodes.put(node.getId(), node);
        }
        List<DepartmentNodeVO> roots = new ArrayList<>();
        for (DepartmentNodeVO node : nodes.values()) {
            DepartmentNodeVO parent = nodes.get(node.getParentId());
            if (parent == null) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }

    @Override
    @Transactional
    public DepartmentNodeVO create(DepartmentCreateRequest request) {
        Long parentId = request.getParentId() == null ? 0L : request.getParentId();
        SysDepartment parent = null;
        if (parentId > 0) {
            parent = getRequired(parentId);
        }
        Long exists = departmentMapper.selectCount(Wrappers.<SysDepartment>lambdaQuery()
                .eq(SysDepartment::getCode, request.getCode()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "部门编码已存在");
        }
        SysDepartment department = new SysDepartment();
        department.setParentId(parentId);
        department.setName(request.getName().trim());
        department.setCode(request.getCode().trim());
        department.setSort(request.getSort() == null ? 0 : request.getSort());
        department.setLeaderUserId(request.getLeaderUserId());
        department.setStatus(1);
        department.setPath("");
        department.setDepth(1);
        departmentMapper.insert(department);

        int depth = parent == null ? 1 : parent.getDepth() + 1;
        String path = parent == null ? "/" + department.getId() + "/" : parent.getPath() + department.getId() + "/";
        SysDepartment update = new SysDepartment();
        update.setId(department.getId());
        update.setDepth(depth);
        update.setPath(path);
        departmentMapper.updateById(update);
        department.setDepth(depth);
        department.setPath(path);
        return toNode(department, null);
    }

    @Override
    @Transactional
    public void update(Long id, DepartmentUpdateRequest request) {
        getRequired(id);
        SysDepartment update = new SysDepartment();
        update.setId(id);
        update.setName(request.getName().trim());
        update.setSort(request.getSort());
        update.setLeaderUserId(request.getLeaderUserId());
        departmentMapper.updateById(update);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        getRequired(id);
        Long children = departmentMapper.selectCount(Wrappers.<SysDepartment>lambdaQuery()
                .eq(SysDepartment::getParentId, id));
        if (children != null && children > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "存在子部门，无法删除");
        }
        Long users = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getDepartmentId, id));
        if (users != null && users > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "部门下仍有用户，无法删除");
        }
        departmentMapper.deleteById(id);
    }

    @Override
    public SysDepartment getRequired(Long id) {
        if (id == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "部门 ID 不能为空");
        }
        SysDepartment department = departmentMapper.selectById(id);
        if (department == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "部门不存在");
        }
        return department;
    }

    private DepartmentNodeVO toNode(SysDepartment department, String leaderName) {
        DepartmentNodeVO node = new DepartmentNodeVO();
        node.setId(department.getId());
        node.setParentId(department.getParentId());
        node.setName(department.getName());
        node.setCode(department.getCode());
        node.setDepth(department.getDepth());
        node.setSort(department.getSort());
        node.setLeaderUserId(department.getLeaderUserId());
        node.setLeaderName(leaderName);
        node.setStatus(department.getStatus());
        return node;
    }
}
