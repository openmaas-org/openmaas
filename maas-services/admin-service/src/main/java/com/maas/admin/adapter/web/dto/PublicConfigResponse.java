/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

/**
 * 管理面公共访问配置响应。
 *
 * <p>只包含浏览器可达地址，不含任何密钥或内部服务地址。</p>
 *
 * @param instanceId          当前平台实例标识
 * @param gatewayBaseUrl      网关对外基础地址
 * @param apiBaseUrl          网关 API 基础地址
 * @param apiPath             同源 API 路径
 * @param fileServiceBaseUrl  文件服务基础地址（网关同源）
 * @param fileServicePath     同源文件服务路径
 * @param wsBaseUrl           WebSocket 基础地址
 * @param webhookBaseUrl      流水线 Webhook 基础地址
 */
public record PublicConfigResponse(
        String instanceId,
        String gatewayBaseUrl,
        String apiBaseUrl,
        String apiPath,
        String fileServiceBaseUrl,
        String fileServicePath,
        String wsBaseUrl,
        String webhookBaseUrl) {
}
