package com.northstar.it.internal.controller;

import com.northstar.it.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部存活探针：供 Python 服务探测，不访问数据库与中间件。
 */
@Tag(name = "内部接口", description = "Python → Java 内部只读接口，需 X-Internal-Token")
@RestController
@RequestMapping("/internal/v1/health")
public class InternalHealthController {

    @Operation(summary = "内部健康检查")
    @GetMapping
    public Result<Map<String, String>> health() {
        return Result.success(Map.of("status", "ok"));
    }
}
