/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 镜像引用解析：本地命名空间补 registry 主机。 */
class ImageRefResolverTest {

    @Test
    void qualifiesLocalNamespaces() {
        assertThat(ImageRefResolver.qualify("maas/model-trainer:0.1.0", "registry.example.com:15000"))
                .isEqualTo("registry.example.com:15000/maas/model-trainer:0.1.0");
        assertThat(ImageRefResolver.qualify("public/node-agent:0.4.7", "host:15000"))
                .isEqualTo("host:15000/public/node-agent:0.4.7");
    }

    @Test
    void stripsSchemeAndTrailingSlash() {
        assertThat(ImageRefResolver.qualify("maas/x:1", "http://host:15000/"))
                .isEqualTo("host:15000/maas/x:1");
    }

    @Test
    void keepsThirdPartyAndBlank() {
        assertThat(ImageRefResolver.qualify("pytorch/pytorch:2.4.0", "host:15000"))
                .isEqualTo("pytorch/pytorch:2.4.0");
        assertThat(ImageRefResolver.qualify("maas/x:1", "")).isEqualTo("maas/x:1");
        assertThat(ImageRefResolver.qualify(null, "host:15000")).isNull();
    }
}
