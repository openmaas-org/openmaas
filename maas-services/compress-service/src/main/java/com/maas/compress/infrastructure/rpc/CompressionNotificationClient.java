package com.maas.compress.infrastructure.rpc;

import com.maas.compress.domain.port.CompressionNotificationPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/** 站内通知客户端：失败只告警，不阻断执行。 */
@Component
public class CompressionNotificationClient implements CompressionNotificationPort {

    private static final Logger log = LoggerFactory.getLogger(CompressionNotificationClient.class);
    private final RestClient client;

    public CompressionNotificationClient(
            @Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
    }

    @Override
    public void cleanupFinished(Long tenantId, String userId, Long cleanupId, String status, String message) {
        if (userId == null || userId.isBlank()) return;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId == null ? 0L : tenantId);
        body.put("userId", userId);
        body.put("type", "storage_cleanup");
        body.put("title", "success".equals(status) ? "存储清理完成" : "存储清理未完成");
        body.put("titleKey", "success".equals(status)
                ? "notification.cleanup.storage.title.success" : "notification.cleanup.storage.title.fail");
        body.put("content", message);
        body.put("contentKey", "notification.cleanup.content");
        body.put("link", "/settings/storage");
        try {
            client.post().uri("/internal/admin/notifications").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            log.warn("[CLEANUP NOTIFY] write failed cleanup={} status={}: {}",
                    cleanupId, status, ex.getMessage());
        }
    }

    @Override
    public void planFinished(Long tenantId, Long userId, Long planId, String status, String error) {
        if (userId == null) return;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId);
        body.put("userId", String.valueOf(userId));
        boolean ok = "succeeded".equals(status);
        body.put("type", "compress_plan");
        body.put("title", "压缩方案" + (ok ? "执行成功" : "执行失败"));
        body.put("titleKey", ok ? "notification.compressPlan.title.success" : "notification.compressPlan.title.fail");
        body.put("content", error == null || error.isBlank()
                ? "方案 " + planId + " 已" + (ok ? "完成" : "结束")
                : "方案 " + planId + " 失败：" + error);
        body.put("contentKey", ok ? "notification.compressPlan.content.success" : "notification.compressPlan.content.fail");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("planId", planId);
        params.put("error", error == null ? "" : error);
        body.put("params", params);
        body.put("link", "/compress/plans/" + planId);
        try {
            client.post().uri("/internal/admin/notifications").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            log.warn("[PLAN NOTIFY] write failed plan={} status={}: {}", planId, status, ex.getMessage());
        }
    }
}
