package com.maas.image.app.dto;

import java.time.OffsetDateTime;

/**
 * 规约关联统计（异步填充列表）。
 *
 * @param id                规约 ID
 * @param historyCount      历史版本数
 * @param buildCount        构建次数
 * @param latestBuildStatus 最近构建状态
 * @param latestBuildAt     最近构建时间
 * @param latestBuildId     最近构建 ID
 */
public record SpecStatsView(Long id, long historyCount, long buildCount, String latestBuildStatus,
                            OffsetDateTime latestBuildAt, Long latestBuildId) {
}
