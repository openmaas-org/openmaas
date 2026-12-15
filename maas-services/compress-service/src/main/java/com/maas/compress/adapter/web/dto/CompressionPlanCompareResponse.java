package com.maas.compress.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/** 方案对比结果。 */
public record CompressionPlanCompareResponse(
        boolean comparable, String comparisonKey, JsonNode dimensions,
        List<String> reasons, List<Item> plans) {

    /** 单个对比项。 */
    public record Item(Long id, String name, String status, boolean reference,
                       Long durationMs, Integer stepCount, Boolean gatePassed,
                       Long artifactId, Long artifactSize, JsonNode metrics) {
    }
}
