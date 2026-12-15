/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import com.maas.dataset.domain.entity.Dataset;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 数据集存储路径 slug：URL / Linux / Windows 绝对路径清洗。 */
class DatasetPathsTest {

    private static Dataset withRepo(String repo) {
        Dataset dataset = new Dataset();
        dataset.setName("fallback-name");
        dataset.setSourceRepoId(repo);
        return dataset;
    }

    @Test
    void plainRepoUnchanged() {
        assertEquals("XiaomiMiMo/MiMo-V2.6-RL-oss",
                DatasetPaths.slug(withRepo("XiaomiMiMo/MiMo-V2.6-RL-oss")));
    }

    @Test
    void httpUrlStrippedAndSanitized() {
        assertEquals("example.com/data/set",
                DatasetPaths.slug(withRepo("https://example.com/data/set?x=1")));
    }

    @Test
    void linuxAbsolutePath() {
        assertEquals("mnt/data-set", DatasetPaths.slug(withRepo("/mnt/data set")));
    }

    @Test
    void windowsDrivePath() {
        assertEquals("data/my-set", DatasetPaths.slug(withRepo("C:\\data\\my set")));
        assertEquals("data/other", DatasetPaths.slug(withRepo("D:/data/other")));
    }

    @Test
    void windowsUncPath() {
        assertEquals("server/share/dir", DatasetPaths.slug(withRepo("\\\\server\\share\\dir")));
    }

    @Test
    void sftpUrlSanitized() {
        assertEquals("user-host-2222/data",
                DatasetPaths.slug(withRepo("sftp://user@host:2222/data")));
    }

    @Test
    void fallsBackToNameWhenRepoBlank() {
        assertEquals("fallback-name", DatasetPaths.slug(withRepo("  ")));
    }
}
