package com.northstar.it.system.audit;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.system.audit.vo.AuditLogVO;
import java.time.LocalDateTime;

public interface AuditLogService {

    void record(Long operatorId, String operatorName, String action, String resourceType, String resourceId,
            String httpMethod, String requestPath, String ip, String userAgent, String detail, boolean success,
            String errorMessage, String traceId);

    PageResult<AuditLogVO> page(Long operatorId, String action, String resourceType, LocalDateTime from,
            LocalDateTime to, long pageNum, long pageSize);
}
