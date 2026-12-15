/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.port;

/**
 * 推理实例 endpoint 解析端口（读 serving-service）。
 *
 * <p>分层：domain 定义端口，infrastructure 通过 HTTP 实现。</p>
 */
public interface InferenceEndpointResolver {

    /**
     * 解析推理实例的 endpointUrl。
     *
     * @param inferenceInstanceId 实例 ID
     * @return OpenAI 兼容基址，如 http://host:8000/v1
     */
    String resolve(Long inferenceInstanceId);
}
