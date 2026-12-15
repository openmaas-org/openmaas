/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.vo.BaseImage;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 入门集预拉：仅拉未本地化的推荐镜像。 */
class BaseImageStarterPrefetcherTest {

    private BaseImage img(long id, boolean rec, String localRef, String pullStatus) {
        return new BaseImage(id, "n" + id, "sha256:d", "maas/base/n" + id, "latest", "docker.io/library/n" + id,
                localRef, null, null, null, null, null, null, null, "cpu", null, "registered",
                "os", null, "linux/amd64", rec, pullStatus, 0L, 0L, null, null, null, false, null, OffsetDateTime.now(), OffsetDateTime.now(), false);
    }

    @Test
    void prefetchRecommendedUnmirrored() {
        BaseImageRepository repo = Mockito.mock(BaseImageRepository.class);
        ImagePullService pull = Mockito.mock(ImagePullService.class);
        when(repo.page(0, 500, null, null)).thenReturn(List.of(
                img(1, true, null, "registered"),
                img(2, false, null, "registered"),
                img(3, true, "reg/x@sha256:d", "mirrored")));
        new BaseImageStarterPrefetcher(repo, pull, true).run(null);
        verify(pull, times(1)).pull(1L);
        verify(pull, never()).pull(3L);
    }

    @Test
    void disabledDoesNothing() {
        BaseImageRepository repo = Mockito.mock(BaseImageRepository.class);
        ImagePullService pull = Mockito.mock(ImagePullService.class);
        new BaseImageStarterPrefetcher(repo, pull, false).run(null);
        verify(pull, never()).pull(Mockito.anyLong());
    }
}
