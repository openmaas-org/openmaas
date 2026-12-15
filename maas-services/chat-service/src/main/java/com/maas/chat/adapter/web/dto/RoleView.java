/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

/** 内置机器人角色卡视图。 */
public record RoleView(
        Long participantId,
        String code,
        String name,
        String avatarUrl,
        String greeting) {
}
