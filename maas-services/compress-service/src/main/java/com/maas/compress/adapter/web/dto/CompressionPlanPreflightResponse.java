package com.maas.compress.adapter.web.dto;

import java.util.List;

/** 方案预检结果。 */
public record CompressionPlanPreflightResponse(boolean valid,
                                               List<CompressionPlanPreflightIssue> issues) {
}
