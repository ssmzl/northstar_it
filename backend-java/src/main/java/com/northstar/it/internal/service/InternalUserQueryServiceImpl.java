package com.northstar.it.internal.service;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.PermissionService;
import com.northstar.it.internal.vo.InternalUserBriefVO;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 内部用户简要信息：复用权限快照加载，字段最小化。
 */
@Service
public class InternalUserQueryServiceImpl implements InternalUserQueryService {

    private final PermissionService permissionService;

    public InternalUserQueryServiceImpl(PermissionService permissionService) {
        this.permissionService = permissionService;
    }

    @Override
    public InternalUserBriefVO brief(Long userId) {
        LoginUser user = userId == null ? null : permissionService.getLoginUser(userId);
        if (user == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在或已禁用");
        }
        return new InternalUserBriefVO(user.getUserId(), user.getRealName(), user.getDepartmentId(),
                user.getDepartmentName(),
                user.getRoleCodes() == null ? List.of() : List.copyOf(user.getRoleCodes()));
    }
}
