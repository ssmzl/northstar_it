package com.northstar.it.ticket.domain;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.ticket.enums.TicketAction;
import com.northstar.it.ticket.enums.TicketStatus;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 工单状态机：所有状态变更的唯一校验入口，禁止直接更新 status 字段。
 */
@Component
public class TicketStateMachine {

    private static final Map<TicketStatus, Map<TicketAction, TicketStatus>> TRANSITIONS =
            new EnumMap<>(TicketStatus.class);

    static {
        transition(TicketStatus.PENDING_ASSIGN, TicketAction.ASSIGN, TicketStatus.PENDING_PROCESS);
        transition(TicketStatus.PENDING_ASSIGN, TicketAction.CLAIM, TicketStatus.PENDING_PROCESS);

        transition(TicketStatus.PENDING_PROCESS, TicketAction.ASSIGN, TicketStatus.PENDING_PROCESS);
        transition(TicketStatus.PENDING_PROCESS, TicketAction.START, TicketStatus.PROCESSING);

        transition(TicketStatus.PROCESSING, TicketAction.ASSIGN, TicketStatus.PENDING_PROCESS);
        transition(TicketStatus.PROCESSING, TicketAction.RESOLVE, TicketStatus.PENDING_CONFIRM);
        transition(TicketStatus.PROCESSING, TicketAction.CLOSE, TicketStatus.CLOSED);

        transition(TicketStatus.PENDING_CONFIRM, TicketAction.CONFIRM, TicketStatus.RESOLVED);
        // 定时任务：待确认超时自动确认
        transition(TicketStatus.PENDING_CONFIRM, TicketAction.AUTO_CONFIRM, TicketStatus.RESOLVED);
        // 用户对解决方案不满意时退回待分派池，由处理人重新受理
        transition(TicketStatus.PENDING_CONFIRM, TicketAction.REOPEN, TicketStatus.PENDING_ASSIGN);

        transition(TicketStatus.RESOLVED, TicketAction.CLOSE, TicketStatus.CLOSED);
        transition(TicketStatus.RESOLVED, TicketAction.AUTO_CLOSE, TicketStatus.CLOSED);
        transition(TicketStatus.RESOLVED, TicketAction.REOPEN, TicketStatus.PENDING_ASSIGN);

        transition(TicketStatus.CLOSED, TicketAction.REOPEN, TicketStatus.PENDING_ASSIGN);
        transition(TicketStatus.REJECTED, TicketAction.REOPEN, TicketStatus.PENDING_ASSIGN);

        transition(TicketStatus.PENDING_ASSIGN, TicketAction.REJECT, TicketStatus.REJECTED);
        transition(TicketStatus.PENDING_PROCESS, TicketAction.REJECT, TicketStatus.REJECTED);
        transition(TicketStatus.PROCESSING, TicketAction.REJECT, TicketStatus.REJECTED);

        transition(TicketStatus.PENDING_ASSIGN, TicketAction.CANCEL, TicketStatus.CANCELLED);
        transition(TicketStatus.PENDING_PROCESS, TicketAction.CANCEL, TicketStatus.CANCELLED);
    }

    private static void transition(TicketStatus from, TicketAction action, TicketStatus to) {
        TRANSITIONS.computeIfAbsent(from, key -> new EnumMap<>(TicketAction.class)).put(action, to);
    }

    public TicketStatus target(TicketAction action, TicketStatus from) {
        Map<TicketAction, TicketStatus> actions = TRANSITIONS.get(from);
        TicketStatus target = actions == null ? null : actions.get(action);
        if (target == null) {
            throw new BizException(ErrorCode.STATE_CONFLICT,
                    "当前状态 " + from + " 不允许执行 " + action + " 操作");
        }
        return target;
    }

    public boolean isAllowed(TicketAction action, TicketStatus from) {
        Map<TicketAction, TicketStatus> actions = TRANSITIONS.get(from);
        return actions != null && actions.containsKey(action);
    }

    public Set<TicketAction> actionsFrom(TicketStatus from) {
        Map<TicketAction, TicketStatus> actions = TRANSITIONS.get(from);
        return actions == null ? Set.of() : new LinkedHashSet<>(actions.keySet());
    }
}
