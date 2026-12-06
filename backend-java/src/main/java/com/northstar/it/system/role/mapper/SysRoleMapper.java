package com.northstar.it.system.role.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.northstar.it.system.role.entity.SysRole;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysRoleMapper extends BaseMapper<SysRole> {

    @Select("""
            SELECT r.* FROM sys_role r
            JOIN sys_user_role ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId} AND r.deleted = 0 AND r.status = 1
            ORDER BY r.sort ASC, r.id ASC
            """)
    List<SysRole> selectEnabledByUserId(@Param("userId") Long userId);

    @Select("""
            SELECT ur.user_id FROM sys_user_role ur
            JOIN sys_role r ON r.id = ur.role_id
            WHERE ur.role_id = #{roleId}
            """)
    List<Long> selectUserIdsByRoleId(@Param("roleId") Long roleId);

    @Select("""
            SELECT COUNT(*) FROM sys_user_role ur
            JOIN sys_user u ON u.id = ur.user_id
            WHERE ur.role_id = #{roleId} AND u.deleted = 0
            """)
    long countUsersByRoleId(@Param("roleId") Long roleId);
}
