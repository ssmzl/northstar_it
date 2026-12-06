package com.northstar.it.ticket.domain;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.northstar.it.common.security.DataScope;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.system.department.mapper.SysDepartmentMapper;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.enums.TicketStatus;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 工单数据范围：服务端统一拼装可见条件，前端传入的用户/部门只能作为筛选条件。
 * 可见条件：ALL / 部门子树 / 本人申请或处理 / 待分派池（需 ticket:read:pool）。
 */
@Component
public class TicketDataScopeResolver {

    public static final String PERMISSION_READ_POOL = "ticket:read:pool";

    private final SysDepartmentMapper departmentMapper;

    public TicketDataScopeResolver(SysDepartmentMapper departmentMapper) {
        this.departmentMapper = departmentMapper;
    }

    public void apply(QueryWrapper<SysTicket> wrapper, LoginUser user) {
        if (user.getDataScope() == DataScope.ALL) {
            return;
        }
        boolean poolVisible = user.hasPermission(PERMISSION_READ_POOL);
        List<Long> departmentIds = resolveDepartmentIds(user);
        wrapper.and(scope -> {
            scope.eq("applicant_id", user.getUserId())
                    .or()
                    .eq("assignee_id", user.getUserId());
            if (poolVisible) {
                scope.or().eq("status", TicketStatus.PENDING_ASSIGN.name());
            }
            if (!departmentIds.isEmpty()) {
                scope.or().in("department_id", departmentIds);
            }
        });
    }

    public boolean canSee(SysTicket ticket, LoginUser user) {
        if (user.getDataScope() == DataScope.ALL) {
            return true;
        }
        if (user.getUserId().equals(ticket.getApplicantId())
                || user.getUserId().equals(ticket.getAssigneeId())) {
            return true;
        }
        if (user.hasPermission(PERMISSION_READ_POOL)
                && TicketStatus.PENDING_ASSIGN.name().equals(ticket.getStatus())) {
            return true;
        }
        return user.getDataScope() == DataScope.DEPT
                && ticket.getDepartmentId() != null
                && resolveDepartmentIds(user).contains(ticket.getDepartmentId());
    }

    private List<Long> resolveDepartmentIds(LoginUser user) {
        if (user.getDataScope() != DataScope.DEPT || user.getDepartmentId() == null) {
            return List.of();
        }
        return departmentMapper.selectSubtreeIds(user.getDepartmentId());
    }
}
