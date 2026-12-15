/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.port.RegistryClient;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 本地探测缓存（P1）。 */
class LocalRegistryProbeTest {

    private static final String INDEX = "{\"manifests\":[{\"platform\":{\"os\":\"linux\",\"architecture\":\"amd64\"}}]}";

    @Test
    void cacheReuseWithinTtl() {
        RegistryClient client = Mockito.mock(RegistryClient.class);
        when(client.getManifest(anyString(), anyString())).thenReturn(Optional.of(
                new RegistryClient.Manifest("application/vnd.oci.image.index.v1+json", "sha256:x",
                        INDEX.getBytes(StandardCharsets.UTF_8))));
        LocalRegistryProbe probe = new LocalRegistryProbe(client, 60000, 5000);

        probe.probe("reg/maas/a", "sha256:x");
        probe.probe("reg/maas/a", "sha256:x");

        verify(client, times(1)).getManifest("reg/maas/a", "sha256:x");
    }

    @Test
    void repositoryWithTagIsNormalized() {
        RegistryClient client = Mockito.mock(RegistryClient.class);
        when(client.getManifest(anyString(), anyString())).thenReturn(Optional.of(
                new RegistryClient.Manifest("application/vnd.oci.image.index.v1+json", "sha256:x",
                        INDEX.getBytes(StandardCharsets.UTF_8))));
        LocalRegistryProbe probe = new LocalRegistryProbe(client, 60000, 5000);

        var r = probe.probe("registry.example.com:15000/private/0/app:v0.0.0", "sha256:x");
        assertTrue(r.available());
        verify(client).getManifest("private/0/app", "sha256:x");
    }

    @Test
    void noCacheWhenTtlZero() {
        RegistryClient client = Mockito.mock(RegistryClient.class);
        when(client.getManifest(anyString(), anyString())).thenReturn(Optional.of(
                new RegistryClient.Manifest("application/vnd.oci.image.index.v1+json", "sha256:x",
                        INDEX.getBytes(StandardCharsets.UTF_8))));
        LocalRegistryProbe probe = new LocalRegistryProbe(client, 0, 5000);

        var r = probe.probe("reg/maas/a", "sha256:x");
        assertTrue(r.available());
        assertEquals(java.util.List.of("linux/amd64"), r.platforms());
        probe.probe("reg/maas/a", "sha256:x");
        verify(client, times(2)).getManifest("reg/maas/a", "sha256:x");
    }
}
