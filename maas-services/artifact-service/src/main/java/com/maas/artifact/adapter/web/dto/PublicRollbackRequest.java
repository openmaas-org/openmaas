package com.maas.artifact.adapter.web.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 公开卡回滚请求。 */
public record PublicRollbackRequest(@NotNull @Min(1) Integer version) {
}
