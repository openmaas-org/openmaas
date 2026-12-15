package com.maas.compress.infrastructure.rpc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import com.maas.compress.domain.port.CompressionPlanAuditPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/** Plan 审计客户端：失败只告警，不阻断执行。 */
@Component
public class CompressionPlanAuditClient implements CompressionPlanAuditPort {

    private static final Logger log = LoggerFactory.getLogger(CompressionPlanAuditClient.class);
    private final RestClient client;
    private final ObjectMapper objectMapper;

    public CompressionPlanAuditClient(
            @Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri,
            ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public void record(String action, Long planId, Map<String, Object> detail) {
        UserContext context = UserContext.get();
        Long tenantId = context == null || context.getTenantId() == null
                ? TenantContext.getTenantId() : context.getTenantId();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId);
        body.put("userId", context == null ? AuditUser.current() : context.getUserId());
        body.put("username", context == null ? AuditUser.current() : context.getUsername());
        body.put("action", action);
        body.put("resource", "compression_plan");
        body.put("resourceId", planId == null ? null : String.valueOf(planId));
        try {
            body.put("detailJson", objectMapper.writeValueAsString(detail));
            client.post().uri("/internal/admin/audit").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            log.warn("[PLAN AUDIT] write failed action={} plan={}: {}", action, planId, ex.getMessage());
        }
    }
}
