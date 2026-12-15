/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import java.time.OffsetDateTime;
import java.util.List;

/** 消息视图。 */
public record MessageView(
        Long id,
        Long seq,
        Long senderParticipantId,
        String role,
        String content,
        String status,
        String model,
        Boolean success,
        String errorMessage,
        OffsetDateTime createdAt,
        List<AttachmentView> attachments,
        Long imageTaskId,
        String imageStatus,
        Integer imageProgress,
        String deliveryStatus,
        String generatedBy,
        Long approvedBy,
        Long delegationId,
        String approvalMode,
        OffsetDateTime draftExpiresAt,
        String language,
        java.util.List<MessageTranslationView> translations) {
}
