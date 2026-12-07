package com.northstar.it.common.integration.dto;

import java.util.List;

/**
 * 传给模型的最小用户上下文：只含展示所需字段，不含联系方式与权限明细。
 */
public record PythonUserContext(
        Long userId,
        String realName,
        String departmentName,
        List<String> roleCodes) {
}
