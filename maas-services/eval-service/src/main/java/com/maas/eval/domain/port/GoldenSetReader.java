/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.port;

import com.maas.eval.domain.vo.EvalSample;

import java.util.List;

/**
 * 金标集读取端口。
 *
 * <p>分层：domain 定义端口，infrastructure 从 MinIO 读取 JSONL 实现。</p>
 */
public interface GoldenSetReader {

    /**
     * 读取金标集样本。
     *
     * @param storageUri s3://bucket/key（JSONL）
     * @return 样本列表
     */
    List<EvalSample> read(String storageUri);
}
