/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ImageLayer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 构件标签规则：python/cuda/pytorch 特征抽取。 */
class ComponentTagRulesTest {

    @Test
    void extractFeatures(@TempDir Path dir) throws Exception {
        Path yaml = dir.resolve("tags.yaml");
        Files.writeString(yaml, String.join("\n",
                "rules:",
                "  - { key: python, nameRegex: \"^(?:lib)?python(3\\\\.[0-9]+)$\", value: \"${1}\", kind: runtime }",
                "  - { key: cuda, nameRegex: \"^cuda-.*-([0-9]+)-([0-9]+)$\", value: \"${1}.${2}\", kind: runtime, accelerator: cuda }",
                "  - { key: pytorch, purlPrefix: \"pkg:pypi/torch\", kind: framework, role: training }"));
        ComponentTagRules rules = new ComponentTagRules(yaml.toString());
        var components = List.of(
                new ImageComponent(null, null, "python3.12", "3.12.4", "library", null, "pkg:deb/python3.12@3.12.4", "deb", "deb", "os"),
                new ImageComponent(null, null, "cuda-cudart-12-1", "12.1.105", "library", null, "pkg:deb/cuda-cudart-12-1@12.1.105", "deb", "deb", "os"),
                new ImageComponent(null, null, "torch", "2.4.0", "library", "BSD-3-Clause", "pkg:pypi/torch@2.4.0", "pypi", "python", "language"));
        var features = rules.extract(1L, components);
        var keys = features.stream().map(f -> f.key() + "=" + f.value()).toList();
        assertTrue(keys.contains("python=3.12"), keys.toString());
        assertTrue(keys.contains("cuda=12.1"), keys.toString());
        assertTrue(keys.contains("pytorch=2.4.0"), keys.toString());
        assertTrue(keys.contains("role=training"), keys.toString());
        assertTrue(keys.contains("accelerator=cuda"), keys.toString());
    }

    @Test
    void extractFromStructureSignals(@TempDir Path dir) throws Exception {
        Path yaml = dir.resolve("tags.yaml");
        Files.writeString(yaml, String.join("\n",
                "rules:",
                "  - { key: deepspeed, purlPrefix: \"pkg:pypi/deepspeed\", kind: framework, role: training }",
                "  - { key: pytorch, purlPrefix: \"pkg:pypi/torch\", kind: framework, role: training }"));
        ComponentTagRules rules = new ComponentTagRules(yaml.toString());
        var config = new ObjectMapper().readTree("{\"config\":{\"Env\":[\"DEEPSPEED_VERSION=0.4.1\",\"PYTORCH_VERSION=2.2.1\",\"PATH=/usr/bin\"]}}");
        var layers = List.of(new ImageLayer(null, null, 0, null, null, null, "RUN pip install torch==2.4.0", false));
        var features = rules.extractFromStructure(1L, config, layers);
        var keys = features.stream().map(f -> f.key() + "=" + f.value()).toList();
        assertTrue(keys.contains("deepspeed=0.4.1"), keys.toString());
        assertTrue(keys.contains("pytorch=2.2.1"), keys.toString());
        assertTrue(keys.contains("role=training"), keys.toString());
    }
}
