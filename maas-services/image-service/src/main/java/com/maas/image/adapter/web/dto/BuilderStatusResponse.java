package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 构建器状态响应。
 *
 * @param nodeId   节点 ID
 * @param mode     连接方式（ws/http）
 * @param online   是否在线
 * @param lastSeen 最后心跳
 */
@Schema(description = "构建器状态")
public record BuilderStatusResponse(String nodeId, String mode, boolean online, OffsetDateTime lastSeen) {
}
