/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.web.dto;

/**
 * 构建规约对比视图。
 *
 * @param previousId       上次成功任务 ID（可空）
 * @param previousSpecJson 上次成功规约（可空）
 * @param currentSpecJson  当前规约
 */
public record BuildSpecDiffResponse(Long previousId, String previousSpecJson, String currentSpecJson) {
}
