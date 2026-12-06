package com.northstar.it.ticket.service;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.ticket.dto.TicketCreateRequest;
import com.northstar.it.ticket.dto.TicketQuery;
import com.northstar.it.ticket.dto.TicketUpdateRequest;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.vo.AssigneeVO;
import com.northstar.it.ticket.vo.TicketDetailVO;
import com.northstar.it.ticket.vo.TicketHistoryVO;
import com.northstar.it.ticket.vo.TicketListItemVO;
import java.util.List;

public interface TicketService {

    TicketDetailVO create(TicketCreateRequest request);

    PageResult<TicketListItemVO> page(TicketQuery query);

    TicketDetailVO detail(Long id);

    void update(Long id, TicketUpdateRequest request);

    List<AssigneeVO> assignees();

    PageResult<TicketHistoryVO> history(Long id, long pageNum, long pageSize, String sortOrder);

    /**
     * 按数据范围获取可见工单；不存在返回 40401，越权返回 40302。
     */
    SysTicket getVisibleTicket(Long id);
}
