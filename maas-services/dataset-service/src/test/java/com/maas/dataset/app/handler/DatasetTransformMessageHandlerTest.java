/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 派生数据集版本：以输出前缀为准，避免复用源版本 +1 冲突。 */
class DatasetTransformMessageHandlerTest {

    @Test
    void recognizesTrainingOps() {
        ObjectMapper mapper = new ObjectMapper();
        org.junit.jupiter.api.Assertions.assertTrue(
                DatasetTransformMessageHandler.isTrainingOps("[{\"type\":\"split\"}]", mapper));
        org.junit.jupiter.api.Assertions.assertTrue(
                DatasetTransformMessageHandler.isTrainingOps("[{\"type\":\"copy-splits\"}]", mapper));
        org.junit.jupiter.api.Assertions.assertTrue(
                DatasetTransformMessageHandler.isTrainingOps("[{\"type\":\"copy-files\"}]", mapper));
        org.junit.jupiter.api.Assertions.assertFalse(
                DatasetTransformMessageHandler.isTrainingOps("[{\"type\":\"normalize\"}]", mapper));
    }

    @Test
    void parsesSubsetMaterializedUris() {
        String ops = "[{\"type\":\"copy-splits\",\"directories\":{\"train\":\"train\"},"
                + "\"subsets\":{\"train\":\"101\",\"test\":\"102\"}}]";
        Map<Long, String> uris = DatasetTransformMessageHandler.subsetMaterializedUris(
                ops, "s3://maas-datasets/datasets/tenant-0/demo/v3/", new ObjectMapper());
        assertEquals("s3://maas-datasets/datasets/tenant-0/demo/v3/data/train/", uris.get(101L));
        assertEquals("s3://maas-datasets/datasets/tenant-0/demo/v3/data/test/", uris.get(102L));
    }

    @Test
    void parsesVersionFromOutputPrefix() {
        assertEquals(3, DatasetTransformMessageHandler.versionFromOutput(
                "s3://maas-datasets/datasets/tenant-0/demo/v3/", 1));
        assertEquals(5, DatasetTransformMessageHandler.versionFromOutput(
                "s3://bucket/a/v5", 3));
        assertEquals(2, DatasetTransformMessageHandler.versionFromOutput(null, 1));
    }
}
