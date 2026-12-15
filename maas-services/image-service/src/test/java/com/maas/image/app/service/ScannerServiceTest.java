/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.repository.ScannerTaskRepository;
import com.maas.image.domain.repository.ImageProfileRepository;
import com.maas.image.domain.repository.ScannerResultRepository;
import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ScannerTask;
import com.maas.image.domain.vo.ImageProfile;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 内容扫描结果入库：SBOM 交由 ingest 服务，产物安全列更新。 */
class ScannerServiceTest {

    @Test
    void submitPersistsComponents() {
        ScannerTaskRepository tasks = Mockito.mock(ScannerTaskRepository.class);
        ImageProfileRepository profiles = Mockito.mock(ImageProfileRepository.class);
        ImageArtifactRepository artifacts = Mockito.mock(ImageArtifactRepository.class);
        ImageSbomIngestService ingest = Mockito.mock(ImageSbomIngestService.class);
        ScannerResultRepository scans = Mockito.mock(ScannerResultRepository.class);
        BaseImageRepository bases = Mockito.mock(BaseImageRepository.class);
        when(tasks.findById(5L)).thenReturn(Optional.of(new ScannerTask(5L, 0L, "artifact", 3L,
                "reg/maas/a", "sha256:x", "full", "running", "n", null, OffsetDateTime.now(), null, null)));
        when(profiles.findBySubject("artifact", 3L)).thenReturn(Optional.of(new ImageProfile(1L, 0L, "artifact", 3L,
                "reg/maas/a", "sha256:x", "m", "linux", "amd64", null, 1L, 1, "{}", null, "local",
                "structural", null, null, null, null, null)));
        String sbom = "{\"components\":[{\"name\":\"torch\",\"version\":\"2.4.0\"}]}";
        String scan = "{\"Results\":[]}";
        when(ingest.ingest("artifact", 3L, sbom)).thenReturn(List.of(
                new ImageComponent(null, 1L, "torch", "2.4.0", "library", "BSD-3-Clause",
                        "pkg:pypi/torch@2.4.0", "pypi", "python", "language")));

        new ScannerService(tasks, profiles, artifacts, ingest, bases, scans,
                Mockito.mock(ImageMetricsService.class), newDisposition(), Mockito.mock(ImageIndexArchiveService.class), "off", "", 30)
                .submit(5L, sbom, scan, "succeeded", null);

        verify(ingest).ingest("artifact", 3L, sbom);
        verify(artifacts).updateSecurity(3L, sbom, scan);
        verify(tasks).markFinished(5L, "succeeded", null);
        verify(profiles).update(any());
    }

    @Test
    void sbomScanDoesNotOverrideSecurity() {
        ScannerTaskRepository tasks = Mockito.mock(ScannerTaskRepository.class);
        ImageProfileRepository profiles = Mockito.mock(ImageProfileRepository.class);
        ImageArtifactRepository artifacts = Mockito.mock(ImageArtifactRepository.class);
        ImageSbomIngestService ingest = Mockito.mock(ImageSbomIngestService.class);
        ScannerResultRepository scans = Mockito.mock(ScannerResultRepository.class);
        when(tasks.findById(6L)).thenReturn(Optional.of(new ScannerTask(6L, 0L, "base", 9L,
                "reg/maas/a", "sha256:y", "sbom", "running", "n", null, OffsetDateTime.now(), null, null)));
        String sbom = "{\"components\":[]}";
        when(ingest.ingest("base", 9L, sbom)).thenReturn(List.of());

        new ScannerService(tasks, profiles, artifacts, ingest, Mockito.mock(BaseImageRepository.class), scans,
                Mockito.mock(ImageMetricsService.class), newDisposition(), Mockito.mock(ImageIndexArchiveService.class), "off", "", 30)
                .submit(6L, sbom, null, "succeeded", null);

        verify(ingest).ingest("base", 9L, sbom);
        verify(profiles, Mockito.never()).update(any());
        verify(artifacts, Mockito.never()).updateSecurity(any(), any(), any());
        verify(scans).upsert(any());
        verify(tasks).markFinished(6L, "succeeded", null);
    }

    private static ImageDispositionService newDisposition() {
        return new ImageDispositionService(Mockito.mock(ImageArtifactRepository.class),
                Mockito.mock(BaseImageRepository.class), "block", "warn", "allow", "allow", "block");
    }
}
