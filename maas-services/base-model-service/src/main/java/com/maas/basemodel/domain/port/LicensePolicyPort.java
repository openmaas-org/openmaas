/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.port;

import com.maas.basemodel.domain.vo.LicenseDecision;

/**
 * 许可合规策略端口（入站）。
 *
 * <p>分层：domain 定义，infrastructure 提供基于配置的实现，app 只依赖本接口。</p>
 */
public interface LicensePolicyPort {

    /**
     * 按许可匹配类型判定处置结果。
     *
     * @param matchType 规范化许可类型（apache/mit/cc-by-nc/llama-community/custom/unknown/null）
     * @return 判定结果
     */
    LicenseDecision evaluate(String matchType);
}
