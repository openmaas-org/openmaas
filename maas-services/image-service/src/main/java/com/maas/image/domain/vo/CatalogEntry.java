/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

/**
 * 基础镜像目录条目（catalog.yaml/lock.yaml）。
 *
 * @param name        名称（唯一）
 * @param sourceRef   源端引用
 * @param digest      摘要（lock 填充）
 * @param sizeBytes   大小（可空）
 * @param description 说明
 * @param category    分类
 * @param vendor      厂商
 * @param accelerator 加速器
 * @param framework   框架
 * @param platform    平台
 * @param recommended 是否推荐
 * @param license     许可
 */
public record CatalogEntry(String name, String sourceRef, String digest, Long sizeBytes, String description,
                           String category, String vendor, String accelerator, String framework,
                           String platform, boolean recommended, String license) {
}
