package com.northstar.it.ticket.service;

import com.northstar.it.common.security.DataScope;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.ticket.domain.TicketStateMachine;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.enums.TicketAction;
import com.northstar.it.ticket.enums.TicketStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 计算工单对当前用户可执行的动作：状态机可达 + 权限码 + 归属关系。
 */
@Component
public class TicketActionPolicy {

    private static final String PERMISSION_READ_POOL = "ticket:read:pool";
    private static final String PERMISSION_ACCEPT = "ticket:accept";
    private static final String PERMISSION_ASSIGN = "ticket:assign";
    private static final String PERMISSION_RESOLVE = "ticket:resolve";
    private static final String PERMISSION_REJECT = "ticket:reject";
    private static final String PERMISSION_CONFIRM = "ticket:confirm";
    private static final String PERMISSION_REOPEN = "ticket:reopen";
    private static final String PERMISSION_CLOSE = "ticket:close";
    private static final String PERMISSION_CANCEL = "ticket:cancel";
    private static final String PERMISSION_UPDATE = "ticket:update";
    private static final String PERMISSION_PRIORITY = "ticket:priority:update";
    private static final String PERMISSION_COMMENT = "ticket:comment";
    private static final String PERMISSION_ATTACHMENT = "ticket:attachment";

    private final TicketStateMachine stateMachine;

    public TicketActionPolicy(TicketStateMachine stateMachine) {
        this.stateMachine = stateMachine;
    }

    public List<String> allowedActions(SysTicket ticket, LoginUser user) {
        TicketStatus status = TicketStatus.valueOf(ticket.getStatus());
        Set<TicketAction> candidates = stateMachine.actionsFrom(status);
        boolean applicant = user.getUserId().equals(ticket.getApplicantId());
        boolean assignee = user.getUserId().equals(ticket.getAssigneeId());
        boolean globalScope = user.getDataScope() == DataScope.ALL;

        List<String> allowed = new ArrayList<>();
        for (TicketAction action : candidates) {
            boolean permitted = switch (action) {
                case ASSIGN -> user.hasPermission(PERMISSION_ASSIGN);
                case CLAIM -> user.hasPermission(PERMISSION_READ_POOL)
                        && user.hasPermission(PERMISSION_ACCEPT)
                        && ticket.getAssigneeId() == null;
                case START -> user.hasPermission(PERMISSION_ACCEPT) && (assignee || globalScope);
                case RESOLVE -> user.hasPermission(PERMISSION_RESOLVE) && (assignee || globalScope);
                case REJECT -> user.hasPermission(PERMISSION_REJECT) && (assignee || globalScope);
                case CONFIRM -> user.hasPermission(PERMISSION_CONFIRM) && applicant;
                case REOPEN -> user.hasPermission(PERMISSION_REOPEN) && (applicant || globalScope);
                case CLOSE -> user.hasPermission(PERMISSION_CLOSE) && (assignee || globalScope || status == TicketStatus.RESOLVED);
                case CANCEL -> user.hasPermission(PERMISSION_CANCEL) && applicant;
                default -> false;
            };
            if (permitted) {
                allowed.add(action.name());
            }
        }
        if (canEdit(ticket, user)) {
            allowed.add("EDIT");
        }
        if (user.hasPermission(PERMISSION_COMMENT)) {
            allowed.add("COMMENT");
        }
        if (canUploadAttachment(ticket, user)) {
            allowed.add("UPLOAD_ATTACHMENT");
        }
        return allowed;
    }

    /**
     * 上传附件：需要附件权限，且工单未进入终态（已关闭/已撤销）以避免事后篡改证据。
     */
    public boolean canUploadAttachment(SysTicket ticket, LoginUser user) {
        return user.hasPermission(PERMISSION_ATTACHMENT) && !ticketStatus(ticket).isTerminal();
    }

    /**
     * 删除附件：需要附件权限，工单未进入终态，且为上传人本人或拥有全局数据范围。
     */
    public boolean canDeleteAttachment(SysTicket ticket, Long uploaderId, LoginUser user) {
        if (!user.hasPermission(PERMISSION_ATTACHMENT) || ticketStatus(ticket).isTerminal()) {
            return false;
        }
        return user.getUserId().equals(uploaderId) || user.getDataScope() == DataScope.ALL;
    }

    private TicketStatus ticketStatus(SysTicket ticket) {
        return ticket.getStatus() == null ? TicketStatus.CLOSED : TicketStatus.valueOf(ticket.getStatus());
    }

    public boolean canEdit(SysTicket ticket, LoginUser user) {
        TicketStatus status = TicketStatus.valueOf(ticket.getStatus());
        boolean applicant = user.getUserId().equals(ticket.getApplicantId());
        boolean assignee = user.getUserId().equals(ticket.getAssigneeId());
        boolean globalScope = user.getDataScope() == DataScope.ALL;
        if (applicant && user.hasPermission(PERMISSION_UPDATE)
                && (status == TicketStatus.PENDING_ASSIGN || status == TicketStatus.REJECTED)) {
            return true;
        }
        return user.hasPermission(PERMISSION_PRIORITY) && (assignee || globalScope);
    }

    public boolean canEditContent(SysTicket ticket, LoginUser user) {
        TicketStatus status = TicketStatus.valueOf(ticket.getStatus());
        return user.getUserId().equals(ticket.getApplicantId())
                && user.hasPermission(PERMISSION_UPDATE)
                && (status == TicketStatus.PENDING_ASSIGN || status == TicketStatus.REJECTED);
    }

    public boolean canEditPriority(SysTicket ticket, LoginUser user) {
        boolean assignee = user.getUserId().equals(ticket.getAssigneeId());
        boolean globalScope = user.getDataScope() == DataScope.ALL;
        return user.hasPermission(PERMISSION_PRIORITY) && (assignee || globalScope);
    }
}
