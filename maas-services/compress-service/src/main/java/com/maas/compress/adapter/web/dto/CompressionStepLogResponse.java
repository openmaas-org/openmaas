package com.maas.compress.adapter.web.dto;

import java.time.OffsetDateTime;

/** 步骤日志。 */
public record CompressionStepLogResponse(Long id, Long seq, String level, String message,
                                         OffsetDateTime createdAt) {
}
