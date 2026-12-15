/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.DatasetPurpose;
import com.maas.dataset.domain.vo.DatasetReleaseStatus;
import com.maas.dataset.domain.vo.DatasetStatus;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 训练版本 split 解析：manifest 驱动，文件命名遵循 data/{split}/。 */
class DatasetTrainingSplitControllerTest {

    @Test
    void resolvesSplitFromManifest() throws Exception {
        DatasetRepository repository = mock(DatasetRepository.class);
        MinioTemplate minio = mock(MinioTemplate.class);
        Dataset dataset = new Dataset();
        dataset.setId(9L);
        dataset.setPurpose(DatasetPurpose.TRAINING);
        dataset.setStatus(DatasetStatus.AVAILABLE);
        dataset.setReleaseStatus(DatasetReleaseStatus.RELEASED);
        dataset.setStorageUri("s3://maas-datasets/datasets/tenant-0/demo/v1/");
        String manifest = """
                {"manifestChecksum":"abc","splits":{"train":{"rowCount":2,
                "files":[{"path":"data/train/a.jsonl","size":1,"rowCount":1},
                         {"path":"data/train/b.jsonl","size":1,"rowCount":1}]}}}
                """;
        when(repository.findById(9L)).thenReturn(Optional.of(dataset));
        when(minio.getObject("maas-datasets", "datasets/tenant-0/demo/v1/manifest.json"))
                .thenReturn(new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)));
        io.minio.StatObjectResponse stat = mock(io.minio.StatObjectResponse.class);
        when(stat.size()).thenReturn(1L);
        when(minio.stat(anyString(), anyString())).thenReturn(stat);

        Map<String, Object> data = new DatasetTrainingSplitController(
                repository, minio, new ObjectMapper()).split(9L, "train").data();

        assertEquals("s3://maas-datasets/datasets/tenant-0/demo/v1/data/train/", data.get("uri"));
        assertEquals(2L, data.get("rowCount"));
        assertEquals("abc", data.get("checksum"));
        assertEquals("legacy", data.get("integrity"));
        assertEquals(2, ((java.util.List<?>) data.get("files")).size());
    }

    @Test
    void acceptsVerifiedManifestChecksum() throws Exception {
        DatasetRepository repository = mock(DatasetRepository.class);
        MinioTemplate minio = mock(MinioTemplate.class);
        Dataset dataset = trainingDataset();
        when(repository.findById(9L)).thenReturn(Optional.of(dataset));
        String manifest = """
                {"manifestChecksumAlgorithm":"sha256-files-v1",
                 "manifestChecksum":"17e1a962e1726eeeb1b9c91cc5b5b65a8827e9f3862d2f2b5ccfe8d6ee2dbbc3",
                 "files":[{"path":"data/train/a.jsonl","size":1,"sha256":"x","rowCount":1}],
                 "splits":{"train":{"rowCount":1,
                 "files":[{"path":"data/train/a.jsonl","size":1,"sha256":"x","rowCount":1}]}}}
                """;
        when(minio.getObject("maas-datasets", "datasets/tenant-0/demo/v1/manifest.json"))
                .thenReturn(new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)));
        io.minio.StatObjectResponse stat = mock(io.minio.StatObjectResponse.class);
        when(stat.size()).thenReturn(1L);
        when(minio.stat(anyString(), anyString())).thenReturn(stat);

        Map<String, Object> data = new DatasetTrainingSplitController(
                repository, minio, new ObjectMapper()).split(9L, "train").data();
        assertEquals("verified", data.get("integrity"));
    }

    @Test
    void summaryReturnsSplitsAndRecipe() throws Exception {
        DatasetRepository repository = mock(DatasetRepository.class);
        MinioTemplate minio = mock(MinioTemplate.class);
        Dataset dataset = trainingDataset();
        dataset.setProvenanceJson("{\"derivedFromDatasetId\":\"1\",\"derivedFromVersion\":2,"
                + "\"ops\":\"[{\\\"type\\\":\\\"copy-splits\\\","
                + "\\\"subsets\\\":{\\\"train\\\":\\\"100\\\"}}]\"}");
        when(repository.findById(9L)).thenReturn(Optional.of(dataset));
        String manifest = """
                {"leakage":{"rowCount":1,"samples":[]},"splits":{
                  "train":{"rowCount":1,"files":[{"path":"data/train/a.jsonl","size":1,"sha256":"same","rowCount":1}]},
                  "val":{"rowCount":1,"files":[{"path":"data/val/a.jsonl","size":1,"sha256":"same","rowCount":1}]}
                }}
                """;
        when(minio.getObject("maas-datasets", "datasets/tenant-0/demo/v1/manifest.json"))
                .thenReturn(new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)));
        io.minio.StatObjectResponse stat = mock(io.minio.StatObjectResponse.class);
        when(stat.size()).thenReturn(1L);
        when(minio.stat(anyString(), anyString())).thenReturn(stat);

        Map<String, Object> data = new DatasetTrainingSplitController(
                repository, minio, new ObjectMapper()).summary(9L).data();
        assertEquals("legacy", data.get("integrity"));
        assertEquals(2, ((Map<?, ?>) data.get("splits")).size());
        assertEquals(1, ((java.util.List<?>) data.get("leakage")).size());
        assertEquals(1, ((com.fasterxml.jackson.databind.JsonNode) data.get("rowLeakage")).path("rowCount").asInt());
        Map<?, ?> recipe = (Map<?, ?>) data.get("recipe");
        assertEquals("1", recipe.get("sourceDatasetId"));
        assertEquals("100", ((com.fasterxml.jackson.databind.JsonNode) recipe.get("subsetIds"))
                .path("train").asText());
    }

    @Test
    void rejectsManifestChecksumMismatch() throws Exception {
        DatasetRepository repository = mock(DatasetRepository.class);
        MinioTemplate minio = mock(MinioTemplate.class);
        Dataset dataset = trainingDataset();
        when(repository.findById(9L)).thenReturn(Optional.of(dataset));
        String manifest = """
                {"manifestChecksumAlgorithm":"sha256-files-v1","manifestChecksum":"bad",
                 "files":[{"path":"data/train/a.jsonl","size":1,"rowCount":1}],
                 "splits":{"train":{"rowCount":1,
                 "files":[{"path":"data/train/a.jsonl","size":1,"rowCount":1}]}}}
                """;
        when(minio.getObject("maas-datasets", "datasets/tenant-0/demo/v1/manifest.json"))
                .thenReturn(new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)));

        DatasetTrainingSplitController controller = new DatasetTrainingSplitController(
                repository, minio, new ObjectMapper());
        assertThrows(BizException.class, () -> controller.split(9L, "train"));
    }

    @Test
    void rejectsSplitRowCountMismatch() throws Exception {
        DatasetRepository repository = mock(DatasetRepository.class);
        MinioTemplate minio = mock(MinioTemplate.class);
        Dataset dataset = trainingDataset();
        when(repository.findById(9L)).thenReturn(Optional.of(dataset));
        String manifest = """
                {"splits":{"train":{"rowCount":9,
                 "files":[{"path":"data/train/a.jsonl","size":1,"rowCount":1}]}}}
                """;
        when(minio.getObject("maas-datasets", "datasets/tenant-0/demo/v1/manifest.json"))
                .thenReturn(new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)));
        io.minio.StatObjectResponse stat = mock(io.minio.StatObjectResponse.class);
        when(stat.size()).thenReturn(1L);
        when(minio.stat(anyString(), anyString())).thenReturn(stat);

        DatasetTrainingSplitController controller = new DatasetTrainingSplitController(
                repository, minio, new ObjectMapper());
        assertThrows(BizException.class, () -> controller.split(9L, "train"));
    }

    private static Dataset trainingDataset() {
        Dataset dataset = new Dataset();
        dataset.setId(9L);
        dataset.setPurpose(DatasetPurpose.TRAINING);
        dataset.setStatus(DatasetStatus.AVAILABLE);
        dataset.setReleaseStatus(DatasetReleaseStatus.RELEASED);
        dataset.setStorageUri("s3://maas-datasets/datasets/tenant-0/demo/v1/");
        return dataset;
    }
}
