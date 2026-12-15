package com.maas.artifact.app.dto;

import java.time.OffsetDateTime;

/** 公开卡版本视图。 */
public record PublicCardVersionView(Integer versionNo, String status, String actor,
                                    OffsetDateTime createdAt, String publicCardJson) {
}
