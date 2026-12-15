/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node;

import com.maas.common.core.exception.BizException;
import com.maas.node.app.service.EngineDeploymentService;
import com.maas.node.app.support.PlaceholderRenderer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 模板占位符渲染（含未解析报错）。 */
class PlaceholderRendererTest {

    @Test
    void rendersKnownPlaceholders() {
        String out = PlaceholderRenderer.render("--model {{model_path}} --port {{port}}",
                Map.of("model_path", "/models/qwen", "port", "8000"));
        assertEquals("--model /models/qwen --port 8000", out);
    }

    @Test
    void missingPlaceholderThrows() {
        assertThrows(BizException.class,
                () -> PlaceholderRenderer.render("--model {{model_path}}", Map.of()));
    }

    @Test
    void splitImageRefKeepsDigestInTag() {
        String[] r = EngineDeploymentService.splitImageRef(
                "vllm/vllm-openai:v0.20.1@sha256:9eff9734a30b6713a8566217d36f8277630fd2d31cec7f0a0292835901a23aa4");
        assertEquals("vllm/vllm-openai:v0.20.1@sha256:9eff9734a30b6713a8566217d36f8277630fd2d31cec7f0a0292835901a23aa4", r[0]);
        assertEquals("v0.20.1", r[1]);
    }
}
