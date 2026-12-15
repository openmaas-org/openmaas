package com.maas.artifact.app.dto;

import java.time.OffsetDateTime;

/** 公开 Model Card 与发布状态。 */
public record PublicModelCardView(String publicCardJson, String publicationStatus,
                                  String publicationTarget, String submittedBy,
                                  OffsetDateTime submittedAt, String reviewedBy,
                                  OffsetDateTime reviewedAt, String reviewNote,
                                  Integer version, OffsetDateTime publishedAt) {
}
