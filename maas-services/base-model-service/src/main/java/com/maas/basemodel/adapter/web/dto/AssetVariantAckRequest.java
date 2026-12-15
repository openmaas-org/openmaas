/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

/**
 * 变体合规人工确认请求。
 *
 * @param approved 是否放行（true=ready/allow，false=blocked/block）；缺省 true
 * @param note     备注（放行/拒绝理由）
 */
public record AssetVariantAckRequest(Boolean approved, String note) {
}
