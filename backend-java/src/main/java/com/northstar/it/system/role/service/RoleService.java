package com.northstar.it.system.role.service;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.system.role.dto.RoleCreateRequest;
import com.northstar.it.system.role.dto.RoleUpdateRequest;
import com.northstar.it.system.role.vo.RoleVO;
import java.util.List;

public interface RoleService {

    PageResult<RoleVO> page(String keyword, long pageNum, long pageSize);

    List<RoleVO> listEnabled();

    RoleVO create(RoleCreateRequest request);

    RoleVO detail(Long id);

    void update(Long id, RoleUpdateRequest request);

    void delete(Long id);

    void assignPermissions(Long id, List<Long> permissionIds);
}
