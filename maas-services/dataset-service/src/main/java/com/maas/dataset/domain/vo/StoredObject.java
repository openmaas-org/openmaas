/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/**
 * 已存储对象的描述（领域值对象）。
 *
 * @param uri      对象地址，形如 s3://bucket/key
 * @param checksum 内容 sha256
 * @param size     字节数
 */
public record StoredObject(String uri, String checksum, long size) {
}
