/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 镜像命名（前缀+分类）测试。 */
class ImageMirrorNamingTest {

    private ImageMirrorService service() {
        return new ImageMirrorService(null, null, "http://zot:5000", "", "",
                "public/base", "", "linux/amd64");
    }

    @Test
    void inferCategory() {
        assertEquals("os", ImageMirrorService.inferCategory("ubuntu"));
        assertEquals("framework", ImageMirrorService.inferCategory("pytorch"));
        assertEquals("hardware", ImageMirrorService.inferCategory("rocm"));
        assertEquals("runtime", ImageMirrorService.inferCategory("python"));
    }

    @Test
    void defaultRepoTargets() {
        ImageMirrorService s = service();
        assertEquals("public/base/os/ubuntu", s.defaultTargetRepository("docker.io/library/ubuntu:22.04"));
        assertEquals("public/base/framework/pytorch", s.defaultTargetRepository("pytorch/pytorch:2.4.0"));
        assertEquals("public/engine/vllm-openai",
                s.defaultTargetRepository("docker.io/vllm/vllm-openai:v0.20.1", "inference"));
        assertEquals("public/engine/ollama", s.defaultTargetRepository("docker.io/ollama/ollama:latest", "engine"));
    }
}
