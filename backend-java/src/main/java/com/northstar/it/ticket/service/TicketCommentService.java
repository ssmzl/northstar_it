package com.northstar.it.ticket.service;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.ticket.dto.TicketCommentRequest;
import com.northstar.it.ticket.vo.TicketCommentVO;

public interface TicketCommentService {

    PageResult<TicketCommentVO> page(Long ticketId, boolean includeInternal, long pageNum, long pageSize);

    TicketCommentVO create(Long ticketId, TicketCommentRequest request);

    void delete(Long commentId);
}
