/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.NotNull;

/** 创建真人会话请求。 */
public record HumanConversationRequest(@NotNull Long peerUserId) {
}
