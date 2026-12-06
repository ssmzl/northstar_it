package com.northstar.it.ticket.service;

import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.entity.SysTicketHistory;
import com.northstar.it.ticket.enums.OperatorType;
import com.northstar.it.ticket.enums.TicketAction;
import com.northstar.it.ticket.mapper.SysTicketHistoryMapper;
import org.springframework.stereotype.Component;

/**
 * 工单历史写入。历史只追加，操作人名称保存快照。
 */
@Component
public class TicketHistoryWriter {

    private static final int REMARK_MAX_LENGTH = 500;

    private final SysTicketHistoryMapper historyMapper;

    public TicketHistoryWriter(SysTicketHistoryMapper historyMapper) {
        this.historyMapper = historyMapper;
    }

    public void write(SysTicket ticket, TicketAction action, String fromStatus, String toStatus,
            Long operatorId, String operatorName, OperatorType operatorType,
            Long fromAssigneeId, Long toAssigneeId, String remark) {
        SysTicketHistory history = new SysTicketHistory();
        history.setTicketId(ticket.getId());
        history.setAction(action.name());
        history.setFromStatus(fromStatus);
        history.setToStatus(toStatus);
        history.setOperatorId(operatorId);
        history.setOperatorType(operatorType.name());
        history.setOperatorName(operatorName);
        history.setFromAssigneeId(fromAssigneeId);
        history.setToAssigneeId(toAssigneeId);
        history.setRemark(truncate(remark));
        historyMapper.insert(history);
    }

    private String truncate(String remark) {
        if (remark == null) {
            return null;
        }
        return remark.length() <= REMARK_MAX_LENGTH ? remark : remark.substring(0, REMARK_MAX_LENGTH);
    }
}
