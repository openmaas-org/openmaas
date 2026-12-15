/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.port.RegistryTransfer;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 镜像本地化：manifest/blob 复制与进度。 */
class ImageMirrorServiceTest {

    @Test
    void platformMatchesTreatsArm64VariantAsEquivalent() {
        // 单平台 config 报 linux/arm64（无 variant），请求 linux/arm64/v8 → 视为同平台
        assertTrue(ImageMirrorService.platformMatches("linux/arm64", List.of("linux/amd64", "linux/arm64/v8")));
        assertTrue(ImageMirrorService.platformMatches("linux/arm64/v8", List.of("linux/arm64")));
        assertTrue(ImageMirrorService.platformMatches("linux/arm64/v8", List.of("linux/arm64/v8")));
        assertTrue(ImageMirrorService.platformMatches("linux/amd64", List.of("linux/amd64", "linux/arm64/v8")));
        // arch 不同 → 不匹配
        assertTrue(!ImageMirrorService.platformMatches("linux/arm/v7", List.of("linux/arm64/v8")));
        // 空请求 → 不过滤
        assertTrue(ImageMirrorService.platformMatches("linux/arm64", List.of()));
    }

    private static final String MANIFEST = """
            {"schemaVersion":2,"config":{"digest":"sha256:cfg","size":10},
             "layers":[{"digest":"sha256:l0","size":100}]}
            """;

    @Test
    void mirrorSingleManifestWithProgress() {
        RegistryTransfer transfer = Mockito.mock(RegistryTransfer.class);
        RegistryTransfer.Endpoint source = new RegistryTransfer.Endpoint("https://src", "", "");
        RegistryTransfer.Endpoint target = new RegistryTransfer.Endpoint("http://local:5000", "", "");
        when(transfer.resolveDigest(eq(source), eq("library/alpine"), eq("3.20"))).thenReturn(Optional.of("sha256:d"));
        when(transfer.getManifest(eq(source), eq("library/alpine"), eq("sha256:d"))).thenReturn(Optional.of(
                new RegistryTransfer.Manifest("application/vnd.oci.image.manifest.v1+json", "sha256:d",
                        MANIFEST.getBytes(StandardCharsets.UTF_8))));
        when(transfer.copyBlob(any(), any(), any(), any(), any(), any())).thenReturn(true);
        when(transfer.getBlob(eq(source), eq("library/alpine"), eq("sha256:cfg")))
                .thenReturn(Optional.of("{\"os\":\"linux\",\"architecture\":\"amd64\"}".getBytes(StandardCharsets.UTF_8)));

        MockEnvironment env = new MockEnvironment();
        env.setProperty("maas.image.sources.docker.io", "https://src");
        ImageMirrorService service = new ImageMirrorService(transfer, env, "http://local:5000", "", "", "maas/base", "", "linux/amd64");
        List<Long> totals = new ArrayList<>();
        List<Long> progresses = new ArrayList<>();
        ImageMirrorService.MirrorResult result = service.mirror("docker.io/library/alpine:3.20", null, null,
                new ImageMirrorService.PullProgress() {
                    public void onTotal(long totalBytes) { totals.add(totalBytes); }
                    public void onProgress(long doneBytes) { progresses.add(doneBytes); }
                });

        // 单 manifest 归一化为 OCI 会补 mediaType 并重算 digest（与上游 digest 不同）
        assertTrue(result.digest().startsWith("sha256:"));
        assertEquals("local:5000/maas/base/os/alpine:3.20@" + result.digest(), result.localRef());
        assertEquals(List.of("linux/amd64"), result.platforms());
        assertEquals(List.of(110L), totals);
        assertEquals(110L, progresses.get(progresses.size() - 1));
        verify(transfer, times(2)).copyBlob(eq(source), eq("library/alpine"), any(), eq(target),
                eq("maas/base/os/alpine"), any());
        verify(transfer, times(3)).putManifest(eq(target), eq("maas/base/os/alpine"), any(), any(), any());
        assertTrue(totals.get(0) == 110L);
    }
}
