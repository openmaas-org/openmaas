/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 存储路径归一化单测。 */
class StoragePathSupportTest {

    @Test
    void keepsDirectoryUri() {
        assertEquals("s3://bucket/a/v1/",
                StoragePathSupport.directoryBase("s3://bucket/a/v1/", ref -> false));
    }

    @Test
    void exactObjectUsesParentDirectory() {
        assertEquals("s3://bucket/a/v1/",
                StoragePathSupport.directoryBase("s3://bucket/a/v1/data.parquet", ref -> true));
    }

    @Test
    void prefixGetsTrailingSlash() {
        assertEquals("s3://bucket/a/v1/",
                StoragePathSupport.directoryBase("s3://bucket/a/v1", ref -> false));
    }

    @Test
    void blankReturnsNull() {
        assertNull(StoragePathSupport.directoryBase(" ", ref -> false));
    }
}
