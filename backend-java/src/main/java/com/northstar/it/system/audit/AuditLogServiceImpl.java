package com.northstar.it.system.audit;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.system.audit.entity.SysAuditLog;
import com.northstar.it.system.audit.mapper.SysAuditLogMapper;
import com.northstar.it.system.audit.vo.AuditLogVO;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditLogServiceImpl implements AuditLogService {

    private static final int MAX_TEXT_LENGTH = 900;

    private final SysAuditLogMapper auditLogMapper;

    public AuditLogServiceImpl(SysAuditLogMapper auditLogMapper) {
        this.auditLogMapper = auditLogMapper;
    }

    /**
     * 独立事务写入：业务事务回滚不影响失败审计记录。
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long operatorId, String operatorName, String action, String resourceType,
            String resourceId, String httpMethod, String requestPath, String ip, String userAgent, String detail,
            boolean success, String errorMessage, String traceId) {
        SysAuditLog log = new SysAuditLog();
        log.setOperatorId(operatorId);
        log.setOperatorName(operatorName);
        log.setAction(action);
        log.setResourceType(emptyToNull(resourceType));
        log.setResourceId(resourceId);
        log.setHttpMethod(httpMethod);
        log.setRequestPath(requestPath);
        log.setIp(ip);
        log.setUserAgent(truncate(userAgent, 255));
        log.setDetail(truncate(detail, 4000));
        log.setSuccess(success ? 1 : 0);
        log.setErrorMessage(truncate(errorMessage, MAX_TEXT_LENGTH));
        log.setTraceId(traceId);
        auditLogMapper.insert(log);
    }

    @Override
    public PageResult<AuditLogVO> page(Long operatorId, String action, String resourceType,
            LocalDateTime from, LocalDateTime to, long pageNum, long pageSize) {
        Page<SysAuditLog> page = new Page<>(Math.max(1, pageNum), Math.min(100, Math.max(1, pageSize)));
        auditLogMapper.selectPage(page, Wrappers.<SysAuditLog>lambdaQuery()
                .eq(operatorId != null, SysAuditLog::getOperatorId, operatorId)
                .eq(action != null && !action.isBlank(), SysAuditLog::getAction, action)
                .eq(resourceType != null && !resourceType.isBlank(), SysAuditLog::getResourceType, resourceType)
                .ge(from != null, SysAuditLog::getCreatedAt, from)
                .le(to != null, SysAuditLog::getCreatedAt, to)
                .orderByDesc(SysAuditLog::getId));
        List<AuditLogVO> items = page.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(items, page.getTotal(), page.getCurrent(), page.getSize());
    }

    private AuditLogVO toVO(SysAuditLog log) {
        AuditLogVO vo = new AuditLogVO();
        vo.setId(log.getId());
        vo.setOperatorId(log.getOperatorId());
        vo.setOperatorName(log.getOperatorName());
        vo.setAction(log.getAction());
        vo.setResourceType(log.getResourceType());
        vo.setResourceId(log.getResourceId());
        vo.setHttpMethod(log.getHttpMethod());
        vo.setRequestPath(log.getRequestPath());
        vo.setIp(log.getIp());
        vo.setDetail(log.getDetail());
        vo.setSuccess(log.getSuccess());
        vo.setErrorMessage(log.getErrorMessage());
        vo.setTraceId(log.getTraceId());
        vo.setCreatedAt(log.getCreatedAt());
        return vo;
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
