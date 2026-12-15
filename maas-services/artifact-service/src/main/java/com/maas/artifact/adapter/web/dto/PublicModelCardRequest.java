package com.maas.artifact.adapter.web.dto;

import jakarta.validation.constraints.NotBlank;

/** 公开 Model Card 保存请求。 */
public record PublicModelCardRequest(@NotBlank String publicModelCardJson) {
}
