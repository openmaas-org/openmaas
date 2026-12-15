/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import java.time.OffsetDateTime;

/** 会话视图。 */
public record ConversationView(
        Long id,
        String kind,
        String title,
        Long botParticipantId,
        String botCode,
        String botName,
        String avatarUrl,
        String botAvatarUrl,
        String peerAvatarUrl,
        String viewerAvatarUrl,
        Long peerParticipantId,
        String peerName,
        Long viewerUserId,
        Long viewerParticipantId,
        boolean peerOnline,
        int unreadCount,
        Long lastMessageSeq,
        Long lastReadSeq,
        Long peerLastReadSeq,
        Long voicePlayedSeq,
        Long peerVoicePlayedSeq,
        OffsetDateTime lastMessageAt,
        Integer msgCount,
        Long lastEventSeq,
        boolean autoTranslate,
        boolean autoSpeak,
        OffsetDateTime createdAt) {
}
