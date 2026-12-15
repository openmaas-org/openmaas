/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

/** 角色模型选择视图。 */
public record RoleModelView(
        Long participantId,
        String code,
        String name,
        String provider,
        Long modelProfileId,
        String modelProfileName,
        String systemPrompt,
        Integer maxReplyChars,
        Boolean allowTables,
        String roleSpec,
        String languagePolicy) {
}
