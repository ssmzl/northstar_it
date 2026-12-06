package com.northstar.it.system.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.northstar.it.system.user.entity.SysUser;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    @Select("""
            <script>
            SELECT ur.user_id, r.id AS role_id, r.code, r.name
            FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id
            WHERE ur.user_id IN
            <foreach collection='userIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>
            </script>
            """)
    List<UserRoleView> selectUserRoles(@Param("userIds") Collection<Long> userIds);

    @Select("""
            SELECT COUNT(*) FROM sys_user u
            JOIN sys_user_role ur ON ur.user_id = u.id
            JOIN sys_role r ON r.id = ur.role_id
            WHERE u.deleted = 0 AND u.status = 1 AND r.deleted = 0 AND r.code = #{roleCode}
              AND u.id <> #{excludeUserId}
            """)
    long countOtherEnabledUsersByRoleCode(@Param("roleCode") String roleCode,
            @Param("excludeUserId") Long excludeUserId);

    @Select("""
            SELECT u.id FROM sys_user u
            JOIN sys_user_role ur ON ur.user_id = u.id
            JOIN sys_role r ON r.id = ur.role_id
            WHERE u.deleted = 0 AND u.status = 1 AND r.deleted = 0 AND r.code = #{roleCode}
            """)
    List<Long> selectUserIdsByRoleCode(@Param("roleCode") String roleCode);

    /**
     * 拥有指定权限码的启用用户，用于工单分派下拉。
     */
    @Select("""
            SELECT DISTINCT u.* FROM sys_user u
            JOIN sys_user_role ur ON ur.user_id = u.id
            JOIN sys_role r ON r.id = ur.role_id
            JOIN sys_role_permission rp ON rp.role_id = r.id
            JOIN sys_permission p ON p.id = rp.permission_id
            WHERE p.code = #{permissionCode}
              AND u.deleted = 0 AND u.status = 1
              AND r.deleted = 0 AND r.status = 1
              AND p.deleted = 0 AND p.status = 1
            ORDER BY u.id ASC
            """)
    List<SysUser> selectEnabledUsersByPermission(@Param("permissionCode") String permissionCode);
}
