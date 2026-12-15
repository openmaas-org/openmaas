/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.Size;

/** 设置外部头像 URL。 */
public record AvatarUrlRequest(@Size(max = 1024) String avatarUrl) {
}
