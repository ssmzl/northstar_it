package com.northstar.it.ticket.service;

import com.northstar.it.ticket.dto.TicketAssignRequest;
import com.northstar.it.ticket.dto.TicketCloseRequest;
import com.northstar.it.ticket.dto.TicketConfirmRequest;
import com.northstar.it.ticket.dto.TicketReasonRequest;
import com.northstar.it.ticket.dto.TicketResolveRequest;
import com.northstar.it.ticket.dto.TicketVersionRequest;
import com.northstar.it.ticket.vo.TicketDetailVO;

public interface TicketTransitionService {

    TicketDetailVO assign(Long id, TicketAssignRequest request);

    TicketDetailVO claim(Long id, TicketVersionRequest request);

    TicketDetailVO start(Long id, TicketVersionRequest request);

    TicketDetailVO resolve(Long id, TicketResolveRequest request);

    TicketDetailVO confirm(Long id, TicketConfirmRequest request);

    TicketDetailVO reopen(Long id, TicketReasonRequest request);

    TicketDetailVO reject(Long id, TicketReasonRequest request);

    TicketDetailVO close(Long id, TicketCloseRequest request);

    TicketDetailVO cancel(Long id, TicketReasonRequest request);

    /**
     * 待确认超时自动确认（可重复执行）。
     */
    void autoConfirmDue();

    /**
     * 已解决超时自动归档（可重复执行）。
     */
    void autoArchiveDue();

    /**
     * SLA 预警扫描：临期或已超时工单通知处理人，24 小时内同级别只通知一次。
     */
    void scanSlaWarnings();
}
