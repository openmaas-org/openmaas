package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 镜像构件响应。
 *
 * @param name    名称
 * @param version 版本
 * @param type    类型
 * @param license 许可
 * @param purl    包标识
 * @param source  来源
 * @param ecosystem 生态
 * @param category  分类
 */
@Schema(description = "镜像构件")
public record ImageComponentResponse(String name, String version, String type, String license,
                                     String purl, String source, String ecosystem, String category) {
}
