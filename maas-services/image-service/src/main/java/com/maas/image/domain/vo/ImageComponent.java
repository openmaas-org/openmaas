/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

/**
 * 镜像构件（软件包）。
 *
 * @param id        主键
 * @param profileId 档案 ID
 * @param name      名称
 * @param version   版本
 * @param type      类型（library/application/os）
 * @param license   许可
 * @param purl      包标识
 * @param source    来源（os/pypi/npm/...）
 * @param ecosystem 生态（deb/apk/rpm/python/node/java/go/other）
 * @param category  分类（os/language/application）
 */
public record ImageComponent(Long id, Long profileId, String name, String version, String type,
                             String license, String purl, String source, String ecosystem, String category) {
}
