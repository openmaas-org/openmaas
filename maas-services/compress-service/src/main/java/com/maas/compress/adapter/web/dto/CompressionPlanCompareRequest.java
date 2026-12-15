package com.maas.compress.adapter.web.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 方案对比请求。 */
public record CompressionPlanCompareRequest(
        @NotEmpty @Size(min = 2, max = 5) List<Long> planIds) {
}
