package com.maas.admin.domain.entity;

import java.time.OffsetDateTime;

/** 站内通知。 */
public record Notification(
        Long id, Long tenantId, String userId, String type, String title,
        String titleKey, String content, String contentKey, String paramsJson,
        String link, boolean read, OffsetDateTime createdAt, OffsetDateTime readAt) {
}
