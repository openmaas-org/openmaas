/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.converter;

import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.infrastructure.persistence.po.TrainingJobPO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 训练版本 split 持久化映射。 */
class TrainingJobConverterTest {

    @Test
    void splitFieldsRoundTrip() {
        TrainingJob job = new TrainingJob();
        job.setTrainSplit("train");
        job.setValidationSplit("val");
        job.setTestSplit("test");

        TrainingJobPO po = TrainingJobConverter.toPO(job);
        TrainingJob back = TrainingJobConverter.toDomain(po);

        assertEquals("train", back.getTrainSplit());
        assertEquals("val", back.getValidationSplit());
        assertEquals("test", back.getTestSplit());
    }
}
