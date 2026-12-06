package com.northstar.it.system.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.common.web.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 审计切面：位于事务切面之外，业务事务回滚后仍能记录失败操作。
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuditLogAspect {

    private static final Logger log = LoggerFactory.getLogger(AuditLogAspect.class);

    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    public AuditLogAspect(AuditLogService auditLogService, ObjectMapper objectMapper) {
        this.auditLogService = auditLogService;
        this.objectMapper = objectMapper;
    }

    @Around("@annotation(auditLog)")
    public Object around(ProceedingJoinPoint joinPoint, AuditLog auditLog) throws Throwable {
        long startedAt = System.currentTimeMillis();
        try {
            Object result = joinPoint.proceed();
            record(joinPoint, auditLog, true, null, System.currentTimeMillis() - startedAt);
            return result;
        } catch (Throwable ex) {
            record(joinPoint, auditLog, false, ex.getMessage(), System.currentTimeMillis() - startedAt);
            throw ex;
        }
    }

    private void record(ProceedingJoinPoint joinPoint, AuditLog auditLog, boolean success, String errorMessage,
            long durationMs) {
        try {
            HttpServletRequest request = currentRequest();
            LoginUser operator = SecurityUtils.currentUserOrNull();
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("method", joinPoint.getSignature().toShortString());
            detail.put("durationMs", durationMs);
            auditLogService.record(operator == null ? null : operator.getUserId(),
                    operator == null ? null : operator.getRealName(),
                    auditLog.action(), auditLog.resourceType(), resolveResourceId(joinPoint),
                    request == null ? null : request.getMethod(),
                    request == null ? null : request.getRequestURI(),
                    request == null ? null : request.getRemoteAddr(),
                    request == null ? null : request.getHeader("User-Agent"),
                    objectMapper.writeValueAsString(detail), success, errorMessage,
                    TraceContext.currentTraceId());
        } catch (Exception ex) {
            log.error("审计日志写入失败 action={}", auditLog.action(), ex);
        }
    }

    private String resolveResourceId(ProceedingJoinPoint joinPoint) {
        for (Object arg : joinPoint.getArgs()) {
            if (arg instanceof Long value) {
                return String.valueOf(value);
            }
        }
        return null;
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }
}
