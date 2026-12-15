/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.serving.app.service.InferenceLogService;
import com.maas.serving.app.support.ErrorMessageSanitizer;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InstanceStatus;
import org.mockito.Mockito;

import java.util.Optional;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 运行时错误文本清理。 */
class TaskErrorHandlerTest {

    @Test
    void stripsAnsiAndProgressFrames() {
        String raw = "\u001B[?2026h\u001B[1Gtransferring model 99% 15 GB/15 GB"
                + "\u001B[?2026l creating safetensors model"
                + "\u001B[?2026h Error: server create failed: 400 Bad Request: "
                + "unsupported MLX architecture: model \"Qwen2ForCausalLM\"";
        String clean = ErrorMessageSanitizer.sanitize(raw, 2000);
        assertFalse(clean.contains("\u001B"));
        assertFalse(clean.contains("transferring model"));
        assertTrue(clean.contains("unsupported MLX architecture"));
    }

    @Test
    void ignoresErrorFromStaleNode() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        InferenceInstance instance = new InferenceInstance();
        instance.setId(1L);
        instance.setNodeName("model-inference-worker-1");
        instance.setStatus(InstanceStatus.DEPLOYING);
        when(repo.findById(1L)).thenReturn(Optional.of(instance));
        TaskErrorHandler handler = new TaskErrorHandler(
                repo, Mockito.mock(InferenceLogService.class));

        handler.handle("1", "model-server-1", new com.maas.common.runtime.ws.WsPayloads.TaskError(
                com.maas.common.runtime.ws.WsErrorCode.INTERNAL_ERROR,
                "ollama create failed", null, false));

        assertEquals(InstanceStatus.DEPLOYING, instance.getStatus());
        verify(repo, never()).update(instance);
    }
}
