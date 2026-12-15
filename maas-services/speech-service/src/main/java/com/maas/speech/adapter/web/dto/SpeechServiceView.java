/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.adapter.web.dto;

import java.util.List;

/** 供服务目录聚合的 Speech 公开元数据；不含引擎/桶/endpoint。 */
public record SpeechServiceView(
        String serviceId,
        String revisionId,
        String displayName,
        String description,
        String mode,
        String status,
        List<String> voices,
        Integer maxChars,
        Integer maxAudioSeconds,
        String language,
        String group,
        Integer order,
        Boolean commercialUse) {
}
