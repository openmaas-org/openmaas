/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.gpu;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * GPU Governor 共享客户端。
 *
 * <p>只负责 HTTP、队列轮询和租约生命周期；不直接访问 gpu_lease 表。</p>
 */
public class GpuLeaseClient {

    private final RestClient client;
    private final ObjectMapper mapper;
    private final long tenantId;
    private final String internalToken;
    private final long pollMs;

    public GpuLeaseClient(String baseUrl, String internalToken, long tenantId, long pollMs) {
        this.client = RestClient.builder().baseUrl(baseUrl).build();
        this.mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        this.internalToken = internalToken == null ? "" : internalToken;
        this.tenantId = tenantId;
        this.pollMs = Math.max(200, pollMs);
    }

    /**
     * 申请并等待租约。
     *
     * @param request 申请
     * @return RESERVED 租约
     */
    public GpuLeaseResponse acquireAndWait(GpuLeaseRequest request) {
        GpuLeaseResponse lease = acquire(request);
        long deadline = System.nanoTime()
                + Duration.ofMillis(request.maxWaitMs()).toNanos();
        while ("QUEUED".equals(lease.state())) {
            if (System.nanoTime() >= deadline) {
                release(lease, "queue timeout");
                throw new GpuLeaseException("GPU lease queue timeout");
            }
            try {
                Thread.sleep(pollMs);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new GpuLeaseException("interrupted while waiting for GPU lease", ex);
            }
            lease = get(lease.id());
        }
        if (!"RESERVED".equals(lease.state())) {
            throw new GpuLeaseException("GPU lease state=" + lease.state());
        }
        return lease;
    }

    /** 申请租约，可能返回 QUEUED。 */
    public GpuLeaseResponse acquire(GpuLeaseRequest request) {
        return data(post("/internal/gpu/leases", request));
    }

    /** 查询租约。 */
    public GpuLeaseResponse get(long id) {
        return data(getJson("/internal/gpu/leases/" + id));
    }

    /** 续租。 */
    public void heartbeat(long id, String token, int ttlSeconds) {
        post("/internal/gpu/leases/" + id + "/heartbeat?ttlSeconds=" + ttlSeconds, null, token);
    }

    /** 释放；失败由 TTL reaper 兜底。 */
    public void release(GpuLeaseResponse lease, String reason) {
        release(lease, reason, null);
    }

    /**
     * 释放并上报实际释放显存，供 scheduler 对账。
     *
     * @param lease 租约
     * @param reason 释放原因
     * @param observedReleasedMb 实际释放 MiB；可空
     */
    public void release(GpuLeaseResponse lease, String reason, Long observedReleasedMb) {
        try {
            var req = client.delete()
                    .uri(uri -> {
                        var builder = uri.path("/internal/gpu/leases/" + lease.id())
                                .queryParam("reason", reason);
                        if (observedReleasedMb != null) {
                            builder.queryParam("observedReleasedMb", observedReleasedMb);
                        }
                        return builder.build();
                    })
                    .headers(headers -> headers(headers));
            if (lease.fencingToken() != null) {
                req.header("X-Gpu-Fencing-Token", lease.fencingToken());
            }
            parse(req.retrieve().body(String.class));
        } catch (Exception ignored) {
            // 释放失败不能覆盖任务结果；TTL reaper 会回收。
        }
    }

    /** 状态快照。 */
    public JsonNode status() {
        return getJson("/internal/gpu/status");
    }

    private JsonNode post(String path, Object body) {
        return post(path, body, null);
    }

    private JsonNode post(String path, Object body, String fencingToken) {
        var req = client.post().uri(path).headers(headers -> headers(headers));
        if (fencingToken != null) {
            req.header("X-Gpu-Fencing-Token", fencingToken);
        }
        if (body != null) {
            req.contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(body);
        }
        return parse(req.retrieve().body(String.class));
    }

    private JsonNode getJson(String path) {
        return parse(client.get().uri(path).headers(headers -> headers(headers))
                .retrieve().body(String.class));
    }

    private void headers(org.springframework.http.HttpHeaders headers) {
        headers.set("X-Tenant-Id", String.valueOf(tenantId));
        if (!internalToken.isBlank()) {
            headers.set("X-Internal-Token", internalToken);
        }
    }

    private GpuLeaseResponse data(JsonNode root) {
        try {
            return mapper.treeToValue(root.path("data"), GpuLeaseResponse.class);
        } catch (Exception ex) {
            throw new GpuLeaseException("invalid GPU lease response", ex);
        }
    }

    private JsonNode parse(String raw) {
        try {
            JsonNode root = mapper.readTree(raw == null ? "{}" : raw);
            if (root.path("code").asInt(0) != 0) {
                throw new GpuLeaseException(root.path("message").asText("GPU Governor error"));
            }
            return root;
        } catch (GpuLeaseException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new GpuLeaseException("invalid GPU Governor response", ex);
        }
    }
}
