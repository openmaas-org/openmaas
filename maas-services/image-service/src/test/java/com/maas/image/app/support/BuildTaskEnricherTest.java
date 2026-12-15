/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.entity.ImageSpec;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageSpecRepository;
import com.maas.image.domain.vo.BaseImage;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** 构建列表增强：规约名 / 基础镜像引用 + 记录 ID（best-effort，降级 null）。 */
class BuildTaskEnricherTest {

    private static BaseImage baseImage(long id, String repo, String tag) {
        return new BaseImage(id, "n", "sha256:x", repo, tag, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, false, null, null, null, null, null, null, false,
                null, null, null, false);
    }

    @Test
    void enrichResolvesSpecNameAndBaseImageId() {
        ImageSpecRepository specs = Mockito.mock(ImageSpecRepository.class);
        BaseImageRepository bases = Mockito.mock(BaseImageRepository.class);
        ImageSpec spec = new ImageSpec();
        spec.setName("l4t-train-cpu");
        when(specs.findById(5L)).thenReturn(Optional.of(spec));
        when(bases.findByRepositoryAndTag(eq("public/base/framework/l4t-pytorch"), eq("r35.2.1-pth2.0-py3")))
                .thenReturn(Optional.of(baseImage(7L, "public/base/framework/l4t-pytorch", "r35.2.1-pth2.0-py3")));

        BuildTask t = new BuildTask();
        t.setId(1L);
        t.setSpecId(5L);
        t.setSpecJson("{\"spec\":{\"baseImage\":\"public/base/framework/l4t-pytorch:r35.2.1-pth2.0-py3\"}}");

        var e = new BuildTaskEnricher(specs, bases, new ObjectMapper()).enrich(t);
        assertEquals("l4t-train-cpu", e.specName());
        assertEquals("public/base/framework/l4t-pytorch:r35.2.1-pth2.0-py3", e.baseImage());
        assertEquals(7L, e.baseImageId());
    }

    @Test
    void enrichDegradesToNullWhenMissing() {
        ImageSpecRepository specs = Mockito.mock(ImageSpecRepository.class);
        BaseImageRepository bases = Mockito.mock(BaseImageRepository.class);
        when(bases.findByRepositoryAndTag(anyString(), anyString())).thenReturn(Optional.empty());

        BuildTask t = new BuildTask();
        t.setId(2L);

        var e = new BuildTaskEnricher(specs, bases, new ObjectMapper()).enrich(t);
        assertNull(e.specName());
        assertNull(e.baseImage());
        assertNull(e.baseImageId());
    }
}
