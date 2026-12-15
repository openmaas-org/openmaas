/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.port.RegistryClient;
import com.maas.image.app.support.ComponentTagRules;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageProfileRepository;
import com.maas.image.domain.vo.ImageLayer;
import com.maas.image.domain.vo.ImageProfile;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 结构检视：manifest/config/分层解析。 */
class ImageInspectionServiceTest {

    private static final String MANIFEST = """
            {"schemaVersion":2,"mediaType":"application/vnd.oci.image.manifest.v1+json",
             "config":{"digest":"sha256:cfg","size":100},
             "layers":[{"digest":"sha256:l0","size":10,"mediaType":"application/vnd.oci.image.layer.v1.tar+gzip"},
                       {"digest":"sha256:l1","size":20,"mediaType":"application/vnd.oci.image.layer.v1.tar+gzip"}]}
            """;
    private static final String CONFIG = """
            {"architecture":"amd64","os":"linux","config":{"Env":["A=1"]},
             "history":[{"created_by":"ADD file","empty_layer":true},
                        {"created_by":"RUN a"},{"created_by":"RUN b"}]}
            """;

    @Test
    void inspectStructural() {
        RegistryClient registry = Mockito.mock(RegistryClient.class);
        ImageProfileRepository repo = Mockito.mock(ImageProfileRepository.class);
        when(registry.resolveDigest("reg/maas/demo", "v1")).thenReturn(Optional.of("sha256:m"));
        when(registry.getManifest("reg/maas/demo", "sha256:m")).thenReturn(Optional.of(
                new RegistryClient.Manifest("application/vnd.oci.image.manifest.v1+json", "sha256:m",
                        MANIFEST.getBytes(StandardCharsets.UTF_8))));
        when(registry.getBlob("reg/maas/demo", "sha256:cfg")).thenReturn(
                Optional.of(CONFIG.getBytes(StandardCharsets.UTF_8)));
        when(repo.findBySubject("artifact", 7L)).thenReturn(Optional.empty());
        when(repo.save(any())).thenAnswer(inv -> {
            ImageProfile p = inv.getArgument(0);
            return new ImageProfile(1L, p.tenantId(), p.subjectType(), p.subjectId(), p.repository(), p.digest(),
                    p.mediaType(), p.os(), p.architecture(), p.variant(), p.sizeBytes(), p.layerCount(),
                    p.configJson(), p.sourceRef(), p.localRef(), p.scanStatus(), p.scanner(), p.scannerVersion(),
                    p.publishedAt(), p.scannedAt(), p.platformDigests());
        });

        ComponentTagRules rules = Mockito.mock(ComponentTagRules.class);
        when(rules.extractFromStructure(any(), any(), any())).thenReturn(java.util.List.of());

        ImageProfile profile = new ImageInspectionService(registry, repo, rules, Mockito.mock(BaseImageRepository.class))
                .inspect("artifact", 7L, 0L, "reg/maas/demo", "v1", "src", "local");

        assertEquals("linux", profile.os());
        assertEquals("amd64", profile.architecture());
        assertEquals(2, profile.layerCount());
        assertEquals(30L, profile.sizeBytes());
        assertEquals("structural", profile.scanStatus());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ImageLayer>> captor = ArgumentCaptor.forClass(List.class);
        verify(repo).replaceLayers(eq(1L), captor.capture());
        assertEquals(3, captor.getValue().size());
        assertEquals(1, captor.getValue().stream().filter(ImageLayer::emptyLayer).count());
    }
}
