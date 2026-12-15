/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.app.dto;

/**
 * 金标集注册命令。
 *
 * @param code       编码
 * @param name       名称
 * @param taskType   任务类型
 * @param version    版本，默认 1
 * @param rowCount   样本数，可空
 * @param datasetId  平台数据集 ID，可空
 * @param storageUri JSONL 的 s3 地址
 * @param checksum   校验和，可空
 */
public record EvalSetCreateCmd(String code, String name, String taskType, Integer version,
                               Integer rowCount, Long datasetId, String storageUri, String checksum) {
}
