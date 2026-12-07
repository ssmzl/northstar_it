package com.northstar.it.internal.controller;

import com.northstar.it.common.api.Result;
import com.northstar.it.internal.service.InternalUserQueryService;
import com.northstar.it.internal.vo.InternalUserBriefVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "内部接口", description = "Python → Java 内部只读接口，需 X-Internal-Token")
@RestController
@RequestMapping("/internal/v1/users")
public class InternalUserController {

    private final InternalUserQueryService queryService;

    public InternalUserController(InternalUserQueryService queryService) {
        this.queryService = queryService;
    }

    @Operation(summary = "用户简要信息")
    @GetMapping("/{userId}/brief")
    public Result<InternalUserBriefVO> brief(@PathVariable Long userId) {
        return Result.success(queryService.brief(userId));
    }
}
