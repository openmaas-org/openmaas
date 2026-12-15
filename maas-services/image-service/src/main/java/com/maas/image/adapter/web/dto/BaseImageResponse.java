package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 基础镜像响应。
 *
 * @param id                 主键
 * @param name               名称
 * @param digest             摘要
 * @param repository         仓库
 * @param tag                标签
 * @param sourceRef          源端全路径
 * @param localRef           本地仓库全路径
 * @param sizeBytes          大小
 * @param description        说明
 * @param labelsJson         标签 JSON
 * @param source             来源
 * @param license            许可
 * @param lastUpdated        上游更新时间
 * @param platformsJson      平台 JSON
 * @param vendor             厂商
 * @param accelerator        加速器
 * @param status             状态
 * @param category           分类
 * @param framework          框架
 * @param platform           平台
 * @param recommended        是否推荐
 * @param pullStatus         拉取状态
 * @param progressDoneBytes  已拉取字节
 * @param progressTotalBytes 总字节
 * @param catalogVersion     目录版本
 * @param lockedDigest       锁定摘要
 * @param publishedAt        发布时间
 * @param localAvailable     本地仓库是否可用
 * @param localPlatforms     本地包含平台
 * @param scannedAt          扫描时间
 * @param createdAt          注册时间
 * @param updatedAt          更新时间
 */
@Schema(description = "基础镜像")
public record BaseImageResponse(Long id, String name, String digest, String repository, String tag,
                                String sourceRef, String localRef, Long sizeBytes, String description,
                                String labelsJson, String source, String license, String lastUpdated,
                                String platformsJson, String vendor, String accelerator, String status,
                                String category, String framework, String platform, boolean recommended,
                                String pullStatus, Long progressDoneBytes, Long progressTotalBytes,
                                String catalogVersion, String lockedDigest, OffsetDateTime publishedAt,
                                boolean localAvailable, java.util.List<String> localPlatforms,
                                OffsetDateTime scannedAt, OffsetDateTime createdAt, OffsetDateTime updatedAt,
                                String contentScanStatus, OffsetDateTime contentScanAt,
                                String contentScanResult, long componentCount, String contentScanError,
                                Long contentScanTaskId, OffsetDateTime contentScanStartedAt, boolean artifact) {
}
