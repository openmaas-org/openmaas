package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 组件批量操作结果。
 *
 * @param componentId 组件 ID
 * @param success     是否成功
 * @param status      操作后状态
 * @param message     错误信息（失败时）
 */
@Schema(description = "组件批量操作结果")
public record ComponentBatchResult(String componentId, boolean success, String status, String message) {
}
