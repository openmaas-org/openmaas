package com.maas.artifact.adapter.web.dto;

import java.time.OffsetDateTime;

/** 公开卡版本响应。 */
public record PublicCardVersionResponse(Integer versionNo, String status, String actor,
                                        OffsetDateTime createdAt, String publicCardJson) {
}
