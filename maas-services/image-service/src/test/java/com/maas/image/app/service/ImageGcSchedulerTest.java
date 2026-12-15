/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.vo.ImageArtifactView;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M2-d GC：每仓库保留最近 N 版的保护集合计算。 */
class ImageGcSchedulerTest {

    private static ImageArtifactView view(long id, String repo, int dayOffset) {
        return new ImageArtifactView(id, null, repo, "sha256:x", 1L,
                OffsetDateTime.now().plusDays(dayOffset), false, false, 0, 0, 0, 0, 0, "t" + id);
    }

    @Test
    void keepsNewestNPerRepository() {
        var all = List.of(
                view(1, "r1", 5), view(2, "r1", 3), view(3, "r1", 1),
                view(4, "r2", 9), view(5, "r2", 6), view(6, "r2", 1));
        var protect = ImageGcScheduler.computeProtected(all, 2);
        assertTrue(protect.contains(1L) && protect.contains(2L), "r1 最新两版受保护");
        assertFalse(protect.contains(3L), "r1 最旧版可回收");
        assertTrue(protect.contains(4L) && protect.contains(5L), "r2 最新两版受保护");
        assertFalse(protect.contains(6L), "r2 最旧版可回收");
    }

    @Test
    void zeroKeepsNothing() {
        assertTrue(ImageGcScheduler.computeProtected(List.of(view(1, "r", 1)), 0).isEmpty());
    }
}
