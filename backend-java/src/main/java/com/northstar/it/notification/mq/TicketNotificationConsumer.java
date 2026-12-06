package com.northstar.it.notification.mq;

import com.northstar.it.notification.enums.NotificationType;
import com.northstar.it.notification.event.EventEnvelope;
import com.northstar.it.notification.service.NotificationService;
import com.northstar.it.system.user.mapper.SysUserMapper;
import com.northstar.it.ticket.event.TicketEvents;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 工单事件消费者：写入站内通知。消费幂等由 {@link MqConsumeLogService} 保证。
 */
@Component
public class TicketNotificationConsumer {

    private static final Logger log = LoggerFactory.getLogger(TicketNotificationConsumer.class);

    static final String GROUP_CREATED = "northstar-ticket-created";
    static final String GROUP_NOTIFY = "northstar-ticket-notify";
    private static final String ADMIN_ROLE_CODE = "ADMIN";

    private final MqConsumeLogService consumeLogService;
    private final NotificationService notificationService;
    private final SysUserMapper userMapper;

    public TicketNotificationConsumer(MqConsumeLogService consumeLogService,
            NotificationService notificationService, SysUserMapper userMapper) {
        this.consumeLogService = consumeLogService;
        this.notificationService = notificationService;
        this.userMapper = userMapper;
    }

    @RabbitListener(queues = RabbitMqConfig.TICKET_CREATED_QUEUE)
    public void onTicketCreated(EventEnvelope event) {
        dispatch(GROUP_CREATED, event, this::handleCreated);
    }

    @RabbitListener(queues = RabbitMqConfig.TICKET_NOTIFY_QUEUE)
    public void onTicketNotify(EventEnvelope event) {
        dispatch(GROUP_NOTIFY, event, this::handleNotify);
    }

    private void dispatch(String group, EventEnvelope event, Handler handler) {
        if (!consumeLogService.tryStart(event.getMessageId(), group, event.getEventType())) {
            log.debug("跳过重复消息 messageId={} group={}", event.getMessageId(), group);
            return;
        }
        try {
            handler.handle(event);
            consumeLogService.markSuccess(event.getMessageId(), group);
        } catch (RuntimeException ex) {
            int retryCount = consumeLogService.markFailed(event.getMessageId(), group, ex.getMessage());
            log.error("消费失败 messageId={} group={} retry={}", event.getMessageId(), group, retryCount, ex);
            throw ex;
        }
    }

    private void handleCreated(EventEnvelope event) {
        Map<String, Object> payload = event.getPayload();
        Long applicantId = longValue(payload, "applicantId");
        String ticketNo = stringValue(payload, "ticketNo");
        String title = stringValue(payload, "title");
        notificationService.create(applicantId, NotificationType.TICKET_CREATED,
                "工单已创建：" + ticketNo,
                "您提交的工单《" + title + "》已进入待分派队列，我们会尽快受理。",
                "TICKET", longValue(payload, "ticketId"));
    }

    private void handleNotify(EventEnvelope event) {
        Map<String, Object> payload = event.getPayload();
        Long ticketId = longValue(payload, "ticketId");
        String ticketNo = stringValue(payload, "ticketNo");
        String title = stringValue(payload, "title");
        Long applicantId = longValue(payload, "applicantId");
        Long assigneeId = longValue(payload, "assigneeId");

        if (TicketEvents.TICKET_ASSIGNED.equals(event.getEventType())) {
            Long fromAssigneeId = longValue(payload, "fromAssigneeId");
            String content = "工单《" + title + "》已分派给您，请及时受理。";
            notificationService.create(assigneeId, NotificationType.TICKET_ASSIGNED,
                    "工单已分派：" + ticketNo, content, "TICKET", ticketId);
            if (fromAssigneeId != null && !fromAssigneeId.equals(assigneeId)) {
                notificationService.create(fromAssigneeId, NotificationType.TICKET_ASSIGNED,
                        "工单已改派：" + ticketNo, "工单《" + title + "》已改派给其他工程师。",
                        "TICKET", ticketId);
            }
            return;
        }

        String action = stringValue(payload, "action");
        String fromStatus = stringValue(payload, "fromStatus");
        switch (action == null ? "" : action) {
            case "START" -> notificationService.create(applicantId, NotificationType.TICKET_STATUS_CHANGED,
                    "工单已受理：" + ticketNo, "您的工单《" + title + "》已开始处理。", "TICKET", ticketId);
            case "RESOLVE" -> notificationService.create(applicantId, NotificationType.TICKET_STATUS_CHANGED,
                    "工单待确认：" + ticketNo, "工单《" + title + "》已提交解决方案，请确认是否解决。",
                    "TICKET", ticketId);
            case "CONFIRM" -> notificationService.create(assigneeId, NotificationType.TICKET_STATUS_CHANGED,
                    "用户已确认解决：" + ticketNo, "工单《" + title + "》已被申请人确认解决。",
                    "TICKET", ticketId);
            case "REOPEN" -> {
                if ("PENDING_CONFIRM".equals(fromStatus)) {
                    notificationService.create(assigneeId, NotificationType.TICKET_STATUS_CHANGED,
                            "用户退回处理：" + ticketNo, "工单《" + title + "》被申请人退回，请重新处理。",
                            "TICKET", ticketId);
                } else {
                    List<Long> adminIds = userMapper.selectUserIdsByRoleCode(ADMIN_ROLE_CODE);
                    for (Long adminId : adminIds) {
                        notificationService.create(adminId, NotificationType.TICKET_STATUS_CHANGED,
                                "工单被重新打开：" + ticketNo, "工单《" + title + "》被申请人重新打开。",
                                "TICKET", ticketId);
                    }
                }
            }
            case "REJECT" -> notificationService.create(applicantId, NotificationType.TICKET_STATUS_CHANGED,
                    "工单已驳回：" + ticketNo, "工单《" + title + "》已被驳回，请查看驳回原因。",
                    "TICKET", ticketId);
            case "CANCEL" -> notificationService.create(assigneeId, NotificationType.TICKET_STATUS_CHANGED,
                    "工单已撤销：" + ticketNo, "工单《" + title + "》已被申请人撤销。", "TICKET", ticketId);
            case "AUTO_CONFIRM", "AUTO_CLOSE" -> {
                String content = "工单《" + title + "》因超时未处理，已由系统自动流转。";
                notificationService.create(applicantId, NotificationType.TICKET_STATUS_CHANGED,
                        "工单自动流转：" + ticketNo, content, "TICKET", ticketId);
                notificationService.create(assigneeId, NotificationType.TICKET_STATUS_CHANGED,
                        "工单自动流转：" + ticketNo, content, "TICKET", ticketId);
            }
            default -> log.debug("事件 {} 动作 {} 无需通知", event.getEventType(), action);
        }
    }

    private static Long longValue(Map<String, Object> payload, String key) {
        Object value = payload == null ? null : payload.get(key);
        return value instanceof Number number ? number.longValue() : null;
    }

    private static String stringValue(Map<String, Object> payload, String key) {
        Object value = payload == null ? null : payload.get(key);
        return value == null ? null : String.valueOf(value);
    }

    @FunctionalInterface
    private interface Handler {
        void handle(EventEnvelope event);
    }
}
