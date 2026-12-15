package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 本地仓库状态响应。
 *
 * @param available   是否可用
 * @param platforms   包含平台
 * @param publishedAt 发布时间
 */
@Schema(description = "本地仓库状态")
public record LocalStatusResponse(boolean available, List<String> platforms, OffsetDateTime publishedAt) {
}
