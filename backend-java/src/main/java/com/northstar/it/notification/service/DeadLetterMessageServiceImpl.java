package com.northstar.it.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.notification.dto.DeadLetterQuery;
import com.northstar.it.notification.entity.SysDeadLetterMessage;
import com.northstar.it.notification.mapper.SysDeadLetterMessageMapper;
import com.northstar.it.notification.mq.RabbitMqConfig;
import com.northstar.it.notification.vo.DeadLetterMessageVO;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 死信消息实现。重放只在消息确实投递出去之后才更新状态，避免出现“标记已重放但没发出去”。
 */
@Service
public class DeadLetterMessageServiceImpl implements DeadLetterMessageService {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterMessageServiceImpl.class);

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_REPLAYED = "REPLAYED";
    public static final String STATUS_IGNORED = "IGNORED";
    public static final String STATUS_FAILED = "FAILED";

    private static final int MAX_PAYLOAD_CHARS = 200_000;

    private final SysDeadLetterMessageMapper deadLetterMapper;
    private final RabbitTemplate rabbitTemplate;

    public DeadLetterMessageServiceImpl(SysDeadLetterMessageMapper deadLetterMapper,
            RabbitTemplate rabbitTemplate) {
        this.deadLetterMapper = deadLetterMapper;
        this.rabbitTemplate = rabbitTemplate;
    }

    @Override
    @Transactional
    public void recordDeadLetter(String messageId, String eventType, String originalExchange,
            String routingKey, String payload, String exceptionMessage) {
        SysDeadLetterMessage record = new SysDeadLetterMessage();
        record.setMessageId(truncate(messageId, 64));
        record.setEventType(truncate(eventType, 64));
        record.setOriginalExchange(truncate(originalExchange, 128));
        record.setRoutingKey(truncate(routingKey, 128));
        record.setPayload(truncate(payload, MAX_PAYLOAD_CHARS));
        record.setExceptionMessage(truncate(exceptionMessage, 1000));
        record.setStatus(STATUS_PENDING);
        record.setReplayCount(0);
        record.setCreatedAt(LocalDateTime.now());
        deadLetterMapper.insert(record);
    }

    @Override
    public PageResult<DeadLetterMessageVO> page(DeadLetterQuery query) {
        long pageNum = Math.max(1, query.getPageNum());
        long pageSize = Math.min(100, Math.max(1, query.getPageSize()));
        QueryWrapper<SysDeadLetterMessage> wrapper = Wrappers.query();
        if (StringUtils.hasText(query.getStatus())) {
            wrapper.eq("status", query.getStatus().trim().toUpperCase());
        }
        if (StringUtils.hasText(query.getKeyword())) {
            String keyword = query.getKeyword().trim();
            wrapper.and(condition -> condition.like("message_id", keyword)
                    .or().like("event_type", keyword)
                    .or().like("routing_key", keyword));
        }
        wrapper.orderByDesc("id");
        Page<SysDeadLetterMessage> page = new Page<>(pageNum, pageSize);
        deadLetterMapper.selectPage(page, wrapper);
        List<DeadLetterMessageVO> items = page.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(items, page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public DeadLetterMessageVO replay(Long id) {
        SysDeadLetterMessage record = requireMessage(id);
        if (!STATUS_PENDING.equals(record.getStatus()) && !STATUS_FAILED.equals(record.getStatus())) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "状态为 " + record.getStatus() + " 的死信消息不允许重放");
        }
        String routingKey = record.getRoutingKey();
        if (!StringUtils.hasText(routingKey) || RabbitMqConfig.DEAD_LETTER_ROUTING_KEY.equals(routingKey)) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "缺少原始路由键，无法重放该消息，请人工排查");
        }
        if (!StringUtils.hasText(record.getPayload())) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "死信消息体为空，无法重放");
        }

        LoginUser operator = SecurityUtils.currentUser();
        try {
            rabbitTemplate.send(RabbitMqConfig.EXCHANGE, routingKey, buildMessage(record));
        } catch (RuntimeException ex) {
            log.error("死信重放失败 id={} routingKey={}", id, routingKey, ex);
            markFailed(record, ex.getMessage());
            throw new BizException(ErrorCode.DEPENDENCY_UNAVAILABLE, "重放失败：消息队列不可用，请稍后重试");
        }

        SysDeadLetterMessage update = new SysDeadLetterMessage();
        update.setId(record.getId());
        update.setStatus(STATUS_REPLAYED);
        update.setReplayCount((record.getReplayCount() == null ? 0 : record.getReplayCount()) + 1);
        update.setReplayedAt(LocalDateTime.now());
        update.setReplayedBy(operator.getUserId());
        update.setLastError(null);
        deadLetterMapper.updateById(update);
        log.info("死信重放 id={} messageId={} routingKey={} operator={}",
                id, record.getMessageId(), routingKey, operator.getUserId());
        return toVO(deadLetterMapper.selectById(record.getId()));
    }

    @Override
    public DeadLetterMessageVO ignore(Long id) {
        SysDeadLetterMessage record = requireMessage(id);
        if (STATUS_IGNORED.equals(record.getStatus())) {
            return toVO(record);
        }
        LoginUser operator = SecurityUtils.currentUser();
        SysDeadLetterMessage update = new SysDeadLetterMessage();
        update.setId(record.getId());
        update.setStatus(STATUS_IGNORED);
        update.setReplayedBy(operator.getUserId());
        deadLetterMapper.updateById(update);
        log.info("死信标记忽略 id={} operator={}", id, operator.getUserId());
        return toVO(deadLetterMapper.selectById(record.getId()));
    }

    /**
     * 用原始报文重建消息：走 send 而不是 convertAndSend，避免 JSON 报文被二次序列化。
     */
    private Message buildMessage(SysDeadLetterMessage record) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setContentEncoding(StandardCharsets.UTF_8.name());
        properties.setMessageId(record.getMessageId());
        properties.setHeader("x-dead-letter-replay-id", record.getId());
        return new Message(record.getPayload().getBytes(StandardCharsets.UTF_8), properties);
    }

    private void markFailed(SysDeadLetterMessage record, String error) {
        SysDeadLetterMessage update = new SysDeadLetterMessage();
        update.setId(record.getId());
        update.setStatus(STATUS_FAILED);
        update.setReplayCount((record.getReplayCount() == null ? 0 : record.getReplayCount()) + 1);
        update.setReplayedAt(LocalDateTime.now());
        update.setLastError(truncate(error, 500));
        deadLetterMapper.updateById(update);
    }

    private SysDeadLetterMessage requireMessage(Long id) {
        SysDeadLetterMessage record = id == null ? null : deadLetterMapper.selectById(id);
        if (record == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "死信消息不存在");
        }
        return record;
    }

    private DeadLetterMessageVO toVO(SysDeadLetterMessage entity) {
        DeadLetterMessageVO vo = new DeadLetterMessageVO();
        vo.setId(entity.getId());
        vo.setMessageId(entity.getMessageId());
        vo.setEventType(entity.getEventType());
        vo.setOriginalExchange(entity.getOriginalExchange());
        vo.setRoutingKey(entity.getRoutingKey());
        vo.setPayload(entity.getPayload());
        vo.setExceptionMessage(entity.getExceptionMessage());
        vo.setStatus(entity.getStatus());
        vo.setReplayCount(entity.getReplayCount());
        vo.setReplayedAt(entity.getReplayedAt());
        vo.setReplayedBy(entity.getReplayedBy());
        vo.setLastError(entity.getLastError());
        vo.setCreatedAt(entity.getCreatedAt());
        vo.setUpdatedAt(entity.getUpdatedAt());
        return vo;
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
