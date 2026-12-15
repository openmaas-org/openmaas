/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

/**
 * 镜像服务客户端（列运行时镜像产物；触发构建）。分层：infrastructure。
 *
 * <p>只读列产物失败时静默返回空（“静态优先 + 动态兜底”）。</p>
 */
@Component
public class HttpImageCatalogClient {

    private static final Logger log = LoggerFactory.getLogger(HttpImageCatalogClient.class);

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpImageCatalogClient(@Value("${maas.services.image-uri:http://localhost:8085}") String imageUri,
                                  ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(imageUri).build();
        this.objectMapper = objectMapper;
    }

    /** 查询镜像产物（repository:tag 列表），keyword 过滤；失败返回空。 */
    public List<String> listArtifacts(String keyword) {
        try {
            String body = client.get()
                    .uri(uri -> uri.path("/api/v1/images/artifacts")
                            .queryParam("page", 1).queryParam("size", 200)
                            .queryParam("keyword", keyword == null ? "" : keyword).build())
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode records = objectMapper.readTree(body).path("data").path("records");
            List<String> out = new ArrayList<>();
            for (JsonNode r : records) {
                String repo = r.path("repository").asText(null);
                String tag = r.path("tag").asText(null);
                if (repo != null && !repo.isBlank()) {
                    out.add(tag == null || tag.isBlank() ? repo : repo + ":" + tag);
                }
            }
            return out;
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[IMAGE CATALOG] list artifacts failed: {}", ex.getMessage());
            return List.of();
        }
    }

    /** 构建任务详情（原始 data 节点）；失败抛异常。 */
    public JsonNode buildDetail(String buildId) {
        return getJson("/api/v1/images/builds/" + buildId);
    }

    /** 构建任务增量事件（cursor after）；失败返回空数组。 */
    public JsonNode buildEvents(String buildId, long after, int limit) {
        try {
            return getJson("/api/v1/images/builds/" + buildId + "/events/cursor?after=" + after + "&limit=" + limit);
        } catch (Exception ex) {  // noqa: BLE001
            return objectMapper.createArrayNode();
        }
    }

    private JsonNode getJson(String path) {
        try {
            String body = client.get().uri(path)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.NOT_FOUND,
                        "镜像服务查询失败: " + root.path("message").asText());
            }
            return root.path("data");
        } catch (com.maas.common.core.exception.BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INTERNAL_ERROR, "镜像服务请求失败: " + ex.getMessage());
        }
    }

    /** 创建构建任务（specJson → buildId）；失败抛异常由上层提示。 */
    public String createBuild(String specJson, String nodeId, String source) {
        try {
            String body = client.post()
                    .uri("/api/v1/images/builds")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .body(java.util.Map.of("specJson", specJson,
                            "nodeId", nodeId == null ? "" : nodeId,
                            "source", source == null ? "training" : source))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.INVALID_PARAM,
                        "镜像构建创建失败: " + root.path("message").asText());
            }
            return root.path("data").path("id").asText();
        } catch (com.maas.common.core.exception.BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM, "镜像构建请求失败: " + ex.getMessage());
        }
    }
}
