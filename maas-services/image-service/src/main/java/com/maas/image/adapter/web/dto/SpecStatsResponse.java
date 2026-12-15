package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 规约关联统计响应（列表异步填充）。
 *
 * @param id                规约 ID
 * @param historyCount      历史版本数
 * @param buildCount        构建次数
 * @param latestBuildStatus 最近构建状态
 * @param latestBuildAt     最近构建时间
 * @param latestBuildId     最近构建 ID
 */
@Schema(description = "规约关联统计")
public record SpecStatsResponse(Long id, long historyCount, long buildCount, String latestBuildStatus,
                                OffsetDateTime latestBuildAt, Long latestBuildId) {
}
