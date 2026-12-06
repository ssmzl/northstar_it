package com.northstar.it.system.department.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.northstar.it.system.department.entity.SysDepartment;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysDepartmentMapper extends BaseMapper<SysDepartment> {

    /**
     * 部门自身及所有下级部门，用于 DEPT 数据范围。
     */
    @Select("""
            SELECT id FROM sys_department
            WHERE deleted = 0 AND (id = #{deptId} OR path LIKE CONCAT('%/', #{deptId}, '/%'))
            """)
    List<Long> selectSubtreeIds(@Param("deptId") Long deptId);
}
