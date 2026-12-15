/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** 更新语音偏好请求。 */
public record ChatPreferenceRequest(
        Boolean autoPlayVoiceSelf,
        Boolean autoPlayVoicePeer,
        Boolean autoReadTextSelf,
        Boolean autoReadTextPeer,
        Boolean allowDownload,
        @Size(max = 64) String ttsVoiceId,
        @DecimalMin("0.7") @DecimalMax("1.3") BigDecimal ttsSpeed,
        @Size(max = 16) String ttsLanguage,
        @Size(max = 16) String translateTarget,
        @Size(max = 16) String delegationStyle,
        @Size(max = 2000) String delegationPersona,
        @DecimalMin("20") @DecimalMax("500") java.math.BigDecimal delegationMaxChars,
        @Size(max = 16) String nativeLanguage,
        @Size(max = 16) String secondaryLanguage,
        @Size(max = 4000) String userPersona,
        Boolean autoTranslate) {
}
