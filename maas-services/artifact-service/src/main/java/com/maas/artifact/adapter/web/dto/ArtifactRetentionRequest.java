package com.maas.artifact.adapter.web.dto;

import java.time.OffsetDateTime;

/** 制品 legal hold / 保留期设置。 */
public record ArtifactRetentionRequest(boolean legalHold, String reason,
                                       OffsetDateTime retentionUntil) {
}
