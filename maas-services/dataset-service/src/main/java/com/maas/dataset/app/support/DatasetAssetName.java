/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.dataset.domain.vo.DatasetPurpose;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 逻辑数据资产命名规范。
 *
 * <p>格式：{visibility}-{role}-{content}-{language}。name 不含版本、日期、数量、状态。</p>
 */
public final class DatasetAssetName {

    private static final Pattern SLUG = Pattern.compile("^[a-z][a-z0-9]*(-[a-z0-9]+)*$");
    private static final Pattern VERSION_SUFFIX = Pattern.compile(".*-v\\d+$");
    private static final Pattern DATE_SUFFIX = Pattern.compile(".*-\\d{8}$");
    private static final Pattern LANGUAGE = Pattern.compile("^(multi|[a-z]{2,3})$");
    private static final Set<String> VISIBILITY = Set.of("public", "internal");
    private static final Map<DatasetPurpose, String> ROLES = Map.of(
            DatasetPurpose.SOURCE, "source",
            DatasetPurpose.CALIBRATION, "calibration",
            DatasetPurpose.GOLDEN, "golden",
            DatasetPurpose.FIDELITY, "fidelity",
            DatasetPurpose.REGRESSION, "regression",
            DatasetPurpose.SAFETY, "safety",
            DatasetPurpose.TRAINING, "training",
            DatasetPurpose.KNOWLEDGE, "knowledge",
            DatasetPurpose.TEST_FIXTURE, "test");

    private DatasetAssetName() {
    }

    /**
     * 校验资产 name。
     *
     * @param name    资产 slug
     * @param purpose 用途；为空时只做基础格式校验
     * @throws BizException 不符合规范
     */
    public static void validate(String name, DatasetPurpose purpose) {
        if (name == null || name.length() < 9 || name.length() > 96) {
            throw invalid("数据资产名称需为 9-96 字符");
        }
        if (!SLUG.matcher(name).matches()) {
            throw invalid("名称仅允许小写字母、数字和单个短横线");
        }
        if (VERSION_SUFFIX.matcher(name).matches()) {
            throw invalid("名称不能包含版本后缀，版本请使用 version 字段");
        }
        if (DATE_SUFFIX.matcher(name).matches()) {
            throw invalid("名称不能包含日期后缀");
        }
        String[] parts = name.split("-");
        if (parts.length < 4) {
            throw invalid("名称格式应为 {visibility}-{role}-{content}-{language}");
        }
        if (!VISIBILITY.contains(parts[0])) {
            throw invalid("名称前缀必须是 public 或 internal");
        }
        if (!LANGUAGE.matcher(parts[parts.length - 1]).matches()) {
            throw invalid("名称最后一段必须是语言代码或多语 multi");
        }
        if (purpose != null) {
            String expectedRole = ROLES.get(purpose);
            if (expectedRole == null || !expectedRole.equals(parts[1])) {
                throw invalid("名称用途段必须与 purpose=" + purpose.wire() + " 一致");
            }
        }
    }

    private static BizException invalid(String message) {
        return new BizException(ErrorCode.INVALID_PARAM, message);
    }
}
