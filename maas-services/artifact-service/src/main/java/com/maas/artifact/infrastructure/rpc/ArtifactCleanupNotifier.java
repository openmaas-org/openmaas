package com.maas.artifact.infrastructure.rpc;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/** 制品清理站内通知，best-effort。 */
@Component
public class ArtifactCleanupNotifier {

    private static final Logger log = LoggerFactory.getLogger(ArtifactCleanupNotifier.class);
    private final RestClient client;

    public ArtifactCleanupNotifier(
            @Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
    }

    /** 通知清理结果。 */
    public void notify(Long tenantId, String userId, String status, String message) {
        if (userId == null || userId.isBlank()) return;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId == null ? 0L : tenantId);
        body.put("userId", userId);
        body.put("type", "artifact_cleanup");
        body.put("title", "success".equals(status) ? "制品清理完成" : "制品清理未完成");
        body.put("titleKey", "success".equals(status)
                ? "notification.cleanup.artifact.title.success" : "notification.cleanup.artifact.title.fail");
        body.put("content", message);
        body.put("contentKey", "notification.cleanup.content");
        body.put("link", "/settings/storage");
        try {
            client.post().uri("/internal/admin/notifications").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            log.warn("[ARTIFACT CLEANUP NOTIFY] failed status={}: {}", status, ex.getMessage());
        }
    }
}
