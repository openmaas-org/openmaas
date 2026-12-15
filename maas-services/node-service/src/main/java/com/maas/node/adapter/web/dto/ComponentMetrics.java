package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 组件实时指标。
 *
 * @param cpuPercent     CPU 使用率（%）
 * @param memUsedBytes   内存使用（字节）
 * @param memLimitBytes  内存上限（字节，0 表示未限制）
 * @param memPercent     内存使用率（%）
 */
@Schema(description = "组件实时指标")
public record ComponentMetrics(double cpuPercent, long memUsedBytes, long memLimitBytes, double memPercent) {
}
