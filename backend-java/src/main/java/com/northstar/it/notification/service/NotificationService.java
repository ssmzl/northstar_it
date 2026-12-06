package com.northstar.it.notification.service;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.notification.enums.NotificationType;
import com.northstar.it.notification.vo.NotificationVO;

public interface NotificationService {

    PageResult<NotificationVO> page(Long userId, boolean unreadOnly, long pageNum, long pageSize);

    long unreadCount(Long userId);

    void markRead(Long id, Long userId);

    void markAllRead(Long userId);

    void create(Long recipientId, NotificationType type, String title, String content, String bizType,
            Long bizId);
}
