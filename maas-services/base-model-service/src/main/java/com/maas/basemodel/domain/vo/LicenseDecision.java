/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.vo;

/**
 * 许可合规策略判定结果（机器建议，非法律结论）。
 *
 * <p>分层：domain。</p>
 */
public enum LicenseDecision {

    /** 明确允许（白名单命中）。 */
    ALLOW,
    /** 需人工复核（未知/自定义条款/未声明）。 */
    WARN,
    /** 明确拒绝（黑名单命中或 blockUnknown）。 */
    BLOCK
}
