/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import java.util.Map;

/**
 * 组件配置在线编辑请求。
 *
 * @param env       环境变量（null 表示不改）
 * @param resources 资源预留（null 表示不改）
 * @param logLevel  日志级别（null 表示不改）
 */
public record ComponentConfigRequest(Map<String, String> env, Resources resources, String logLevel) {

    /**
     * 资源预留。
     *
     * @param cpu      CPU 核数
     * @param memory   内存 MiB
     * @param gpuCount GPU 数量
     */
    public record Resources(Double cpu, Long memory, Integer gpuCount) {
    }
}
