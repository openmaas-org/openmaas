/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image;

import com.maas.image.app.port.RegistryClient;
import com.maas.image.app.service.ImageGcScheduler;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.vo.ImageArtifactView;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 镜像产物 GC：过期产物删除并通知仓库。 */
class ImageGcSchedulerTest {

    @Test
    void removesExpiredArtifacts() {
        ImageArtifactRepository repo = Mockito.mock(ImageArtifactRepository.class);
        RegistryClient registry = Mockito.mock(RegistryClient.class);
        ImageArtifactView expired = new ImageArtifactView(1L, 2L, "private/t/app", "sha256:" + "a".repeat(64), 1L, null,
                false, false, 0, 0, 0, 0, 0, null);
        when(repo.findExpiredBefore(30)).thenReturn(List.of(expired));
        new ImageGcScheduler(repo, registry, 30, 0, true).scan();
        verify(registry).deleteManifest("private/t/app", "sha256:" + "a".repeat(64));
        verify(repo).delete(1L);
    }

    @Test
    void disabledDoesNothing() {
        ImageArtifactRepository repo = Mockito.mock(ImageArtifactRepository.class);
        new ImageGcScheduler(repo, Mockito.mock(RegistryClient.class), 30, 0, false).scan();
        Mockito.verifyNoInteractions(repo);
    }
}
