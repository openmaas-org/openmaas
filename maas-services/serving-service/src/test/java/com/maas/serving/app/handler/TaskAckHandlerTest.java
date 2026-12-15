/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.serving.app.service.InferenceLogService;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InstanceStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 迟到/旧节点 ACK 不得覆盖新部署。 */
class TaskAckHandlerTest {

    @Test
    void ignoresRejectionFromStaleNode() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        InferenceInstance instance = instance();
        when(repo.findById(1L)).thenReturn(Optional.of(instance));
        TaskAckHandler handler = new TaskAckHandler(repo, Mockito.mock(InferenceLogService.class));

        handler.handle("1", "model-server-1", new WsPayloads.TaskAck(false, "worker busy"));

        assertEquals(InstanceStatus.DEPLOYING, instance.getStatus());
        verify(repo, never()).update(instance);
    }

    private InferenceInstance instance() {
        InferenceInstance instance = new InferenceInstance();
        instance.setId(1L);
        instance.setNodeName("model-inference-worker-1");
        instance.setStatus(InstanceStatus.DEPLOYING);
        return instance;
    }
}
