/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 创建图片卡片请求。 */
public record ImageCreateRequest(
        @NotBlank @Size(max = 4000) String prompt,
        @Size(max = 1000) String negativePrompt) {
}
