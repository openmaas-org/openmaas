package com.maas.image.app.dto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 规约列表项（列表页，不含 specJson 全文）。
 *
 * @param id          ID
 * @param name        名称
 * @param description 说明
 * @param labelsJson  标签 JSON
 * @param baseImage   基础镜像（取自 spec）
 * @param platforms   平台列表
 * @param vendor      厂商
 * @param accelerator 加速器
 * @param specHash    规约规范化哈希
 * @param createdAt   创建时间
 * @param updatedAt   更新时间
 */
public record SpecListItem(Long id, String name, String description, String labelsJson, String baseImage,
                           List<String> platforms, String vendor, String accelerator, String specHash,
                           OffsetDateTime createdAt, OffsetDateTime updatedAt) {
}
