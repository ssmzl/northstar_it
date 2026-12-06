package com.northstar.it.system.permission.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.northstar.it.system.permission.entity.SysPermission;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysPermissionMapper extends BaseMapper<SysPermission> {

    @Select("""
            SELECT DISTINCT p.code FROM sys_permission p
            JOIN sys_role_permission rp ON rp.permission_id = p.id
            JOIN sys_user_role ur ON ur.role_id = rp.role_id
            JOIN sys_role r ON r.id = ur.role_id
            WHERE ur.user_id = #{userId}
              AND p.deleted = 0 AND p.status = 1
              AND r.deleted = 0 AND r.status = 1
            """)
    List<String> selectCodesByUserId(@Param("userId") Long userId);
}
