/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import java.time.OffsetDateTime;

/** external LLM 数据出境策略。 */
public record LlmPolicyView(
        boolean externalEnabled,
        OffsetDateTime egressAckedAt,
        Long ackedBy) {
}
