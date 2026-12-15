/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.eval.domain.port.InferenceEndpointResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 基于 HTTP 的推理 endpoint 解析器（调 serving-service）。
 *
 * <p>分层：infrastructure。</p>
 */
@Component
public class HttpInferenceEndpointResolver implements InferenceEndpointResolver {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpInferenceEndpointResolver(
            @Value("${maas.services.serving-uri:http://localhost:8085}") String servingUri,
            ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(servingUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public String resolve(Long inferenceInstanceId) {
        try {
            String response = client.get().uri("/api/v1/inference-instances/" + inferenceInstanceId)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode data = objectMapper.readTree(response).path("data");
            String endpointUrl = data.path("endpointUrl").asText(null);
            if (endpointUrl == null || endpointUrl.isBlank()) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "推理实例未就绪（无 endpointUrl）");
            }
            return endpointUrl;
        } catch (BizException ex) {
            throw ex;
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            throw new BizException(ErrorCode.INFERENCE_ENDPOINT_NOT_FOUND, "推理实例不存在: " + inferenceInstanceId);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "推理实例解析异常: " + ex.getMessage());
        }
    }
}
