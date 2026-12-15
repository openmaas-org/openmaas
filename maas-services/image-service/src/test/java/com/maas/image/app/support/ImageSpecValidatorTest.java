/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ImageSpecValidator 语义规则测试（V1.1 新增字段）。 */
class ImageSpecValidatorTest {

    private final ImageSpecValidator validator = new ImageSpecValidator(new ObjectMapper());

    private ImageSpecValidator.ValidationResult validate(String spec) {
        return validator.validate(spec);
    }

    @Test
    void validFrameworksAndPostBuild() {
        String spec = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"public/base/framework/pytorch:2.4.0-rocm6.2","platforms":["linux/amd64"],
                    "build":{"mode":"structured",
                      "frameworks":[{"name":"torch","version":"2.4.0+rocm6.2"}],
                      "files":[{"dest":"/app/a.txt","content":"hello"}],
                      "postBuild":[{"shell":"rm -rf /tmp/*"}]},
                    "healthcheck":{"test":["CMD-SHELL","echo ok"]},
                    "license":"apache","source":"mirror"}}
                """;
        var r = validate(spec);
        assertTrue(r.errors().isEmpty(), () -> r.errors().toString());
    }

    @Test
    void frameworkAcceleratorMismatch() {
        String spec = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"public/base/hardware/rocm:6.2","platforms":["linux/amd64"],
                    "build":{"mode":"structured","frameworks":[{"name":"torch","version":"2.4.0+cu124"}]}}}
                """;
        var r = validate(spec);
        assertFalse(r.errors().isEmpty());
    }

    @Test
    void postBuildMutualExclusion() {
        String spec = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"public/base/os/ubuntu:22.04","platforms":["linux/amd64"],
                    "build":{"mode":"structured","postBuild":[{"command":["echo","a"],"shell":"echo b"}]}}}
                """;
        var r = validate(spec);
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("postBuild")));
    }

    @Test
    void badHealthcheckTest() {
        String spec = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"public/base/os/ubuntu:22.04","platforms":["linux/amd64"],
                    "build":{"mode":"structured"},
                    "healthcheck":{"test":["curl","http://x"]}}}
                """;
        var r = validate(spec);
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("healthcheck.test")));
    }

    @Test
    void nonCanonicalBaseImageRejected() {
        String spec = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"maas/base/ubuntu:22.04","platforms":["linux/amd64"],
                    "build":{"mode":"structured"}}}
                """;
        var r = validate(spec);
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("规范化引用")));
    }

    @Test
    void missingDigestWarns() {
        String spec = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"public/base/os/ubuntu:24.04","platforms":["linux/amd64"],
                    "build":{"mode":"structured"},"license":"apache","source":"mirror"}}
                """;
        var r = validate(spec);
        assertTrue(r.warnings().stream().anyMatch(w -> w.contains("baseImageDigest")));
    }

    @Test
    void filesRequireSourceOrContent() {
        String spec = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"public/base/os/ubuntu:22.04","platforms":["linux/amd64"],
                    "build":{"mode":"structured","files":[{"dest":"/app/a.txt"}]}}}
                """;
        var r = validate(spec);
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("source 或 content")));
    }

    @Test
    void localOriginRejectsHostAndRegistry() {
        String spec = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"registry.example.com:15000/public/base/os/ubuntu:22.04","baseImageOrigin":"local",
                    "platforms":["linux/amd64"],"build":{"mode":"structured"},"healthcheck":{"test":["CMD-SHELL","echo ok"]}}}
                """;
        var r = validate(spec);
        assertFalse(r.errors().isEmpty());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("不得包含 registry host")), () -> r.errors().toString());

        String spec2 = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"public/base/os/ubuntu:22.04","baseImageOrigin":"local","baseImageRegistry":"nvcr.io",
                    "platforms":["linux/amd64"],"build":{"mode":"structured"},"healthcheck":{"test":["CMD-SHELL","echo ok"]}}}
                """;
        assertTrue(validate(spec2).errors().stream().anyMatch(e -> e.contains("不应设置 baseImageRegistry")));
    }

    @Test
    void publicOriginAllowsHostRefsAndRegistry() {
        String spec = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"nvcr.io/nvidia/l4t-pytorch:r35.2.1","baseImageOrigin":"public",
                    "platforms":["linux/arm64"],"build":{"mode":"structured"},"healthcheck":{"test":["CMD-SHELL","echo ok"]}}}
                """;
        var r = validate(spec);
        assertTrue(r.errors().isEmpty(), () -> r.errors().toString());
    }

    @Test
    void barePublicRefWarnsWhenOriginMissing() {
        String spec = """
                {
                  "apiVersion":"image.maas.io/v1","kind":"ImageSpec",
                  "metadata":{"name":"demo"},
                  "spec":{"baseImage":"nvcr.io/nvidia/l4t-pytorch:r35.2.1",
                    "platforms":["linux/arm64"],"build":{"mode":"structured"},"healthcheck":{"test":["CMD-SHELL","echo ok"]}}}
                """;
        var r = validate(spec);
        assertTrue(r.errors().isEmpty(), () -> r.errors().toString());
        assertTrue(r.warnings().stream().anyMatch(w -> w.contains("baseImageOrigin=public")), () -> r.warnings().toString());
    }
}
