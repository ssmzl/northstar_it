package com.northstar.it.common.health;

import com.northstar.it.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 应用存活探针。中间件连通性由 actuator/health 暴露。
 */
@Tag(name = "系统健康", description = "应用存活探针")
@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final String serviceName;

    public HealthController(@Value("${spring.application.name}") String serviceName) {
        this.serviceName = serviceName;
    }

    @Operation(summary = "查询应用健康状态")
    @GetMapping
    public Result<HealthInfo> health() {
        return Result.success(new HealthInfo(serviceName, "UP", LocalDateTime.now().format(TIME_FORMATTER)));
    }
}
