package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 产物事件（构建/扫描合流）。
 *
 * @param source    来源（build/scan）
 * @param event     事件名/状态
 * @param fromState 原状态（构建）
 * @param toState   目标状态（构建）
 * @param operator  操作人（构建）
 * @param detail    明细
 * @param at        时间
 */
@Schema(description = "产物事件")
public record ArtifactEventResponse(String source, String event, String fromState, String toState,
                                    String operator, String detail, OffsetDateTime at) {
}
