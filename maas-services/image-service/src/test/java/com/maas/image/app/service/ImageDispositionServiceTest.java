/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ImageDisposition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/** M2-a 处置策略计算：严重度阈值 + 许可证拒绝。 */
class ImageDispositionServiceTest {

    private ImageDispositionService service() {
        return new ImageDispositionService(mock(ImageArtifactRepository.class), mock(BaseImageRepository.class),
                "block", "warn", "allow", "allow", "block");
    }

    private static String trivy(String severity) {
        return "{\"Results\":[{\"Vulnerabilities\":[{\"Severity\":\"" + severity + "\"}]}]}";
    }

    @Test
    void criticalBlocks() {
        var r = service().compute(trivy("CRITICAL"), List.of());
        assertEquals(ImageDisposition.BLOCK, r.disposition());
        assertEquals(1, r.critical());
        assertEquals("flagged", r.scanStatus());
    }

    @Test
    void highWarnsCleanAllows() {
        assertEquals(ImageDisposition.WARN, service().compute(trivy("HIGH"), List.of()).disposition());
        assertEquals(ImageDisposition.ALLOW, service().compute(trivy("LOW"), List.of()).disposition());
        assertEquals(ImageDisposition.ALLOW, service().compute(null, List.of()).disposition());
        assertEquals("scanned", service().compute(null, List.of()).scanStatus());
    }

    @Test
    void mostSevereWins() {
        String json = "{\"Results\":[{\"Vulnerabilities\":["
                + "{\"Severity\":\"HIGH\"},{\"Severity\":\"MEDIUM\"},{\"Severity\":\"CRITICAL\"}]}]}";
        var r = service().compute(json, List.of());
        assertEquals(ImageDisposition.BLOCK, r.disposition());
        assertEquals(1, r.critical());
        assertEquals(1, r.high());
        assertEquals(1, r.medium());
    }

    @Test
    void deniedLicenseBlocks() {
        var comp = new ImageComponent(1L, 1L, "pkg", "1.0", "library", "GPL-3.0", null, null, null, null);
        var svc = new ImageDispositionService(mock(ImageArtifactRepository.class), mock(BaseImageRepository.class),
                "allow", "allow", "allow", "allow", "block");
        svc.setDenyLicenses("gpl-3.0");
        assertEquals(ImageDisposition.BLOCK, svc.compute("{}", List.of(comp)).disposition());
    }
}
