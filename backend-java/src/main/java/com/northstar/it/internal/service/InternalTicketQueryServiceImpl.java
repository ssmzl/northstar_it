package com.northstar.it.internal.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.internal.vo.InternalTicketCommentVO;
import com.northstar.it.internal.vo.InternalTicketHistoryVO;
import com.northstar.it.internal.vo.InternalTicketSummaryVO;
import com.northstar.it.system.user.entity.SysUser;
import com.northstar.it.system.user.mapper.SysUserMapper;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.entity.SysTicketHistory;
import com.northstar.it.ticket.mapper.SysTicketHistoryMapper;
import com.northstar.it.ticket.service.TicketCommentService;
import com.northstar.it.ticket.service.TicketService;
import com.northstar.it.ticket.vo.TicketCommentVO;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 内部工单查询实现：复用业务层的数据范围校验，只返回 AI 需要的最小字段。
 */
@Service
public class InternalTicketQueryServiceImpl implements InternalTicketQueryService {

    static final int MAX_HISTORY_LIMIT = 50;
    static final int COMMENT_LIMIT = 50;
    private static final String PERMISSION_INTERNAL_COMMENT = "ticket:comment:internal";

    private final TicketService ticketService;
    private final TicketCommentService ticketCommentService;
    private final SysTicketHistoryMapper historyMapper;
    private final SysUserMapper userMapper;

    public InternalTicketQueryServiceImpl(TicketService ticketService,
            TicketCommentService ticketCommentService, SysTicketHistoryMapper historyMapper,
            SysUserMapper userMapper) {
        this.ticketService = ticketService;
        this.ticketCommentService = ticketCommentService;
        this.historyMapper = historyMapper;
        this.userMapper = userMapper;
    }

    @Override
    public InternalTicketSummaryVO summary(Long ticketId) {
        SysTicket ticket = ticketService.getVisibleTicket(ticketId);
        Map<Long, String> names = loadNames(ticket.getApplicantId(), ticket.getAssigneeId());
        return new InternalTicketSummaryVO(
                ticket.getId(),
                ticket.getTicketNo(),
                ticket.getTitle(),
                ticket.getDescription(),
                ticket.getType(),
                ticket.getPriority(),
                ticket.getStatus(),
                names.get(ticket.getApplicantId()),
                names.get(ticket.getAssigneeId()),
                ticket.getCreatedAt());
    }

    @Override
    public List<InternalTicketHistoryVO> history(Long ticketId, int limit) {
        ticketService.getVisibleTicket(ticketId);
        int safeLimit = clampLimit(limit);
        List<SysTicketHistory> records = historyMapper.selectList(
                Wrappers.<SysTicketHistory>lambdaQuery()
                        .eq(SysTicketHistory::getTicketId, ticketId)
                        .orderByDesc(SysTicketHistory::getId)
                        .last("LIMIT " + safeLimit));
        if (records == null || records.isEmpty()) {
            return List.of();
        }
        List<SysTicketHistory> ordered = new ArrayList<>(records);
        Collections.reverse(ordered);
        return ordered.stream()
                .map(item -> new InternalTicketHistoryVO(item.getAction(), item.getFromStatus(),
                        item.getToStatus(), item.getOperatorName(), item.getOperatorType(),
                        item.getRemark(), item.getCreatedAt()))
                .toList();
    }

    @Override
    public List<InternalTicketCommentVO> comments(Long ticketId, boolean includeInternal) {
        // 内部评论需要额外权限；无权限时静默降级为仅公开评论，避免暴露判断依据
        boolean internalVisible = includeInternal && SecurityUtils.hasPermission(PERMISSION_INTERNAL_COMMENT);
        List<TicketCommentVO> comments =
                ticketCommentService.page(ticketId, internalVisible, 1, COMMENT_LIMIT).getList();
        if (comments == null || comments.isEmpty()) {
            return List.of();
        }
        return comments.stream()
                .map(item -> new InternalTicketCommentVO(item.getId(), item.getUserName(),
                        item.getContent(), item.getInternal() != null && item.getInternal() == 1,
                        item.getCreatedAt()))
                .toList();
    }

    private Map<Long, String> loadNames(Long... userIds) {
        Set<Long> targets = new LinkedHashSet<>();
        for (Long userId : userIds) {
            if (userId != null) {
                targets.add(userId);
            }
        }
        if (targets.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new HashMap<>();
        for (SysUser user : userMapper.selectBatchIds(targets)) {
            names.put(user.getId(), user.getRealName());
        }
        return names;
    }

    /**
     * 历史条数上限：1–50，超出范围一律收敛，避免内部调用方拉全表。
     */
    static int clampLimit(int limit) {
        return Math.min(MAX_HISTORY_LIMIT, Math.max(1, limit));
    }
}
