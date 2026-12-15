/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

/**
 * 镜像分层。
 *
 * @param id         主键
 * @param profileId  档案 ID
 * @param seq        序号
 * @param digest     层摘要
 * @param sizeBytes  压缩大小
 * @param mediaType  媒体类型
 * @param createdBy  创建指令
 * @param emptyLayer 是否空层
 */
public record ImageLayer(Long id, Long profileId, Integer seq, String digest, Long sizeBytes,
                         String mediaType, String createdBy, boolean emptyLayer) {
}
