package com.northstar.it.system.department.service;

import com.northstar.it.system.department.dto.DepartmentCreateRequest;
import com.northstar.it.system.department.dto.DepartmentUpdateRequest;
import com.northstar.it.system.department.entity.SysDepartment;
import com.northstar.it.system.department.vo.DepartmentNodeVO;
import java.util.List;

public interface DepartmentService {

    List<DepartmentNodeVO> tree();

    DepartmentNodeVO create(DepartmentCreateRequest request);

    void update(Long id, DepartmentUpdateRequest request);

    void delete(Long id);

    /**
     * 校验部门存在，供用户/工单等模块复用。
     */
    SysDepartment getRequired(Long id);
}
