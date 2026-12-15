package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 注册基础镜像请求。
 *
 * @param sourceRef   上游引用（必填）
 * @param name        名称（可空，默认取 sourceRef）
 * @param description 说明
 * @param labelsJson  标签 JSON
 * @param vendor      厂商
 * @param accelerator 加速器
 * @param category    分类
 * @param framework   框架
 * @param platform    平台
 * @param recommended 是否推荐
 * @param digest      摘要（可空，自动解析）
 */
@Schema(description = "注册基础镜像")
public record RegisterBaseImageRequest(String sourceRef, String name, String description, String labelsJson,
                                       String vendor, String accelerator, String category, String framework,
                                       String platform, Boolean recommended, String digest) {
}
