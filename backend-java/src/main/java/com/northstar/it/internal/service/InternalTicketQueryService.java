package com.northstar.it.internal.service;

import com.northstar.it.internal.vo.InternalTicketCommentVO;
import com.northstar.it.internal.vo.InternalTicketHistoryVO;
import com.northstar.it.internal.vo.InternalTicketSummaryVO;
import java.util.List;

/**
 * 内部 API 的工单只读查询：全部按当前操作人的权限与数据范围裁剪。
 */
public interface InternalTicketQueryService {

    InternalTicketSummaryVO summary(Long ticketId);

    List<InternalTicketHistoryVO> history(Long ticketId, int limit);

    List<InternalTicketCommentVO> comments(Long ticketId, boolean includeInternal);
}
