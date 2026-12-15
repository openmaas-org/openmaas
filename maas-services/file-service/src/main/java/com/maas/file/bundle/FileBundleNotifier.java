package com.maas.file.bundle;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/** 打包完成通知：best-effort。 */
@Component
public class FileBundleNotifier {

    private static final Logger log = LoggerFactory.getLogger(FileBundleNotifier.class);
    private final RestClient client;

    public FileBundleNotifier(@Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
    }

    /** 发送站内通知。 */
    public void completed(Long tenantId, String userId, String domain, Long sourceId, boolean ok, String message) {
        if (userId == null || userId.isBlank()) return;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId);
        body.put("userId", userId);
        String source = domain + "/" + sourceId;
        body.put("type", "artifact_export");
        body.put("title", ok ? "产物打包完成" : "产物打包失败");
        body.put("titleKey", ok ? "notification.export.title.success" : "notification.export.title.fail");
        body.put("content", ok ? source + " 打包完成，可下载" : source + " 打包失败：" + message);
        body.put("contentKey", ok ? "notification.export.content.success" : "notification.export.content.fail");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("source", source);
        params.put("message", message == null ? "" : message);
        body.put("params", params);
        body.put("link", "artifact".equals(domain) ? "/artifacts/" + sourceId : "/datasets/" + sourceId);
        try {
            client.post().uri("/internal/admin/notifications").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            log.warn("[FILE BUNDLE] notify failed id={}: {}", sourceId, ex.getMessage());
        }
    }
}
