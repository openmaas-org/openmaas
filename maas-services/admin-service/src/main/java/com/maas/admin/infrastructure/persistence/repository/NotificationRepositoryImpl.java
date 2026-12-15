package com.maas.admin.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.admin.domain.entity.Notification;
import com.maas.admin.domain.repository.NotificationRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/** JDBC 通知仓储。 */
@Repository
public class NotificationRepositoryImpl implements NotificationRepository {

    private final JdbcTemplate jdbc;

    public NotificationRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Notification save(Notification notification) {
        long id = notification.id() == null ? IdWorker.getId() : notification.id();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO notification
                  (id, tenant_id, user_id, type, title, title_key, content, content_key,
                   params_json, link, is_read, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, false, ?)
                """, id, notification.tenantId(), notification.userId(), notification.type(),
                notification.title(), notification.titleKey(), notification.content(),
                notification.contentKey(), notification.paramsJson(), notification.link(), now);
        return new Notification(id, notification.tenantId(), notification.userId(),
                notification.type(), notification.title(), notification.titleKey(),
                notification.content(), notification.contentKey(), notification.paramsJson(),
                notification.link(), false, now, null);
    }

    @Override
    public List<Notification> list(Long tenantId, String userId, boolean unreadOnly, int limit) {
        return jdbc.query("""
                SELECT * FROM notification
                WHERE tenant_id=? AND user_id=? AND (? = false OR is_read = false)
                ORDER BY created_at DESC LIMIT ?
                """, mapper(), tenantId, userId, unreadOnly, Math.max(1, Math.min(100, limit)));
    }

    @Override
    public long unreadCount(Long tenantId, String userId) {
        Long count = jdbc.queryForObject("""
                SELECT count(*) FROM notification
                WHERE tenant_id=? AND user_id=? AND is_read=false
                """, Long.class, tenantId, userId);
        return count == null ? 0 : count;
    }

    @Override
    public int markRead(Long tenantId, String userId, Long id) {
        return jdbc.update("""
                UPDATE notification SET is_read=true, read_at=now()
                WHERE tenant_id=? AND user_id=? AND id=?
                """, tenantId, userId, id);
    }

    @Override
    public int markAllRead(Long tenantId, String userId) {
        return jdbc.update("""
                UPDATE notification SET is_read=true, read_at=now()
                WHERE tenant_id=? AND user_id=? AND is_read=false
                """, tenantId, userId);
    }

    private RowMapper<Notification> mapper() {
        return (rs, i) -> new Notification(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getString("user_id"), rs.getString("type"), rs.getString("title"),
                rs.getString("title_key"), rs.getString("content"), rs.getString("content_key"),
                rs.getString("params_json"), rs.getString("link"), rs.getBoolean("is_read"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("read_at", OffsetDateTime.class));
    }
}
