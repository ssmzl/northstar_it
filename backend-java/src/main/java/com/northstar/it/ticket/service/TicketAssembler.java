package com.northstar.it.ticket.service;

import com.northstar.it.common.security.LoginUser;
import com.northstar.it.system.department.entity.SysDepartment;
import com.northstar.it.system.department.mapper.SysDepartmentMapper;
import com.northstar.it.system.user.entity.SysUser;
import com.northstar.it.system.user.mapper.SysUserMapper;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.enums.TicketStatus;
import com.northstar.it.ticket.vo.TicketDetailVO;
import com.northstar.it.ticket.vo.TicketListItemVO;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 工单视图组装：批量补全用户/部门名称，避免逐条查询。
 */
@Component
public class TicketAssembler {

    private final SysUserMapper userMapper;
    private final SysDepartmentMapper departmentMapper;
    private final TicketActionPolicy actionPolicy;

    public TicketAssembler(SysUserMapper userMapper, SysDepartmentMapper departmentMapper,
            TicketActionPolicy actionPolicy) {
        this.userMapper = userMapper;
        this.departmentMapper = departmentMapper;
        this.actionPolicy = actionPolicy;
    }

    public TicketDetailVO toDetail(SysTicket ticket, LoginUser viewer) {
        Set<Long> userIds = new LinkedHashSet<>();
        userIds.add(ticket.getApplicantId());
        if (ticket.getAssigneeId() != null) {
            userIds.add(ticket.getAssigneeId());
        }
        Map<Long, SysUser> users = loadUsers(userIds);
        Map<Long, String> departmentNames = loadDepartmentNames(ticket.getDepartmentId() == null
                ? Set.of() : Set.of(ticket.getDepartmentId()));

        SysUser applicant = users.get(ticket.getApplicantId());
        TicketDetailVO vo = new TicketDetailVO();
        vo.setId(ticket.getId());
        vo.setTicketNo(ticket.getTicketNo());
        vo.setTitle(ticket.getTitle());
        vo.setDescription(ticket.getDescription());
        vo.setType(ticket.getType());
        vo.setPriority(ticket.getPriority());
        vo.setStatus(ticket.getStatus());
        vo.setSource(ticket.getSource());
        vo.setIssueCategory(ticket.getIssueCategory());
        if (applicant != null) {
            vo.setApplicant(new TicketDetailVO.Applicant(applicant.getId(), applicant.getRealName(),
                    ticket.getDepartmentId(), departmentNames.get(ticket.getDepartmentId())));
        } else {
            vo.setApplicant(new TicketDetailVO.Applicant(ticket.getApplicantId(), null,
                    ticket.getDepartmentId(), departmentNames.get(ticket.getDepartmentId())));
        }
        SysUser assignee = ticket.getAssigneeId() == null ? null : users.get(ticket.getAssigneeId());
        vo.setAssignee(assignee == null ? null
                : new TicketDetailVO.Assignee(assignee.getId(), assignee.getRealName()));
        vo.setFirstResponseAt(ticket.getFirstResponseAt());
        vo.setFirstResponseDueAt(ticket.getFirstResponseDueAt());
        vo.setResolvedAt(ticket.getResolvedAt());
        vo.setConfirmedAt(ticket.getConfirmedAt());
        vo.setClosedAt(ticket.getClosedAt());
        vo.setResolveDueAt(ticket.getResolveDueAt());
        vo.setSlaStatus(slaStatus(ticket));
        vo.setReopenCount(ticket.getReopenCount());
        vo.setAllowedActions(actionPolicy.allowedActions(ticket, viewer));
        vo.setVersion(ticket.getVersion());
        vo.setCreatedAt(ticket.getCreatedAt());
        vo.setUpdatedAt(ticket.getUpdatedAt());
        return vo;
    }

    public List<TicketListItemVO> toListItems(List<SysTicket> tickets) {
        if (tickets.isEmpty()) {
            return List.of();
        }
        Set<Long> userIds = new LinkedHashSet<>();
        Set<Long> departmentIds = new LinkedHashSet<>();
        for (SysTicket ticket : tickets) {
            userIds.add(ticket.getApplicantId());
            if (ticket.getAssigneeId() != null) {
                userIds.add(ticket.getAssigneeId());
            }
            if (ticket.getDepartmentId() != null) {
                departmentIds.add(ticket.getDepartmentId());
            }
        }
        Map<Long, SysUser> users = loadUsers(userIds);
        Map<Long, String> departmentNames = loadDepartmentNames(departmentIds);
        return tickets.stream().map(ticket -> {
            TicketListItemVO vo = new TicketListItemVO();
            vo.setId(ticket.getId());
            vo.setTicketNo(ticket.getTicketNo());
            vo.setTitle(ticket.getTitle());
            vo.setType(ticket.getType());
            vo.setPriority(ticket.getPriority());
            vo.setStatus(ticket.getStatus());
            SysUser applicant = users.get(ticket.getApplicantId());
            vo.setApplicantName(applicant == null ? null : applicant.getRealName());
            SysUser assignee = ticket.getAssigneeId() == null ? null : users.get(ticket.getAssigneeId());
            vo.setAssigneeName(assignee == null ? null : assignee.getRealName());
            vo.setDepartmentName(departmentNames.get(ticket.getDepartmentId()));
            vo.setSlaStatus(slaStatus(ticket));
            vo.setCreatedAt(ticket.getCreatedAt());
            vo.setUpdatedAt(ticket.getUpdatedAt());
            return vo;
        }).toList();
    }

    public String slaStatus(SysTicket ticket) {
        if (ticket.getStatus() == null) {
            return "NORMAL";
        }
        TicketStatus status = TicketStatus.valueOf(ticket.getStatus());
        if (status == TicketStatus.CLOSED || status == TicketStatus.CANCELLED) {
            return ticket.getSlaBreached() != null && ticket.getSlaBreached() == 1 ? "BREACHED" : "NORMAL";
        }
        if (ticket.getSlaBreached() != null && ticket.getSlaBreached() == 1) {
            return "BREACHED";
        }
        LocalDateTime dueAt = ticket.getResolveDueAt();
        if (dueAt == null) {
            return "NORMAL";
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isAfter(dueAt)) {
            return "BREACHED";
        }
        LocalDateTime createdAt = ticket.getCreatedAt() == null ? now : ticket.getCreatedAt();
        long totalSeconds = Duration.between(createdAt, dueAt).getSeconds();
        long remainingSeconds = Duration.between(now, dueAt).getSeconds();
        if (totalSeconds > 0 && remainingSeconds < totalSeconds * 0.2) {
            return "AT_RISK";
        }
        return "NORMAL";
    }

    private Map<Long, SysUser> loadUsers(Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(SysUser::getId, user -> user, (left, right) -> left, LinkedHashMap::new));
    }

    private Map<Long, String> loadDepartmentNames(Set<Long> departmentIds) {
        if (departmentIds.isEmpty()) {
            return Map.of();
        }
        return departmentMapper.selectBatchIds(departmentIds).stream()
                .collect(Collectors.toMap(SysDepartment::getId, SysDepartment::getName,
                        (left, right) -> left, LinkedHashMap::new));
    }
}
