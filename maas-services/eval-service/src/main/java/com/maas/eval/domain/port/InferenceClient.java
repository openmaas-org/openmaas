/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.port;

/**
 * 推理调用端口（出站）。
 *
 * <p>分层：domain 定义端口，infrastructure 通过 HTTP 调推理 endpoint（OpenAI 兼容）实现。</p>
 */
public interface InferenceClient {

    /**
     * 调用推理 endpoint 生成回复。
     *
     * @param endpointUrl OpenAI 兼容基址，如 http://host:8000/v1
     * @param input       用户输入
     * @return 模型输出
     */
    String complete(String endpointUrl, String input);
}
