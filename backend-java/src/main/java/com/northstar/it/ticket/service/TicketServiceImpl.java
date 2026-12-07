package com.northstar.it.ticket.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.notification.event.DomainEventPublisher;
import com.northstar.it.system.config.service.ConfigService;
import com.northstar.it.system.department.entity.SysDepartment;
import com.northstar.it.system.department.mapper.SysDepartmentMapper;
import com.northstar.it.system.user.entity.SysUser;
import com.northstar.it.system.user.mapper.SysUserMapper;
import com.northstar.it.ticket.domain.SlaCalculator;
import com.northstar.it.ticket.domain.TicketDataScopeResolver;
import com.northstar.it.ticket.domain.TicketNoGenerator;
import com.northstar.it.ticket.dto.TicketCreateRequest;
import com.northstar.it.ticket.dto.TicketQuery;
import com.northstar.it.ticket.dto.TicketUpdateRequest;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.entity.SysTicketHistory;
import com.northstar.it.ticket.enums.OperatorType;
import com.northstar.it.ticket.enums.TicketAction;
import com.northstar.it.ticket.enums.TicketPriority;
import com.northstar.it.ticket.enums.TicketSource;
import com.northstar.it.ticket.enums.TicketStatus;
import com.northstar.it.ticket.enums.TicketType;
import com.northstar.it.ticket.event.TicketEvents;
import com.northstar.it.ticket.mapper.AssigneeTicketCount;
import com.northstar.it.ticket.mapper.SysTicketHistoryMapper;
import com.northstar.it.ticket.mapper.SysTicketMapper;
import com.northstar.it.ticket.vo.AssigneeVO;
import com.northstar.it.ticket.vo.TicketDetailVO;
import com.northstar.it.ticket.vo.TicketHistoryVO;
import com.northstar.it.ticket.vo.TicketListItemVO;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class TicketServiceImpl implements TicketService {

    private static final Logger log = LoggerFactory.getLogger(TicketServiceImpl.class);

    private static final int MAX_NO_RETRY = 3;
    private static final String PERMISSION_ACCEPT = "ticket:accept";

    private final SysTicketMapper ticketMapper;
    private final SysTicketHistoryMapper historyMapper;
    private final SysUserMapper userMapper;
    private final SysDepartmentMapper departmentMapper;
    private final TicketNoGenerator ticketNoGenerator;
    private final SlaCalculator slaCalculator;
    private final TicketDataScopeResolver dataScopeResolver;
    private final TicketAssembler ticketAssembler;
    private final TicketActionPolicy actionPolicy;
    private final TicketHistoryWriter historyWriter;
    private final ConfigService configService;
    private final DomainEventPublisher eventPublisher;

    public TicketServiceImpl(SysTicketMapper ticketMapper, SysTicketHistoryMapper historyMapper,
            SysUserMapper userMapper, SysDepartmentMapper departmentMapper,
            TicketNoGenerator ticketNoGenerator, SlaCalculator slaCalculator,
            TicketDataScopeResolver dataScopeResolver, TicketAssembler ticketAssembler,
            TicketActionPolicy actionPolicy, TicketHistoryWriter historyWriter,
            ConfigService configService, DomainEventPublisher eventPublisher) {
        this.ticketMapper = ticketMapper;
        this.historyMapper = historyMapper;
        this.userMapper = userMapper;
        this.departmentMapper = departmentMapper;
        this.ticketNoGenerator = ticketNoGenerator;
        this.slaCalculator = slaCalculator;
        this.dataScopeResolver = dataScopeResolver;
        this.ticketAssembler = ticketAssembler;
        this.actionPolicy = actionPolicy;
        this.historyWriter = historyWriter;
        this.configService = configService;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public TicketDetailVO create(TicketCreateRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        TicketType type = parseType(request.getType());
        String priority = request.getPriority() == null || request.getPriority().isBlank()
                ? configService.getString("ticket.default_priority", TicketPriority.MEDIUM.name())
                : parsePriority(request.getPriority()).name();

        LocalDateTime now = LocalDateTime.now();
        SlaCalculator.Deadlines deadlines = slaCalculator.calculate(priority, now);

        SysTicket ticket = new SysTicket();
        ticket.setTitle(request.getTitle().trim());
        ticket.setDescription(request.getDescription().trim());
        ticket.setType(type.name());
        ticket.setPriority(priority);
        ticket.setStatus(TicketStatus.PENDING_ASSIGN.name());
        ticket.setSource(TicketSource.WEB.name());
        ticket.setApplicantId(user.getUserId());
        ticket.setDepartmentId(user.getDepartmentId());
        ticket.setFirstResponseDueAt(deadlines.firstResponseDueAt());
        ticket.setResolveDueAt(deadlines.resolveDueAt());
        ticket.setSlaBreached(0);
        ticket.setReopenCount(0);
        ticket.setVersion(0);
        ticket.setCreatedAt(now);

        insertWithUniqueNo(ticket, type);

        historyWriter.write(ticket, TicketAction.CREATE, null, TicketStatus.PENDING_ASSIGN.name(),
                user.getUserId(), user.getRealName(), OperatorType.USER, null, null, "创建工单");
        eventPublisher.publishAfterCommit(TicketEvents.created(ticket));
        return ticketAssembler.toDetail(ticket, user);
    }

    private void insertWithUniqueNo(SysTicket ticket, TicketType type) {
        for (int attempt = 1; attempt <= MAX_NO_RETRY; attempt++) {
            ticket.setTicketNo(ticketNoGenerator.next(type));
            try {
                ticketMapper.insert(ticket);
                return;
            } catch (DuplicateKeyException ex) {
                log.warn("工单编号冲突，第 {} 次重试 ticketNo={}", attempt, ticket.getTicketNo());
                ticket.setId(null);
            }
        }
        throw new BizException(ErrorCode.STATE_CONFLICT, "工单编号生成冲突，请稍后重试");
    }

    @Override
    public PageResult<TicketListItemVO> page(TicketQuery query) {
        LoginUser user = SecurityUtils.currentUser();
        long pageNum = Math.max(1, query.getPageNum());
        long pageSize = Math.min(100, Math.max(1, query.getPageSize()));
        QueryWrapper<SysTicket> wrapper = Wrappers.query();
        dataScopeResolver.apply(wrapper, user);

        if (query.getKeyword() != null && !query.getKeyword().isBlank()) {
            String keyword = query.getKeyword().trim();
            wrapper.and(condition -> condition.like("ticket_no", keyword).or().like("title", keyword));
        }
        if (query.getStatus() != null && !query.getStatus().isBlank()) {
            wrapper.eq("status", parseStatus(query.getStatus()).name());
        }
        if (query.getType() != null && !query.getType().isBlank()) {
            wrapper.eq("type", parseType(query.getType()).name());
        }
        if (query.getPriority() != null && !query.getPriority().isBlank()) {
            wrapper.eq("priority", parsePriority(query.getPriority()).name());
        }
        if (query.getAssigneeId() != null) {
            wrapper.eq("assignee_id", query.getAssigneeId());
        }
        if (query.getApplicantId() != null) {
            wrapper.eq("applicant_id", query.getApplicantId());
        }
        if (query.getDepartmentId() != null) {
            wrapper.eq("department_id", query.getDepartmentId());
        }
        if (query.getCreatedFrom() != null) {
            wrapper.ge("created_at", query.getCreatedFrom());
        }
        if (query.getCreatedTo() != null) {
            wrapper.le("created_at", query.getCreatedTo());
        }
        applySlaFilter(wrapper, query.getSlaStatus());
        applySort(wrapper, query.getSortBy(), query.getSortOrder());

        Page<SysTicket> page = new Page<>(pageNum, pageSize);
        ticketMapper.selectPage(page, wrapper);
        List<TicketListItemVO> items = ticketAssembler.toListItems(page.getRecords());
        return PageResult.of(items, page.getTotal(), page.getCurrent(), page.getSize());
    }

    private void applySlaFilter(QueryWrapper<SysTicket> wrapper, String slaStatus) {
        if (slaStatus == null || slaStatus.isBlank()) {
            return;
        }
        switch (slaStatus.toUpperCase()) {
            case "BREACHED" -> wrapper.and(condition -> condition
                    .eq("sla_breached", 1)
                    .or()
                    .apply("(resolve_due_at IS NOT NULL AND resolve_due_at < NOW())"));
            case "AT_RISK" -> wrapper.eq("sla_breached", 0)
                    .apply("resolve_due_at IS NOT NULL AND resolve_due_at >= NOW()")
                    .apply("resolve_due_at < DATE_ADD(NOW(), INTERVAL (TIMESTAMPDIFF(SECOND, created_at, resolve_due_at) * 0.2) SECOND)");
            case "NORMAL" -> wrapper.eq("sla_breached", 0)
                    .apply("(resolve_due_at IS NULL OR resolve_due_at > DATE_ADD(NOW(), INTERVAL (TIMESTAMPDIFF(SECOND, created_at, resolve_due_at) * 0.2) SECOND))");
            default -> throw new BizException(ErrorCode.PARAM_INVALID, "slaStatus 取值非法");
        }
    }

    private void applySort(QueryWrapper<SysTicket> wrapper, String sortBy, String sortOrder) {
        boolean asc = "asc".equalsIgnoreCase(sortOrder);
        String column = switch (sortBy == null ? "createdAt" : sortBy) {
            case "updatedAt" -> "updated_at";
            case "priority" -> null;
            case "createdAt" -> "created_at";
            default -> throw new BizException(ErrorCode.PARAM_INVALID, "sortBy 取值非法");
        };
        if (column == null) {
            // 优先级按 LOW → URGENT 的业务顺序排序，而不是字典序
            wrapper.last("ORDER BY FIELD(priority, 'LOW', 'MEDIUM', 'HIGH', 'URGENT') "
                    + (asc ? "ASC" : "DESC") + ", id DESC");
        } else {
            wrapper.orderBy(true, asc, column).orderByDesc("id");
        }
    }

    @Override
    public TicketDetailVO detail(Long id) {
        return ticketAssembler.toDetail(getVisibleTicket(id), SecurityUtils.currentUser());
    }

    @Override
    @Transactional
    public void update(Long id, TicketUpdateRequest request) {
        SysTicket ticket = getVisibleTicket(id);
        LoginUser user = SecurityUtils.currentUser();
        boolean contentChanged = request.getTitle() != null || request.getDescription() != null
                || request.getType() != null;
        boolean priorityChanged = request.getPriority() != null || request.getIssueCategory() != null;
        if (!contentChanged && !priorityChanged) {
            throw new BizException(ErrorCode.PARAM_INVALID, "没有需要修改的字段");
        }
        if (contentChanged) {
            if (!user.hasPermission("ticket:update")) {
                throw new BizException(ErrorCode.FORBIDDEN, "无编辑工单内容权限");
            }
            if (!actionPolicy.canEditContent(ticket, user)) {
                throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION,
                        "当前状态或归属关系不允许修改工单内容");
            }
        }
        if (priorityChanged && !actionPolicy.canEditPriority(ticket, user)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无修改优先级与问题分类权限");
        }
        checkVersion(ticket, request.getExpectedVersion());

        LambdaUpdateWrapper<SysTicket> update = Wrappers.lambdaUpdate();
        update.eq(SysTicket::getId, ticket.getId())
                .eq(SysTicket::getVersion, ticket.getVersion())
                .setSql("version = version + 1");
        if (request.getTitle() != null) {
            update.set(SysTicket::getTitle, request.getTitle().trim());
        }
        if (request.getDescription() != null) {
            update.set(SysTicket::getDescription, request.getDescription().trim());
        }
        if (request.getType() != null) {
            update.set(SysTicket::getType, parseType(request.getType()).name());
        }
        if (request.getPriority() != null) {
            update.set(SysTicket::getPriority, parsePriority(request.getPriority()).name());
        }
        if (request.getIssueCategory() != null) {
            update.set(SysTicket::getIssueCategory, request.getIssueCategory());
        }
        int rows = ticketMapper.update(null, update);
        if (rows == 0) {
            throw new BizException(ErrorCode.STATE_CONFLICT, "工单已被修改，请刷新后重试");
        }
        historyWriter.write(ticket, TicketAction.EDIT, ticket.getStatus(), ticket.getStatus(),
                user.getUserId(), user.getRealName(), OperatorType.USER,
                ticket.getAssigneeId(), ticket.getAssigneeId(), "编辑工单字段");
    }

    @Override
    public List<AssigneeVO> assignees() {
        List<SysUser> users = userMapper.selectEnabledUsersByPermission(PERMISSION_ACCEPT);
        if (users.isEmpty()) {
            return List.of();
        }
        List<Long> userIds = users.stream().map(SysUser::getId).toList();
        Map<Long, Long> activeCounts = new LinkedHashMap<>();
        for (AssigneeTicketCount item : ticketMapper.countActiveByAssignee(userIds)) {
            activeCounts.put(item.getAssigneeId(), item.getTotal());
        }
        Set<Long> departmentIds = new java.util.LinkedHashSet<>();
        users.forEach(item -> {
            if (item.getDepartmentId() != null) {
                departmentIds.add(item.getDepartmentId());
            }
        });
        Map<Long, String> departmentNames = new LinkedHashMap<>();
        if (!departmentIds.isEmpty()) {
            departmentMapper.selectBatchIds(departmentIds)
                    .forEach((SysDepartment dept) -> departmentNames.put(dept.getId(), dept.getName()));
        }
        List<AssigneeVO> result = new ArrayList<>(users.size());
        users.forEach(item -> result.add(new AssigneeVO(item.getId(), item.getRealName(),
                departmentNames.get(item.getDepartmentId()), activeCounts.getOrDefault(item.getId(), 0L))));
        result.sort((left, right) -> Long.compare(left.getActiveTicketCount(), right.getActiveTicketCount()));
        return result;
    }

    @Override
    public PageResult<TicketHistoryVO> history(Long id, long pageNum, long pageSize, String sortOrder) {
        getVisibleTicket(id);
        boolean asc = !"desc".equalsIgnoreCase(sortOrder);
        Page<SysTicketHistory> page = new Page<>(Math.max(1, pageNum), Math.min(100, Math.max(1, pageSize)));
        historyMapper.selectPage(page, Wrappers.<SysTicketHistory>lambdaQuery()
                .eq(SysTicketHistory::getTicketId, id)
                .orderBy(true, asc, SysTicketHistory::getId));
        List<TicketHistoryVO> items = page.getRecords().stream().map(item -> {
            TicketHistoryVO vo = new TicketHistoryVO();
            vo.setId(item.getId());
            vo.setAction(item.getAction());
            vo.setFromStatus(item.getFromStatus());
            vo.setToStatus(item.getToStatus());
            vo.setOperatorId(item.getOperatorId());
            vo.setOperatorType(item.getOperatorType());
            vo.setOperatorName(item.getOperatorName());
            vo.setFromAssigneeId(item.getFromAssigneeId());
            vo.setToAssigneeId(item.getToAssigneeId());
            vo.setRemark(item.getRemark());
            vo.setCreatedAt(item.getCreatedAt());
            return vo;
        }).toList();
        return PageResult.of(items, page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public SysTicket getVisibleTicket(Long id) {
        SysTicket ticket = id == null ? null : ticketMapper.selectById(id);
        if (ticket == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        }
        LoginUser user = SecurityUtils.currentUser();
        if (!dataScopeResolver.canSee(ticket, user)) {
            throw new BizException(ErrorCode.DATA_SCOPE_DENIED, "无权访问该工单");
        }
        return ticket;
    }

    @Override
    @Transactional
    public void applyAiClassification(Long ticketId, String priority, String issueCategory, String reason) {
        SysTicket ticket = getVisibleTicket(ticketId);
        LoginUser user = SecurityUtils.currentUser();
        TicketPriority targetPriority = parsePriority(priority);
        String category = StringUtils.hasText(issueCategory) ? issueCategory.trim() : ticket.getIssueCategory();

        LambdaUpdateWrapper<SysTicket> update = Wrappers.lambdaUpdate();
        update.eq(SysTicket::getId, ticket.getId())
                .set(SysTicket::getPriority, targetPriority.name())
                .set(category != null, SysTicket::getIssueCategory, category)
                .setSql("version = version + 1");
        ticketMapper.update(null, update);

        String remark = "采纳 AI 建议：优先级 " + targetPriority.name() + "，问题分类 "
                + (category == null ? "未分类" : category);
        historyWriter.write(ticket, TicketAction.EDIT, ticket.getStatus(), ticket.getStatus(),
                user.getUserId(), user.getRealName(), OperatorType.USER,
                ticket.getAssigneeId(), ticket.getAssigneeId(), remark);
    }

    private void checkVersion(SysTicket ticket, Integer expectedVersion) {
        if (expectedVersion != null && !expectedVersion.equals(ticket.getVersion())) {
            throw new BizException(ErrorCode.STATE_CONFLICT, "工单已被修改，请刷新后重试");
        }
    }

    private TicketType parseType(String value) {
        try {
            return TicketType.valueOf(value.trim().toUpperCase());
        } catch (RuntimeException ex) {
            throw new BizException(ErrorCode.PARAM_INVALID, "工单类型取值非法");
        }
    }

    private TicketPriority parsePriority(String value) {
        try {
            return TicketPriority.valueOf(value.trim().toUpperCase());
        } catch (RuntimeException ex) {
            throw new BizException(ErrorCode.PARAM_INVALID, "优先级取值非法");
        }
    }

    private TicketStatus parseStatus(String value) {
        try {
            return TicketStatus.valueOf(value.trim().toUpperCase());
        } catch (RuntimeException ex) {
            throw new BizException(ErrorCode.PARAM_INVALID, "工单状态取值非法");
        }
    }
}
