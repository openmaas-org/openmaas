/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Docker→OCI media type 归一化测试。 */
class ImageMirrorMediaTypeTest {

    @Test
    void dockerManifestToOci() {
        assertEquals("application/vnd.oci.image.manifest.v1+json",
                ImageMirrorService.normalizeMediaType("application/vnd.docker.distribution.manifest.v2+json"));
    }

    @Test
    void dockerListToOciIndex() {
        assertEquals("application/vnd.oci.image.index.v1+json",
                ImageMirrorService.normalizeMediaType("application/vnd.docker.distribution.manifest.list.v2+json"));
    }

    @Test
    void ociAndNull() {
        assertEquals("application/vnd.oci.image.manifest.v1+json", ImageMirrorService.normalizeMediaType(null));
        assertEquals("application/vnd.oci.image.manifest.v1+json",
                ImageMirrorService.normalizeMediaType("application/vnd.oci.image.manifest.v1+json"));
    }
}
