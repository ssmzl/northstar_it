package com.northstar.it.ticket.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.DataScope;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.PermissionService;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.notification.enums.NotificationType;
import com.northstar.it.notification.event.DomainEventPublisher;
import com.northstar.it.notification.service.NotificationService;
import com.northstar.it.system.config.service.ConfigService;
import com.northstar.it.system.user.entity.SysUser;
import com.northstar.it.system.user.mapper.SysUserMapper;
import com.northstar.it.ticket.domain.SlaCalculator;
import com.northstar.it.ticket.domain.TicketStateMachine;
import com.northstar.it.ticket.dto.TicketAssignRequest;
import com.northstar.it.ticket.dto.TicketCloseRequest;
import com.northstar.it.ticket.dto.TicketConfirmRequest;
import com.northstar.it.ticket.dto.TicketReasonRequest;
import com.northstar.it.ticket.dto.TicketResolveRequest;
import com.northstar.it.ticket.dto.TicketVersionRequest;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.entity.SysTicketComment;
import com.northstar.it.ticket.enums.OperatorType;
import com.northstar.it.ticket.enums.TicketAction;
import com.northstar.it.ticket.enums.TicketCommentType;
import com.northstar.it.ticket.enums.TicketStatus;
import com.northstar.it.ticket.event.TicketEvents;
import com.northstar.it.ticket.mapper.SysTicketCommentMapper;
import com.northstar.it.ticket.mapper.SysTicketMapper;
import com.northstar.it.ticket.vo.TicketDetailVO;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 工单流转：状态机是唯一入口，乐观锁（id + version + status）避免并发覆盖。
 */
@Service
public class TicketTransitionServiceImpl implements TicketTransitionService {

    private static final Logger log = LoggerFactory.getLogger(TicketTransitionServiceImpl.class);

    private static final String PERMISSION_ACCEPT = "ticket:accept";
    private static final String PERMISSION_READ_POOL = "ticket:read:pool";
    private static final String ADMIN_ROLE_CODE = "ADMIN";
    private static final String SLA_WARN_KEY_PREFIX = "northstar:sla:warn:";
    private static final Duration SLA_WARN_TTL = Duration.ofHours(24);
    private static final int BATCH_LIMIT = 200;

    private final SysTicketMapper ticketMapper;
    private final SysTicketCommentMapper commentMapper;
    private final SysUserMapper userMapper;
    private final TicketService ticketService;
    private final TicketStateMachine stateMachine;
    private final TicketHistoryWriter historyWriter;
    private final TicketAssembler assembler;
    private final SlaCalculator slaCalculator;
    private final ConfigService configService;
    private final NotificationService notificationService;
    private final PermissionService permissionService;
    private final DomainEventPublisher eventPublisher;
    private final StringRedisTemplate redisTemplate;

    public TicketTransitionServiceImpl(SysTicketMapper ticketMapper, SysTicketCommentMapper commentMapper,
            SysUserMapper userMapper, TicketService ticketService, TicketStateMachine stateMachine,
            TicketHistoryWriter historyWriter, TicketAssembler assembler, SlaCalculator slaCalculator,
            ConfigService configService, NotificationService notificationService,
            PermissionService permissionService, DomainEventPublisher eventPublisher,
            StringRedisTemplate redisTemplate) {
        this.ticketMapper = ticketMapper;
        this.commentMapper = commentMapper;
        this.userMapper = userMapper;
        this.ticketService = ticketService;
        this.stateMachine = stateMachine;
        this.historyWriter = historyWriter;
        this.assembler = assembler;
        this.slaCalculator = slaCalculator;
        this.configService = configService;
        this.notificationService = notificationService;
        this.permissionService = permissionService;
        this.eventPublisher = eventPublisher;
        this.redisTemplate = redisTemplate;
    }

