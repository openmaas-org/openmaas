package com.maas.compress.adapter.web.dto;

import jakarta.validation.constraints.Size;

/** 模板审核意见。 */
public record CompressionPlanTemplateReviewRequest(@Size(max = 500) String note) {
}
