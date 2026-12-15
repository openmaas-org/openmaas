/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.support;

import java.math.BigDecimal;

/** 内置角色卡定义。 */
public record RoleCard(
        String code,
        String name,
        String systemPrompt,
        String greeting,
        String voiceId,
        String nativeLanguage,
        String secondaryLanguage,
        String secondaryVoiceId,
        BigDecimal speechSpeed,
        int maxReplyChars,
        boolean allowTables) {
}
