/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** MinioTemplate 分片边界单测。 */
class MinioTemplateTest {

    @Test
    void normalRange() {
        assertArrayEquals(new long[]{0, 100}, MinioTemplate.chunkBounds(0, 100, 1000));
    }

    @Test
    void rangeNearEnd() {
        assertArrayEquals(new long[]{950, 50}, MinioTemplate.chunkBounds(950, 100, 1000));
    }

    @Test
    void offsetBeyondSize() {
        assertArrayEquals(new long[]{1000, 0}, MinioTemplate.chunkBounds(2000, 100, 1000));
    }

    @Test
    void lengthCappedToMaxChunk() {
        long total = 10L * 1024 * 1024;
        assertArrayEquals(new long[]{0, MinioTemplate.MAX_CHUNK_BYTES},
                MinioTemplate.chunkBounds(0, 5L * 1024 * 1024, total));
    }

    @Test
    void negativeOffsetClamped() {
        assertArrayEquals(new long[]{0, 100}, MinioTemplate.chunkBounds(-5, 100, 1000));
    }

    @Test
    void presignPublicUsesRequestEndpointAndInternalUsesServiceEndpoint() {
        MinioProperties properties = new MinioProperties();
        properties.setEndpoint("http://minio:9000");
        properties.setAccessKey("minioadmin");
        properties.setSecretKey("minioadmin");
        properties.setRegion("us-east-1");
        MinioTemplate template = new MinioTemplate(properties);

        String publicUrl = template.presignGetPublic(
                "bucket", "dir/a.txt", 60, "http://192.0.2.10:19000");
        assertTrue(publicUrl.startsWith("http://192.0.2.10:19000/bucket/dir/a.txt"));

        String internalUrl = template.presignGetInternal("bucket", "dir/a.txt", 60);
        assertTrue(internalUrl.startsWith("http://minio:9000/bucket/dir/a.txt"));
    }
}
