package com.northstar.it.notification.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.notification.entity.SysNotification;
import com.northstar.it.notification.enums.NotificationType;
import com.northstar.it.notification.mapper.SysNotificationMapper;
import com.northstar.it.notification.vo.NotificationVO;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationServiceImpl implements NotificationService {

    private final SysNotificationMapper notificationMapper;

    public NotificationServiceImpl(SysNotificationMapper notificationMapper) {
        this.notificationMapper = notificationMapper;
    }

    @Override
    public PageResult<NotificationVO> page(Long userId, boolean unreadOnly, long pageNum, long pageSize) {
        Page<SysNotification> page = new Page<>(Math.max(1, pageNum), Math.min(100, Math.max(1, pageSize)));
        notificationMapper.selectPage(page, Wrappers.<SysNotification>lambdaQuery()
                .eq(SysNotification::getRecipientId, userId)
                .eq(unreadOnly, SysNotification::getReadFlag, 0)
                .orderByDesc(SysNotification::getId));
        List<NotificationVO> items = page.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(items, page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public long unreadCount(Long userId) {
        Long count = notificationMapper.selectCount(Wrappers.<SysNotification>lambdaQuery()
                .eq(SysNotification::getRecipientId, userId)
                .eq(SysNotification::getReadFlag, 0));
        return count == null ? 0 : count;
    }

    @Override
    @Transactional
    public void markRead(Long id, Long userId) {
        SysNotification notification = notificationMapper.selectById(id);
        if (notification == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "通知不存在");
        }
        if (!notification.getRecipientId().equals(userId)) {
            throw new BizException(ErrorCode.DATA_SCOPE_DENIED, "无权访问他人通知");
        }
        if (notification.getReadFlag() != null && notification.getReadFlag() == 1) {
            return;
        }
        SysNotification update = new SysNotification();
        update.setId(id);
        update.setReadFlag(1);
        update.setReadAt(LocalDateTime.now());
        notificationMapper.updateById(update);
    }

    @Override
    @Transactional
    public void markAllRead(Long userId) {
        SysNotification update = new SysNotification();
        update.setReadFlag(1);
        update.setReadAt(LocalDateTime.now());
        notificationMapper.update(update, Wrappers.<SysNotification>lambdaUpdate()
                .eq(SysNotification::getRecipientId, userId)
                .eq(SysNotification::getReadFlag, 0));
    }

    @Override
    public void create(Long recipientId, NotificationType type, String title, String content, String bizType,
            Long bizId) {
        if (recipientId == null) {
            return;
        }
        SysNotification notification = new SysNotification();
        notification.setRecipientId(recipientId);
        notification.setType(type.name());
        notification.setTitle(title);
        notification.setContent(content);
        notification.setBizType(bizType);
        notification.setBizId(bizId);
        notification.setReadFlag(0);
        notificationMapper.insert(notification);
    }

    private NotificationVO toVO(SysNotification notification) {
        NotificationVO vo = new NotificationVO();
        vo.setId(notification.getId());
        vo.setType(notification.getType());
        vo.setTitle(notification.getTitle());
        vo.setContent(notification.getContent());
        vo.setBizType(notification.getBizType());
        vo.setBizId(notification.getBizId());
        vo.setReadFlag(notification.getReadFlag());
        vo.setReadAt(notification.getReadAt());
        vo.setCreatedAt(notification.getCreatedAt());
        return vo;
    }
}
