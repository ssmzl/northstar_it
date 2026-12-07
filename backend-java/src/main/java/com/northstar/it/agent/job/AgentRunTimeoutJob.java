package com.northstar.it.agent.job;

import com.northstar.it.agent.service.AgentRunTimeoutService;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 工作流运行超时任务：每分钟扫描一次，可重复执行；首版单实例部署，不引入分布式调度锁。
 */
@Component
public class AgentRunTimeoutJob {

    private static final Logger log = LoggerFactory.getLogger(AgentRunTimeoutJob.class);

    private final AgentRunTimeoutService timeoutService;

    public AgentRunTimeoutJob(AgentRunTimeoutService timeoutService) {
        this.timeoutService = timeoutService;
    }

    @Scheduled(fixedDelayString = "${northstar.schedule.agent-run-timeout-interval-ms:60000}",
            initialDelayString = "${northstar.schedule.agent-run-timeout-initial-delay-ms:60000}")
    public void markTimeout() {
        try {
            int count = timeoutService.markTimedOut(LocalDateTime.now());
            if (count > 0) {
                log.warn("工作流运行超时扫描完成，置 TIMEOUT 条数={}", count);
            }
        } catch (RuntimeException ex) {
            log.error("工作流运行超时扫描失败", ex);
        }
    }
}
