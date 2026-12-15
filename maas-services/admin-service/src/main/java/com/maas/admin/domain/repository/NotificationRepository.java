package com.maas.admin.domain.repository;

import com.maas.admin.domain.entity.Notification;

import java.util.List;

/** 通知仓储。 */
public interface NotificationRepository {

    Notification save(Notification notification);

    List<Notification> list(Long tenantId, String userId, boolean unreadOnly, int limit);

    long unreadCount(Long tenantId, String userId);

    int markRead(Long tenantId, String userId, Long id);

    int markAllRead(Long tenantId, String userId);
}
