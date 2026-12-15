package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 镜像规约列表响应（不含 specJson 全文）。
 *
 * @param id          ID
 * @param name        名称
 * @param description 说明
 * @param baseImage   基础镜像
 * @param platforms   平台列表
 * @param vendor      厂商
 * @param accelerator 加速器
 * @param labelsJson  标签 JSON
 * @param specHash    规约规范化哈希
 * @param createdAt   创建时间
 * @param updatedAt   更新时间
 */
@Schema(description = "镜像规约列表项")
public record ImageSpecResponse(Long id, String name, String description, String baseImage,
                                List<String> platforms, String vendor, String accelerator, String labelsJson,
                                String specHash, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
}
