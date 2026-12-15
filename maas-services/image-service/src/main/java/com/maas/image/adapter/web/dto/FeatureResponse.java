package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 镜像特征响应。
 *
 * @param key    特征键
 * @param value  特征值
 * @param kind   类型
 * @param source 来源
 */
@Schema(description = "镜像特征")
public record FeatureResponse(String key, String value, String kind, String source) {
}
