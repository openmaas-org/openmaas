package com.maas.admin.app.service;

import com.maas.admin.domain.entity.Notification;
import com.maas.admin.domain.repository.NotificationRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/** 站内通知服务。 */
@Service
public class NotificationService {

    private final NotificationRepository repository;

    public NotificationService(NotificationRepository repository) {
        this.repository = repository;
    }

    /** 创建通知。 */
    public Notification create(Long tenantId, String userId, String type, String title,
                               String titleKey, String content, String contentKey,
                               String paramsJson, String link) {
        return repository.save(new Notification(null, tenantId == null ? 0L : tenantId,
                userId, type, title, titleKey, content, contentKey, paramsJson, link, false, null, null));
    }

    /** 当前用户通知。 */
    public List<Notification> list(Long tenantId, String userId, boolean unreadOnly, int limit) {
        return repository.list(tenantId, userId, unreadOnly, limit);
    }

    /** 未读数。 */
    public long unread(Long tenantId, String userId) {
        return repository.unreadCount(tenantId, userId);
    }

    /** 标记已读。 */
    public void read(Long tenantId, String userId, Long id) {
        repository.markRead(tenantId, userId, id);
    }

    /** 全部已读。 */
    public void readAll(Long tenantId, String userId) {
        repository.markAllRead(tenantId, userId);
    }
}