    @Override
    @Transactional
    public TicketDetailVO assign(Long id, TicketAssignRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        requirePermission(user, "ticket:assign");
        SysTicket ticket = ticketService.getVisibleTicket(id);
        LoginUser target = permissionService.getLoginUser(request.getAssigneeId());
        if (target == null || !target.isEnabled() || !target.hasPermission(PERMISSION_ACCEPT)) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "目标用户不是可受理工单的工程师");
        }
        SysTicket latest = execute(ticket, TicketAction.ASSIGN, request.getExpectedVersion(),
                request.getRemark(), OperatorType.USER, user.getUserId(), user.getRealName(),
                draft -> draft.wrapper.set(SysTicket::getAssigneeId, request.getAssigneeId()));
        return assembler.toDetail(latest, user);
    }

    @Override
    @Transactional
    public TicketDetailVO claim(Long id, TicketVersionRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        requirePermission(user, PERMISSION_READ_POOL);
        requirePermission(user, PERMISSION_ACCEPT);
        SysTicket ticket = ticketService.getVisibleTicket(id);
        if (ticket.getAssigneeId() != null) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "工单已有处理人，无法领取");
        }
        SysTicket latest = execute(ticket, TicketAction.CLAIM,
                request == null ? null : request.getExpectedVersion(), "从待分派池领取",
                OperatorType.USER, user.getUserId(), user.getRealName(),
                draft -> draft.wrapper.set(SysTicket::getAssigneeId, user.getUserId()));
        return assembler.toDetail(latest, user);
    }

    @Override
    @Transactional
    public TicketDetailVO start(Long id, TicketVersionRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        requirePermission(user, PERMISSION_ACCEPT);
        SysTicket ticket = ticketService.getVisibleTicket(id);
        requireAssigneeOrGlobal(ticket, user);
        SysTicket latest = execute(ticket, TicketAction.START,
                request == null ? null : request.getExpectedVersion(), "受理工单",
                OperatorType.USER, user.getUserId(), user.getRealName(), draft -> {
                    if (ticket.getFirstResponseAt() == null) {
                        draft.wrapper.set(SysTicket::getFirstResponseAt, LocalDateTime.now());
                    }
                });
        return assembler.toDetail(latest, user);
    }

    @Override
    @Transactional
    public TicketDetailVO resolve(Long id, TicketResolveRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        requirePermission(user, "ticket:resolve");
        SysTicket ticket = ticketService.getVisibleTicket(id);
        requireAssigneeOrGlobal(ticket, user);
        LocalDateTime now = LocalDateTime.now();
        String solution = request.getSolution().trim();
        insertComment(ticket.getId(), user.getUserId(), solution, TicketCommentType.SOLUTION, 0);
        SysTicket latest = execute(ticket, TicketAction.RESOLVE, request.getExpectedVersion(),
                "提交解决方案：" + excerpt(solution), OperatorType.USER, user.getUserId(), user.getRealName(),
                draft -> draft.wrapper.set(SysTicket::getResolvedAt, now));
        return assembler.toDetail(latest, user);
    }

    @Override
    @Transactional
    public TicketDetailVO confirm(Long id, TicketConfirmRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        requirePermission(user, "ticket:confirm");
        SysTicket ticket = ticketService.getVisibleTicket(id);
        requireApplicant(ticket, user);
        LocalDateTime now = LocalDateTime.now();
        String comment = request == null ? null : request.getComment();
        if (comment != null && !comment.isBlank()) {
            insertComment(ticket.getId(), user.getUserId(), comment.trim(), TicketCommentType.COMMENT, 0);
        }
        SysTicket latest = execute(ticket, TicketAction.CONFIRM,
                request == null ? null : request.getExpectedVersion(), "申请人确认解决",
                OperatorType.USER, user.getUserId(), user.getRealName(),
                draft -> draft.wrapper.set(SysTicket::getConfirmedAt, now));
        return assembler.toDetail(latest, user);
    }

    @Override
    @Transactional
    public TicketDetailVO reopen(Long id, TicketReasonRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        requirePermission(user, "ticket:reopen");
        SysTicket ticket = ticketService.getVisibleTicket(id);
        if (!user.getUserId().equals(ticket.getApplicantId()) && user.getDataScope() != DataScope.ALL) {
            throw new BizException(ErrorCode.DATA_SCOPE_DENIED, "只有申请人可以重新打开工单");
        }
        TicketStatus current = TicketStatus.valueOf(ticket.getStatus());
        int maxReopen = configService.getInt("ticket.max_reopen", 3);
        if (ticket.getReopenCount() != null && ticket.getReopenCount() >= maxReopen) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "重新打开次数已达上限");
        }
        if (current != TicketStatus.PENDING_CONFIRM) {
            int windowDays = configService.getInt("ticket.reopen_window_days", 7);
            LocalDateTime reference = firstNonNull(ticket.getClosedAt(), ticket.getConfirmedAt(),
                    ticket.getResolvedAt());
            if (reference != null && reference.plusDays(windowDays).isBefore(LocalDateTime.now())) {
                throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION,
                        "超过 " + windowDays + " 天的工单不能重新打开");
            }
        }
        String reason = request.getReason().trim();
        LocalDateTime now = LocalDateTime.now();
        SlaCalculator.Deadlines deadlines = slaCalculator.calculate(ticket.getPriority(), now);
        int reopenCount = ticket.getReopenCount() == null ? 1 : ticket.getReopenCount() + 1;
        SysTicket latest = execute(ticket, TicketAction.REOPEN, request.getExpectedVersion(), reason,
                OperatorType.USER, user.getUserId(), user.getRealName(), draft -> {
                    draft.wrapper.set(SysTicket::getAssigneeId, null)
                            .set(SysTicket::getReopenCount, reopenCount)
                            .set(SysTicket::getResolvedAt, null)
                            .set(SysTicket::getConfirmedAt, null)
                            .set(SysTicket::getClosedAt, null)
                            .set(SysTicket::getSlaBreached, 0)
                            .set(SysTicket::getFirstResponseDueAt, deadlines.firstResponseDueAt())
                            .set(SysTicket::getResolveDueAt, deadlines.resolveDueAt());
                });
        return assembler.toDetail(latest, user);
    }

    @Override
    @Transactional
    public TicketDetailVO reject(Long id, TicketReasonRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        requirePermission(user, "ticket:reject");
        SysTicket ticket = ticketService.getVisibleTicket(id);
        requireAssigneeOrGlobal(ticket, user);
        String reason = request.getReason().trim();
        insertComment(ticket.getId(), user.getUserId(), reason, TicketCommentType.REJECT_REASON, 0);
        SysTicket latest = execute(ticket, TicketAction.REJECT, request.getExpectedVersion(), reason,
                OperatorType.USER, user.getUserId(), user.getRealName(), draft -> {
                });
        return assembler.toDetail(latest, user);
    }

    @Override
    @Transactional
    public TicketDetailVO close(Long id, TicketCloseRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        requirePermission(user, "ticket:close");
        SysTicket ticket = ticketService.getVisibleTicket(id);
        String remark = request == null ? null : request.getRemark();
        if (TicketStatus.PROCESSING.name().equals(ticket.getStatus())
                && (remark == null || remark.isBlank())) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "处理中的工单直接关闭必须填写备注");
        }
        if (TicketStatus.PROCESSING.name().equals(ticket.getStatus())) {
            requireAssigneeOrGlobal(ticket, user);
        }
        LocalDateTime now = LocalDateTime.now();
        boolean breached = ticket.getResolveDueAt() != null && now.isAfter(ticket.getResolveDueAt());
        SysTicket latest = execute(ticket, TicketAction.CLOSE,
                request == null ? null : request.getExpectedVersion(), remark,
                OperatorType.USER, user.getUserId(), user.getRealName(), draft -> {
                    draft.wrapper.set(SysTicket::getClosedAt, now);
                    if (breached) {
                        draft.wrapper.set(SysTicket::getSlaBreached, 1);
                    }
                });
        return assembler.toDetail(latest, user);
    }

    @Override
    @Transactional
    public TicketDetailVO cancel(Long id, TicketReasonRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        requirePermission(user, "ticket:cancel");
        SysTicket ticket = ticketService.getVisibleTicket(id);
        requireApplicant(ticket, user);
        SysTicket latest = execute(ticket, TicketAction.CANCEL, request.getExpectedVersion(),
                request.getReason().trim(), OperatorType.USER, user.getUserId(), user.getRealName(),
                draft -> {
                });
        return assembler.toDetail(latest, user);
    }

    @Override
    public void autoConfirmDue() {
        int hours = configService.getInt("ticket.auto_confirm_hours", 72);
        LocalDateTime threshold = LocalDateTime.now().minusHours(hours);
        List<SysTicket> dueTickets = ticketMapper.selectList(Wrappers.<SysTicket>lambdaQuery()
                .eq(SysTicket::getStatus, TicketStatus.PENDING_CONFIRM.name())
                .lt(SysTicket::getResolvedAt, threshold)
                .last("LIMIT " + BATCH_LIMIT));
        for (SysTicket ticket : dueTickets) {
            try {
                LocalDateTime now = LocalDateTime.now();
                execute(ticket, TicketAction.AUTO_CONFIRM, null, "超过 " + hours + " 小时未确认，系统自动确认",
                        OperatorType.SYSTEM, null, "系统", draft ->
                                draft.wrapper.set(SysTicket::getConfirmedAt, now));
            } catch (BizException ex) {
                log.info("自动确认跳过工单 {}：{}", ticket.getTicketNo(), ex.getMessage());
            }
        }
        if (!dueTickets.isEmpty()) {
            log.info("自动确认任务处理 {} 张工单", dueTickets.size());
        }
    }

    @Override
    public void autoArchiveDue() {
        int days = configService.getInt("ticket.auto_archive_days", 7);
        LocalDateTime threshold = LocalDateTime.now().minusDays(days);
        List<SysTicket> dueTickets = ticketMapper.selectList(Wrappers.<SysTicket>lambdaQuery()
                .eq(SysTicket::getStatus, TicketStatus.RESOLVED.name())
                .lt(SysTicket::getConfirmedAt, threshold)
                .last("LIMIT " + BATCH_LIMIT));
        for (SysTicket ticket : dueTickets) {
            try {
                LocalDateTime now = LocalDateTime.now();
                boolean breached = ticket.getResolveDueAt() != null && now.isAfter(ticket.getResolveDueAt());
                execute(ticket, TicketAction.AUTO_CLOSE, null, "已解决满 " + days + " 天，系统自动归档",
                        OperatorType.SYSTEM, null, "系统", draft -> {
                            draft.wrapper.set(SysTicket::getClosedAt, now);
                            if (breached) {
                                draft.wrapper.set(SysTicket::getSlaBreached, 1);
                            }
                        });
            } catch (BizException ex) {
                log.info("自动归档跳过工单 {}：{}", ticket.getTicketNo(), ex.getMessage());
            }
        }
    }

    @Override
    public void scanSlaWarnings() {
        List<SysTicket> tickets = ticketMapper.selectList(Wrappers.<SysTicket>lambdaQuery()
                .in(SysTicket::getStatus, TicketStatus.PENDING_ASSIGN.name(),
                        TicketStatus.PENDING_PROCESS.name(), TicketStatus.PROCESSING.name(),
                        TicketStatus.PENDING_CONFIRM.name())
                .isNotNull(SysTicket::getResolveDueAt)
                .last("LIMIT " + BATCH_LIMIT));
        LocalDateTime now = LocalDateTime.now();
        for (SysTicket ticket : tickets) {
            String level = slaLevel(ticket, now);
            if (level == null) {
                continue;
            }
            String key = SLA_WARN_KEY_PREFIX + ticket.getId() + ":" + level;
            Boolean firstTime = redisTemplate.opsForValue().setIfAbsent(key, "1", SLA_WARN_TTL);
            if (!Boolean.TRUE.equals(firstTime)) {
                continue;
            }
            String content = "breached".equals(level)
                    ? "工单《" + ticket.getTitle() + "》已超过解决时限。"
                    : "工单《" + ticket.getTitle() + "》即将超过解决时限。";
            if (ticket.getAssigneeId() != null) {
                notificationService.create(ticket.getAssigneeId(), NotificationType.SLA_WARNING,
                        "SLA 预警：" + ticket.getTicketNo(), content, "TICKET", ticket.getId());
            } else {
                for (Long adminId : userMapper.selectUserIdsByRoleCode(ADMIN_ROLE_CODE)) {
                    notificationService.create(adminId, NotificationType.SLA_WARNING,
                            "SLA 预警：" + ticket.getTicketNo(), content, "TICKET", ticket.getId());
                }
            }
            historyWriter.write(ticket, TicketAction.SLA_WARN, ticket.getStatus(), ticket.getStatus(),
                    null, "系统", OperatorType.SYSTEM, ticket.getAssigneeId(), ticket.getAssigneeId(),
                    "breached".equals(level) ? "SLA 已超时" : "SLA 剩余时间低于 20%");
            if ("breached".equals(level) && (ticket.getSlaBreached() == null || ticket.getSlaBreached() == 0)) {
                LambdaUpdateWrapper<SysTicket> update = Wrappers.lambdaUpdate();
                update.eq(SysTicket::getId, ticket.getId()).set(SysTicket::getSlaBreached, 1);
                ticketMapper.update(null, update);
            }
        }
    }

    private String slaLevel(SysTicket ticket, LocalDateTime now) {
        if (ticket.getResolveDueAt() == null) {
            return null;
        }
        if (now.isAfter(ticket.getResolveDueAt())) {
            return "breached";
        }
        LocalDateTime createdAt = ticket.getCreatedAt() == null ? now : ticket.getCreatedAt();
        long totalSeconds = Duration.between(createdAt, ticket.getResolveDueAt()).getSeconds();
        long remainingSeconds = Duration.between(now, ticket.getResolveDueAt()).getSeconds();
        if (totalSeconds > 0 && remainingSeconds < totalSeconds * 0.2) {
            return "at_risk";
        }
        return null;
    }

    private SysTicket execute(SysTicket ticket, TicketAction action, Integer expectedVersion, String remark,
            OperatorType operatorType, Long operatorId, String operatorName, Mutation mutation) {
        TicketStatus from = TicketStatus.valueOf(ticket.getStatus());
        TicketStatus to = stateMachine.target(action, from);
        if (expectedVersion != null && !expectedVersion.equals(ticket.getVersion())) {
            throw new BizException(ErrorCode.STATE_CONFLICT, "工单已被修改，请刷新后重试");
        }
        LambdaUpdateWrapper<SysTicket> update = Wrappers.lambdaUpdate();
        update.eq(SysTicket::getId, ticket.getId())
                .eq(SysTicket::getStatus, ticket.getStatus())
                .eq(SysTicket::getVersion, ticket.getVersion())
                .set(SysTicket::getStatus, to.name())
                .setSql("version = version + 1");
        Draft draft = new Draft(update, ticket.getAssigneeId());
        mutation.apply(draft);
        int rows = ticketMapper.update(null, update);
        if (rows == 0) {
            throw new BizException(ErrorCode.STATE_CONFLICT, "工单状态已变更，请刷新后重试");
        }
        historyWriter.write(ticket, action, from.name(), to.name(), operatorId, operatorName, operatorType,
                ticket.getAssigneeId(), draft.toAssigneeId, remark);

        SysTicket latest = ticketMapper.selectById(ticket.getId());
        if (action == TicketAction.ASSIGN) {
            eventPublisher.publishAfterCommit(TicketEvents.assigned(latest, ticket.getAssigneeId(),
                    operatorId, remark));
        }
        eventPublisher.publishAfterCommit(TicketEvents.statusChanged(latest, from.name(), action.name(),
                operatorId, operatorType.name(), remark));
        return latest;
    }

    private void requirePermission(LoginUser user, String permission) {
        if (!user.hasPermission(permission)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无操作权限：" + permission);
        }
    }

    private void requireAssigneeOrGlobal(SysTicket ticket, LoginUser user) {
        boolean assignee = user.getUserId().equals(ticket.getAssigneeId());
        if (!assignee && user.getDataScope() != DataScope.ALL) {
            throw new BizException(ErrorCode.FORBIDDEN, "只有当前处理人可以执行该操作");
        }
    }

    private void requireApplicant(SysTicket ticket, LoginUser user) {
        if (!user.getUserId().equals(ticket.getApplicantId())) {
            throw new BizException(ErrorCode.DATA_SCOPE_DENIED, "只有申请人可以执行该操作");
        }
    }

    private void insertComment(Long ticketId, Long userId, String content, TicketCommentType type,
            int internal) {
        SysTicketComment comment = new SysTicketComment();
        comment.setTicketId(ticketId);
        comment.setUserId(userId);
        comment.setContent(content);
        comment.setType(type.name());
        comment.setInternal(internal);
        commentMapper.insert(comment);
    }

    private LocalDateTime firstNonNull(LocalDateTime... values) {
        for (LocalDateTime value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String excerpt(String text) {
        return text.length() <= 120 ? text : text.substring(0, 120) + "...";
    }

    private static final class Draft {

        private final LambdaUpdateWrapper<SysTicket> wrapper;
        private Long toAssigneeId;

        private Draft(LambdaUpdateWrapper<SysTicket> wrapper, Long toAssigneeId) {
            this.wrapper = wrapper;
            this.toAssigneeId = toAssigneeId;
        }
    }

    @FunctionalInterface
    private interface Mutation {
        void apply(Draft draft);
    }
}
