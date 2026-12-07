package com.northstar.it.internal.service;

import com.northstar.it.internal.vo.InternalUserBriefVO;

public interface InternalUserQueryService {

    /**
     * 用户简要信息；不存在或已禁用返回 40401。
     */
    InternalUserBriefVO brief(Long userId);
}
