/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.exception.BizException;
import com.maas.serving.domain.port.BaseModelCatalogClient;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 平台资产解析：ID → URI/digest。 */
class ImageGenAssetResolverTest {

    @Test
    void resolvesVariantWithControlledUriAndDigest() {
        BaseModelCatalogClient base = Mockito.mock(BaseModelCatalogClient.class);
        var artifact = Mockito.mock(com.maas.serving.domain.port.ArtifactCatalogClient.class);
        Mockito.when(base.requireVariant(2L)).thenReturn(new BaseModelCatalogClient.VariantInfo(
                2L, 1L, "ready", "s3://b/models/", "sha256:x", true));
        var resolver = new ImageGenAssetResolver(base, artifact);

        ImageGenAssetResolver.ResolvedAsset asset = resolver.resolveBase(1L, 2L);

        assertEquals("s3://b/models/", asset.uri());
        assertEquals("sha256:x", asset.digest());
    }

    @Test
    void resolvesQuantizedTransformerWithParentModel() {
        BaseModelCatalogClient base = Mockito.mock(BaseModelCatalogClient.class);
        var artifact = Mockito.mock(com.maas.serving.domain.port.ArtifactCatalogClient.class);
        Mockito.when(base.requireVariant(2L)).thenReturn(
                new BaseModelCatalogClient.VariantInfo(2L, 9L, "ready",
                        "s3://b/viggle/fp8.safetensors", "sha256:fp8", true,
                        "Qwen/Qwen-Image-2.1"));
        Mockito.when(base.findBaseModelByName("Qwen/Qwen-Image-2.1")).thenReturn(
                java.util.Optional.of(new BaseModelCatalogClient.BaseModelInfo(
                        1L, "available", "s3://b/qwen/")));
        var resolver = new ImageGenAssetResolver(base, artifact);

        ImageGenAssetResolver.ResolvedAsset asset = resolver.resolveBase(9L, 2L);

        assertEquals("s3://b/qwen/", asset.uri());
        assertEquals("sha256:model-1", asset.digest());
        assertEquals("s3://b/viggle/fp8.safetensors", asset.quantizedTransformerUri());
        assertEquals("sha256:fp8", asset.quantizedTransformerDigest());
    }

    @Test
    void resolvesAdapterWithChecksumAndBaseMatch() {
        BaseModelCatalogClient base = Mockito.mock(BaseModelCatalogClient.class);
        var artifact = Mockito.mock(com.maas.serving.domain.port.ArtifactCatalogClient.class);
        Mockito.when(artifact.requireArtifact(3L)).thenReturn(
                new com.maas.serving.domain.port.ArtifactCatalogClient.ArtifactInfo(
                        3L, "lora", "available", "adapter", "s3://b/lora/", "safetensors",
                        1L, "lora", "abc"));
        var resolver = new ImageGenAssetResolver(base, artifact);

        ImageGenAssetResolver.ResolvedAsset asset = resolver.resolveAdapter(3L, 1L);

        assertEquals("s3://b/lora/", asset.uri());
        assertEquals("sha256:abc", asset.digest());
    }

    @Test
    void rejectsAdapterFromAnotherBase() {
        BaseModelCatalogClient base = Mockito.mock(BaseModelCatalogClient.class);
        var artifact = Mockito.mock(com.maas.serving.domain.port.ArtifactCatalogClient.class);
        Mockito.when(artifact.requireArtifact(3L)).thenReturn(
                new com.maas.serving.domain.port.ArtifactCatalogClient.ArtifactInfo(
                        3L, "lora", "available", "adapter", "s3://b/lora/", "safetensors",
                        9L, "lora", "abc"));
        var resolver = new ImageGenAssetResolver(base, artifact);

        assertThrows(BizException.class, () -> resolver.resolveAdapter(3L, 1L));
    }

    @Test
    void rejectsVariantFromAnotherBase() {
        BaseModelCatalogClient base = Mockito.mock(BaseModelCatalogClient.class);
        var artifact = Mockito.mock(com.maas.serving.domain.port.ArtifactCatalogClient.class);
        Mockito.when(base.requireVariant(2L)).thenReturn(new BaseModelCatalogClient.VariantInfo(
                2L, 9L, "ready", "s3://b/models/", "sha256:x", true));
        var resolver = new ImageGenAssetResolver(base, artifact);

        assertThrows(BizException.class, () -> resolver.resolveBase(1L, 2L));
    }
}
