package com.maas.artifact.app.service;

import com.maas.common.core.tenant.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 租户公开发布策略（admin.system_setting）。 */
@Service
public class PublicationPolicyService {

    /** 策略快照。 */
    public record Policy(boolean fastEnabled, boolean fastAutoApprove,
                         boolean requireSecondConfirm, String publicContact,
                         List<String> defaultTags) {
    }

    private final JdbcTemplate jdbc;

    public PublicationPolicyService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 读取当前租户策略；tenant_id=0 作为默认值。 */
    public Policy current() {
        Map<String, String> values = new HashMap<>();
        try {
            jdbc.query("""
                    SELECT config_key,config_value FROM admin.system_setting
                    WHERE tenant_id IN (0,?) ORDER BY tenant_id
                    """, (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                            values.put(rs.getString("config_key"), rs.getString("config_value")),
                    TenantContext.getTenantId());
        } catch (Exception ignored) {
            // 配置表不可用时使用默认策略
        }
        return new Policy(
                bool(values, "artifact.publication.fast_enabled", true),
                bool(values, "artifact.publication.fast_auto_approve", true),
                bool(values, "artifact.publication.fast_require_second_confirm", false),
                values.getOrDefault("artifact.publication.public_contact", ""),
                split(values.get("artifact.publication.default_tags")));
    }

    private boolean bool(Map<String, String> values, String key, boolean fallback) {
        String value = values.get(key);
        return value == null || value.isBlank() ? fallback : Boolean.parseBoolean(value);
    }

    private List<String> split(String value) {
        if (value == null || value.isBlank()) return List.of();
        List<String> tags = new ArrayList<>();
        for (String item : value.split("[,，\\s]+")) {
            if (!item.isBlank()) tags.add(item.trim());
        }
        return tags;
    }
}
