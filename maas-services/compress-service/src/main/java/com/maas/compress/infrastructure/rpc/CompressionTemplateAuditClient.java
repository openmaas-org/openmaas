package com.maas.compress.infrastructure.rpc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import com.maas.compress.domain.port.CompressionTemplateAuditPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/** 模板审计客户端：审计失败只告警，不阻断模板操作。 */
@Component
public class CompressionTemplateAuditClient implements CompressionTemplateAuditPort {

    private static final Logger log = LoggerFactory.getLogger(CompressionTemplateAuditClient.class);

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public CompressionTemplateAuditClient(
            @Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri,
            ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public void record(String action, Long templateId, Map<String, Object> detail) {
        UserContext context = UserContext.get();
        Long tenantId = context == null || context.getTenantId() == null
                ? TenantContext.getTenantId() : context.getTenantId();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId);
        body.put("userId", context == null ? AuditUser.current() : context.getUserId());
        body.put("username", context == null ? AuditUser.current() : context.getUsername());
        body.put("action", action);
        body.put("resource", "compression_plan_template");
        body.put("resourceId", templateId == null ? null : String.valueOf(templateId));
        try {
            body.put("detailJson", objectMapper.writeValueAsString(detail));
            client.post().uri("/internal/admin/audit").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            log.warn("[TEMPLATE AUDIT] write failed action={} template={}: {}",
                    action, templateId, ex.getMessage());
        }
    }
}
