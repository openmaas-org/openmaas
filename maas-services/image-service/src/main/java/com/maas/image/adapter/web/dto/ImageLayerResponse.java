package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 镜像分层响应。
 *
 * @param seq        序号
 * @param digest     摘要
 * @param sizeBytes  大小
 * @param mediaType  媒体类型
 * @param createdBy  创建指令
 * @param emptyLayer 是否空层
 */
@Schema(description = "镜像分层")
public record ImageLayerResponse(Integer seq, String digest, Long sizeBytes, String mediaType,
                                 String createdBy, boolean emptyLayer) {
}
