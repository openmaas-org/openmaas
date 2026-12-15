/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

/** 附件视图。 */
public record AttachmentView(
        Long id,
        String kind,
        Integer segmentIndex,
        String contentType,
        Long bytes,
        boolean hasThumbnail) {
}
