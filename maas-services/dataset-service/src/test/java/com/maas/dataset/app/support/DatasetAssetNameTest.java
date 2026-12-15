/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import com.maas.common.core.exception.BizException;
import com.maas.dataset.domain.vo.DatasetPurpose;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 数据资产命名规范测试。 */
class DatasetAssetNameTest {

    @Test
    void acceptsCanonicalNames() {
        assertDoesNotThrow(() -> DatasetAssetName.validate(
                "public-golden-mmlu-en", DatasetPurpose.GOLDEN));
        assertDoesNotThrow(() -> DatasetAssetName.validate(
                "internal-training-sft-finance-zh", DatasetPurpose.TRAINING));
        assertDoesNotThrow(() -> DatasetAssetName.validate(
                "public-source-wikipedia-multi", DatasetPurpose.SOURCE));
    }

    @Test
    void rejectsVersionAndDateSuffix() {
        assertThrows(BizException.class, () -> DatasetAssetName.validate(
                "public-golden-mmlu-en-v1", DatasetPurpose.GOLDEN));
        assertThrows(BizException.class, () -> DatasetAssetName.validate(
                "public-golden-mmlu-en-20261106", DatasetPurpose.GOLDEN));
    }

    @Test
    void rejectsRolePurposeMismatch() {
        assertThrows(BizException.class, () -> DatasetAssetName.validate(
                "public-golden-mmlu-en", DatasetPurpose.CALIBRATION));
    }

    @Test
    void rejectsLegacyRepoStyleName() {
        assertThrows(BizException.class, () -> DatasetAssetName.validate(
                "cais/mmlu", DatasetPurpose.SOURCE));
    }
}
