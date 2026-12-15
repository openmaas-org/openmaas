package com.maas.compress.adapter.web.dto;

/** 方案预检问题；stepKey/edgeKey 用于画布定位。 */
public record CompressionPlanPreflightIssue(String code, String message, String severity,
                                            String stepKey, String edgeKey) {
}
