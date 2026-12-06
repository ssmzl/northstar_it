package com.northstar.it.ticket.job;

import com.northstar.it.ticket.service.TicketTransitionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 工单定时任务：状态条件驱动，可重复执行；首版单实例部署，不引入分布式调度锁。
 */
@Component
public class TicketScheduledJob {

    private static final Logger log = LoggerFactory.getLogger(TicketScheduledJob.class);

    private final TicketTransitionService transitionService;

    public TicketScheduledJob(TicketTransitionService transitionService) {
        this.transitionService = transitionService;
    }

    @Scheduled(fixedDelayString = "${northstar.schedule.auto-confirm-interval-ms:3600000}",
            initialDelayString = "${northstar.schedule.auto-confirm-initial-delay-ms:60000}")
    public void autoConfirm() {
        try {
            transitionService.autoConfirmDue();
        } catch (RuntimeException ex) {
            log.error("自动确认任务执行失败", ex);
        }
    }

    @Scheduled(fixedDelayString = "${northstar.schedule.auto-archive-interval-ms:86400000}",
            initialDelayString = "${northstar.schedule.auto-archive-initial-delay-ms:120000}")
    public void autoArchive() {
        try {
            transitionService.autoArchiveDue();
        } catch (RuntimeException ex) {
            log.error("自动归档任务执行失败", ex);
        }
    }

    @Scheduled(fixedDelayString = "${northstar.schedule.sla-scan-interval-ms:900000}",
            initialDelayString = "${northstar.schedule.sla-scan-initial-delay-ms:90000}")
    public void slaScan() {
        try {
            transitionService.scanSlaWarnings();
        } catch (RuntimeException ex) {
            log.error("SLA 扫描任务执行失败", ex);
        }
    }
}
