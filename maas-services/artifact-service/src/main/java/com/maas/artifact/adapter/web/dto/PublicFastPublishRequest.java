package com.maas.artifact.adapter.web.dto;

import jakarta.validation.constraints.NotBlank;

/** 快速公开发布请求。 */
public record PublicFastPublishRequest(@NotBlank String publicModelCardJson,
                                       @NotBlank String target,
                                       boolean attestation) {
}
