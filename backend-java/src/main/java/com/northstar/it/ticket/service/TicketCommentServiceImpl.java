package com.northstar.it.ticket.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.notification.enums.NotificationType;
import com.northstar.it.notification.service.NotificationService;
import com.northstar.it.system.user.mapper.SysUserMapper;
import com.northstar.it.ticket.dto.TicketCommentRequest;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.entity.SysTicketComment;
import com.northstar.it.ticket.enums.OperatorType;
import com.northstar.it.ticket.enums.TicketAction;
import com.northstar.it.ticket.enums.TicketCommentType;
import com.northstar.it.ticket.mapper.SysTicketCommentMapper;
import com.northstar.it.ticket.vo.TicketCommentVO;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 工单评论：内部评论的可见性由服务端强制过滤，不依赖前端参数。
 */
@Service
public class TicketCommentServiceImpl implements TicketCommentService {

    private static final String PERMISSION_INTERNAL_COMMENT = "ticket:comment:internal";
    private static final String PERMISSION_CLOSE = "ticket:close";

    private final SysTicketCommentMapper commentMapper;
    private final SysUserMapper userMapper;
    private final TicketService ticketService;
    private final TicketHistoryWriter historyWriter;
    private final NotificationService notificationService;

    public TicketCommentServiceImpl(SysTicketCommentMapper commentMapper, SysUserMapper userMapper,
            TicketService ticketService, TicketHistoryWriter historyWriter,
            NotificationService notificationService) {
        this.commentMapper = commentMapper;
        this.userMapper = userMapper;
        this.ticketService = ticketService;
        this.historyWriter = historyWriter;
        this.notificationService = notificationService;
    }

    @Override
    public PageResult<TicketCommentVO> page(Long ticketId, boolean includeInternal, long pageNum,
            long pageSize) {
        ticketService.getVisibleTicket(ticketId);
        LoginUser user = SecurityUtils.currentUser();
        boolean internalVisible = includeInternal && user.hasPermission(PERMISSION_INTERNAL_COMMENT);
        Page<SysTicketComment> page = new Page<>(Math.max(1, pageNum), Math.min(100, Math.max(1, pageSize)));
        commentMapper.selectPage(page, Wrappers.<SysTicketComment>lambdaQuery()
                .eq(SysTicketComment::getTicketId, ticketId)
                .eq(!internalVisible, SysTicketComment::getInternal, 0)
                .orderByAsc(SysTicketComment::getId));
        List<TicketCommentVO> items = toVOList(page.getRecords());
        return PageResult.of(items, page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    @Transactional
    public TicketCommentVO create(Long ticketId, TicketCommentRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        SysTicket ticket = ticketService.getVisibleTicket(ticketId);
        boolean internal = Boolean.TRUE.equals(request.getInternal());
        if (internal && !user.hasPermission(PERMISSION_INTERNAL_COMMENT)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无内部评论权限");
        }
        SysTicketComment comment = new SysTicketComment();
        comment.setTicketId(ticketId);
        comment.setUserId(user.getUserId());
        comment.setContent(request.getContent().trim());
        comment.setType(TicketCommentType.COMMENT.name());
        comment.setInternal(internal ? 1 : 0);
        commentMapper.insert(comment);

        historyWriter.write(ticket, TicketAction.COMMENT, ticket.getStatus(), ticket.getStatus(),
                user.getUserId(), user.getRealName(), OperatorType.USER,
                ticket.getAssigneeId(), ticket.getAssigneeId(), "新增评论");
        notifyComment(ticket, user.getUserId(), internal);
        return toVOList(List.of(comment)).get(0);
    }

    @Override
    @Transactional
    public void delete(Long commentId) {
        SysTicketComment comment = commentMapper.selectById(commentId);
        if (comment == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "评论不存在");
        }
        SysTicket ticket = ticketService.getVisibleTicket(comment.getTicketId());
        LoginUser user = SecurityUtils.currentUser();
        if (!user.getUserId().equals(comment.getUserId()) && !user.hasPermission(PERMISSION_CLOSE)) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能删除自己的评论");
        }
        commentMapper.deleteById(commentId);
        historyWriter.write(ticket, TicketAction.DELETE_COMMENT, ticket.getStatus(), ticket.getStatus(),
                user.getUserId(), user.getRealName(), OperatorType.USER,
                ticket.getAssigneeId(), ticket.getAssigneeId(), "删除评论");
    }

    private void notifyComment(SysTicket ticket, Long authorId, boolean internal) {
        Set<Long> recipients = new LinkedHashSet<>();
        if (internal) {
            if (ticket.getAssigneeId() != null) {
                recipients.add(ticket.getAssigneeId());
            }
            for (Long adminId : userMapper.selectUserIdsByRoleCode("ADMIN")) {
                recipients.add(adminId);
            }
        } else {
            recipients.add(ticket.getApplicantId());
            if (ticket.getAssigneeId() != null) {
                recipients.add(ticket.getAssigneeId());
            }
        }
        recipients.remove(authorId);
        for (Long recipientId : recipients) {
            notificationService.create(recipientId, NotificationType.TICKET_COMMENT,
                    "工单有新评论：" + ticket.getTicketNo(),
                    "工单《" + ticket.getTitle() + "》" + (internal ? "新增内部评论。" : "新增评论。"),
                    "TICKET", ticket.getId());
        }
    }

    private List<TicketCommentVO> toVOList(List<SysTicketComment> comments) {
        if (comments.isEmpty()) {
            return List.of();
        }
        Set<Long> userIds = comments.stream().map(SysTicketComment::getUserId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, String> names = userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(user -> user.getId(), user -> user.getRealName()));
        return comments.stream().map(comment -> {
            TicketCommentVO vo = new TicketCommentVO();
            vo.setId(comment.getId());
            vo.setTicketId(comment.getTicketId());
            vo.setUserId(comment.getUserId());
            vo.setUserName(names.get(comment.getUserId()));
            vo.setContent(comment.getContent());
            vo.setType(comment.getType());
            vo.setInternal(comment.getInternal());
            vo.setCreatedAt(comment.getCreatedAt());
            return vo;
        }).toList();
    }
}
