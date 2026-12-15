package com.maas.compress.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/** 调用 artifact-service 的 DEV 制品清理接口。 */
@Component
public class HttpArtifactCleanupClient {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpArtifactCleanupClient(
            @Value("${maas.services.artifact-uri:http://localhost:8084}") String artifactUri,
            ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(artifactUri).build();
        this.objectMapper = objectMapper;
    }

    /** 只读前置检查。 */
    public Check check(Long artifactId) {
        JsonNode data = request("GET", "/api/v1/artifacts/" + artifactId + "/cleanup/check", null);
        return new Check(data.path("eligible").asBoolean(false), data.path("sizeBytes").asLong(),
                data.path("target").asText(null), textList(data.path("blockers")));
    }

    /** 提交清理请求。 */
    public Job request(Long artifactId, String reason) {
        JsonNode data = request("POST", "/api/v1/artifacts/" + artifactId + "/cleanup",
                Map.of("reason", reason == null ? "" : reason));
        return new Job(data.path("id").asLong(), data.path("status").asText());
    }

    /** 取消清理请求。 */
    public void cancel(Long cleanupId) {
        request("POST", "/api/v1/artifacts/cleanup/" + cleanupId + "/cancel", null);
    }

    private JsonNode request(String method, String path, Object body) {
        String response;
        if ("GET".equals(method)) {
            var spec = client.get().uri(path)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()));
            addUserHeaders(spec);
            response = spec.retrieve().body(String.class);
        } else {
            var spec = client.post().uri(path)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()));
            addUserHeaders(spec);
            if (body != null) spec.body(body);
            response = spec.retrieve().body(String.class);
        }
        try {
            return objectMapper.readTree(response).path("data");
        } catch (Exception ex) {
            throw new IllegalStateException("artifact cleanup response parse failed", ex);
        }
    }

    private void addUserHeaders(org.springframework.web.client.RestClient.RequestHeadersSpec<?> spec) {
        UserContext context = UserContext.get();
        if (context != null && context.getUserId() != null) spec.header("X-User-Id", context.getUserId());
        if (context != null && context.getUsername() != null) spec.header("X-Username", context.getUsername());
        if (context != null && context.getRole() != null) spec.header("X-User-Role", context.getRole());
    }

    private java.util.List<String> textList(JsonNode node) {
        java.util.List<String> values = new java.util.ArrayList<>();
        if (node.isArray()) node.forEach(item -> values.add(item.asText()));
        return values;
    }

    /** 前置检查结果。 */
    public record Check(boolean eligible, long sizeBytes, String target,
                        java.util.List<String> blockers) {
    }

    /** 清理任务引用。 */
    public record Job(Long id, String status) {
    }
}
