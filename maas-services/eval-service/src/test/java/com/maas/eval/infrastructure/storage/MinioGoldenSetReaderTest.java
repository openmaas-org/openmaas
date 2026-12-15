/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.minio.MinioTemplate;
import com.maas.eval.domain.vo.EvalSample;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 金标集 reader：旧单文件与 manifest 多文件。 */
class MinioGoldenSetReaderTest {

    private final MinioTemplate minioTemplate = mock(MinioTemplate.class);
    private final MinioGoldenSetReader reader = new MinioGoldenSetReader(minioTemplate, new ObjectMapper());

    @Test
    void readsLegacySingleFile() throws Exception {
        when(minioTemplate.getObject("b", "golden.jsonl")).thenReturn(stream(
                "{\"input\":\"1+1\",\"expected\":\"2\"}\n"));

        List<EvalSample> samples = reader.read("s3://b/golden.jsonl");

        assertEquals(1, samples.size());
        assertEquals("2", samples.get(0).expected());
    }

    @Test
    void readsManifestEntrypoint() throws Exception {
        when(minioTemplate.getObject("b", "v1/manifest.json")).thenReturn(stream(
                "{\"entrypoint\":\"data/cases.jsonl\"}"));
        when(minioTemplate.getObject("b", "v1/data/cases.jsonl")).thenReturn(stream(
                "{\"input\":\"a\",\"expected\":\"A\"}\n{\"input\":\"b\",\"expected\":\"B\"}\n"));

        List<EvalSample> samples = reader.read("s3://b/v1/");

        assertEquals(2, samples.size());
        assertEquals("A", samples.get(0).expected());
    }

    @Test
    void readsManifestFileList() throws Exception {
        when(minioTemplate.getObject("b", "v1/manifest.json")).thenReturn(stream(
                "{\"files\":[{\"path\":\"data/a.jsonl\"},{\"path\":\"data/b.jsonl\"}]}"));
        when(minioTemplate.getObject("b", "v1/data/a.jsonl")).thenReturn(stream(
                "{\"input\":\"a\",\"expected\":\"A\"}\n"));
        when(minioTemplate.getObject("b", "v1/data/b.jsonl")).thenReturn(stream(
                "{\"input\":\"b\",\"expected\":\"B\"}\n"));

        List<EvalSample> samples = reader.read("s3://b/v1/");

        assertEquals(2, samples.size());
    }

    @Test
    void readsVerifiedManifest() throws Exception {
        when(minioTemplate.getObject("b", "v1/manifest.json")).thenReturn(stream(
                "{\"manifestChecksumAlgorithm\":\"sha256-files-v1\","
                + "\"manifestChecksum\":\"7ef66ab3f3829b860a2e746721682744142f41e29a6d6ca3d283cf679c5383d2\","
                + "\"files\":[{\"path\":\"data/a.jsonl\",\"size\":1,\"sha256\":\"x\",\"rowCount\":1}]}"));
        when(minioTemplate.getObject("b", "v1/data/a.jsonl")).thenReturn(stream(
                "{\"input\":\"a\",\"expected\":\"A\"}\n"));
        io.minio.StatObjectResponse stat = mock(io.minio.StatObjectResponse.class);
        when(stat.size()).thenReturn(1L);
        when(minioTemplate.stat("b", "v1/data/a.jsonl")).thenReturn(stat);

        List<EvalSample> samples = reader.read("s3://b/v1/");

        assertEquals(1, samples.size());
    }

    @Test
    void rejectsManifestChecksumMismatch() throws Exception {
        when(minioTemplate.getObject("b", "v1/manifest.json")).thenReturn(stream(
                "{\"manifestChecksumAlgorithm\":\"sha256-files-v1\",\"manifestChecksum\":\"bad\","
                + "\"files\":[{\"path\":\"data/a.jsonl\",\"size\":1,\"sha256\":\"x\",\"rowCount\":1}],"
                + "\"entrypoint\":\"data/a.jsonl\"}"));

        assertThrows(IllegalStateException.class, () -> reader.read("s3://b/v1/"));
    }

    @Test
    void rejectsManifestRowCountMismatch() throws Exception {
        when(minioTemplate.getObject("b", "v1/manifest.json")).thenReturn(stream(
                "{\"files\":[{\"path\":\"data/a.jsonl\",\"size\":1,\"rowCount\":2}],"
                + "\"entrypoint\":\"data/a.jsonl\"}"));
        when(minioTemplate.getObject("b", "v1/data/a.jsonl")).thenReturn(stream(
                "{\"input\":\"a\",\"expected\":\"A\"}\n"));
        io.minio.StatObjectResponse stat = mock(io.minio.StatObjectResponse.class);
        when(stat.size()).thenReturn(1L);
        when(minioTemplate.stat("b", "v1/data/a.jsonl")).thenReturn(stat);

        assertThrows(IllegalStateException.class, () -> reader.read("s3://b/v1/"));
    }

    @Test
    void failsWhenManifestMissingEntrypoint() throws Exception {
        when(minioTemplate.getObject("b", "v1/manifest.json")).thenReturn(stream("{}"));

        assertThrows(IllegalStateException.class, () -> reader.read("s3://b/v1/"));
    }

    private static ByteArrayInputStream stream(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }
}
