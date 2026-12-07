package com.northstar.it.internal.vo;

import java.util.List;

/**
 * 内部 API 用户简要信息：绝不包含手机号、邮箱与密码哈希。
 */
public record InternalUserBriefVO(
        Long userId,
        String name,
        Long departmentId,
        String departmentName,
        List<String> roleCodes) {
}
