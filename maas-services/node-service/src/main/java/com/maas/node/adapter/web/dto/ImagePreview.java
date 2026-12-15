package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 镜像预览。
 *
 * @param image      镜像引用
 * @param digest     manifest 摘要
 * @param platforms  包含平台
 * @param reachable  registry 是否可达
 */
@Schema(description = "镜像预览")
public record ImagePreview(String image, String digest, List<String> platforms, boolean reachable) {
}
