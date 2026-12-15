/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.Size;

/** 图像提示词建议请求。 */
public record ImagePromptRequest(@Size(max = 500) String hint) {
}
