package com.maas.image.app.dto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 规约详情视图。
 *
 * @param id          ID
 * @param name        名称
 * @param description 说明
 * @param labelsJson  标签 JSON
 * @param specJson    规约全文
 * @param baseImage   基础镜像
 * @param platforms   平台列表
 * @param vendor      厂商
 * @param accelerator 加速器
 * @param specHash    规范化哈希
 * @param createdBy   创建人
 * @param updatedBy   更新人
 * @param createdAt   创建时间
 * @param updatedAt   更新时间
 */
public record SpecDetailView(Long id, String name, String description, String labelsJson, String specJson,
                             String baseImage, List<String> platforms, String vendor, String accelerator,
                             String specHash, Long createdBy, Long updatedBy,
                             OffsetDateTime createdAt, OffsetDateTime updatedAt) {
}
