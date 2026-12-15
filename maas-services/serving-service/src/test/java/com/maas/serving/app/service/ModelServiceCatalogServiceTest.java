/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.result.PageResult;
import com.maas.serving.adapter.web.dto.ImageGenQueueStatusResponse;
import com.maas.serving.adapter.web.dto.ModelServiceResponse;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.Engine;
import com.maas.serving.domain.vo.InstanceStatus;
import com.maas.serving.app.support.ServiceCatalogI18n;
import com.maas.serving.infrastructure.rpc.SpeechServiceCatalogClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** 模型服务目录聚合映射测试。 */
@ExtendWith(MockitoExtension.class)
class ModelServiceCatalogServiceTest {

    @Mock
    private InferenceInstanceRepository repository;

    @Mock
    private ImageGenQueueStatusService queueStatusService;

    @Mock
    private SpeechServiceCatalogClient speechClient;

    @Test
    void mapsChatAndImageGenServices() {
        InferenceInstance instance = new InferenceInstance();
        instance.setId(1L);
        instance.setName("qwen");
        instance.setEngine(Engine.VLLM);
        instance.setPrecision("bf16");
        instance.setStatus(InstanceStatus.RUNNING);
        instance.setHealthStatus("healthy");
        instance.setConfigJson("{\"max_model_len\":4096,\"max_tokens\":1024,\"temperature\":0.5}");
        when(repository.page(any(), eq(1L), eq(1000L)))
                .thenReturn(PageResult.of(1, 1000, 1, List.of(instance)));
        when(queueStatusService.status()).thenReturn(new ImageGenQueueStatusResponse(
                0, 0, 0, 0, 0, 0, 6, 1024, 1, 1, 0));
        when(speechClient.list(any())).thenReturn(List.of());

        ModelServiceCatalogService service = new ModelServiceCatalogService(
                repository, queueStatusService, new ObjectMapper(), speechClient,
                new ServiceCatalogI18n(new ObjectMapper()));
        List<ModelServiceResponse> services = service.list(Locale.US);

        assertEquals(2, services.size());
        ModelServiceResponse chat = services.get(0);
        assertEquals("inference:1", chat.serviceId());
        assertEquals("chat", chat.capability());
        assertEquals("ready", chat.status());
        assertEquals(4096, chat.constraints().maxInputTokens());
        assertTrue(chat.metadata().requiresApiKey());
        ModelServiceResponse imageGen = services.get(1);
        assertEquals("imagegen", imageGen.serviceId());
        assertEquals("media_gen", imageGen.capability());
        assertEquals("ready", imageGen.status());
        assertEquals(1, imageGen.metadata().workerCount());
    }

    @Test
    void mapsSpeechServicesWithoutEngineDetails() {
        when(repository.page(any(), eq(1L), eq(1000L)))
                .thenReturn(PageResult.of(1, 1000, 0, List.of()));
        when(queueStatusService.status()).thenReturn(new ImageGenQueueStatusResponse(
                0, 0, 0, 0, 0, 0, 6, 1024, 0, 0, 0));
        when(speechClient.list(any())).thenReturn(List.of(
                new SpeechServiceCatalogClient.SpeechService("speech:asr-zh", "rev-asr",
                        "语音转写", "会议转写", "asr", "ready", List.of(), null, 300,
                        "zh-CN", "common", 0, true),
                new SpeechServiceCatalogClient.SpeechService("speech:tts-zh", "rev-tts",
                        "语音合成", "文本播报", "tts", "ready", List.of("zf_001", "zm_010"), 200, 120,
                        "zh-CN", "common", 0, true)));
        ModelServiceCatalogService service = new ModelServiceCatalogService(
                repository, queueStatusService, new ObjectMapper(), speechClient,
                new ServiceCatalogI18n(new ObjectMapper()));

        List<ModelServiceResponse> services = service.list(Locale.US);
        assertEquals(3, services.size());
        ModelServiceResponse asr = services.get(1);
        assertEquals("speech", asr.capability());
        assertEquals("asr", asr.metadata().speechMode());
        assertEquals(List.of("audio"), asr.inputModalities());
        assertEquals("speech_job", asr.history().kind());
        ModelServiceResponse tts = services.get(2);
        assertEquals("tts", tts.metadata().speechMode());
        assertEquals("zh-CN", tts.metadata().speechLanguage());
        assertEquals("common", tts.metadata().speechGroup());
        assertEquals(0, tts.metadata().speechOrder());
        assertEquals(List.of("audio"), tts.outputModalities());
        assertEquals(2, tts.controls().get(0).options().size());
        assertEquals(true, tts.artifacts().supported());
    }
}
