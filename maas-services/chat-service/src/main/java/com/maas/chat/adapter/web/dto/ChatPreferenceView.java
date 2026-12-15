/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import java.math.BigDecimal;

/** 元境账号级语音偏好。 */
public record ChatPreferenceView(
        boolean autoPlayVoiceSelf,
        boolean autoPlayVoicePeer,
        boolean autoReadTextSelf,
        boolean autoReadTextPeer,
        boolean allowDownload,
        String ttsVoiceId,
        BigDecimal ttsSpeed,
        String ttsLanguage,
        String translateTarget,
        String delegationStyle,
        String delegationPersona,
        int delegationMaxChars,
        String nativeLanguage,
        String secondaryLanguage,
        String userPersona,
        boolean autoTranslate) {
}
