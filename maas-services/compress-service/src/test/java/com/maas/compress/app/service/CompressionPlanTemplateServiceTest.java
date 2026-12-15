/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.exception.BizException;
import com.maas.compress.adapter.web.dto.CompressionPlanCreateRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateCreateRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateInstantiateRequest;
import com.maas.compress.domain.entity.CompressionPlan;
import com.maas.compress.domain.entity.CompressionPlanTemplate;
import com.maas.compress.domain.entity.CompressionPlanTemplateVersion;
import com.maas.compress.domain.port.CompressionTemplateAuditPort;
import com.maas.compress.domain.repository.CompressionPlanTemplateRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 方案模板服务测试。 */
class CompressionPlanTemplateServiceTest {

    private final CompressionPlanTemplateRepository repository =
            mock(CompressionPlanTemplateRepository.class);
    private final CompressionPlanService planService = mock(CompressionPlanService.class);
    private final CompressionTemplateAuditPort auditPort = mock(CompressionTemplateAuditPort.class);
    private final CompressionPlanTemplateService service = new CompressionPlanTemplateService(
            repository, planService, new CompressionPlanCompiler(), new ObjectMapper(), auditPort);

    @Test
    void createWritesDraftAndVersion() {
        when(repository.save(any())).thenAnswer((inv) -> {
            CompressionPlanTemplate t = inv.getArgument(0);
            return new CompressionPlanTemplate(10L, t.tenantId(), t.scope(), t.code(), t.name(),
                    t.description(), t.status(), t.currentVersion(), t.createdBy(), null, null, null, null);
        });

        service.create(request("custom-dag"));

        ArgumentCaptor<CompressionPlanTemplateVersion> captor =
                ArgumentCaptor.forClass(CompressionPlanTemplateVersion.class);
        verify(repository).saveVersion(captor.capture());
        assertEquals(1, captor.getValue().version());
        assertEquals(true, captor.getValue().definitionJson().contains("\"stepKey\":\"a\""));
    }

    @Test
    void instantiateMapsDefinitionIntoCreateRequest() {
        CompressionPlanTemplate template = new CompressionPlanTemplate(10L, 0L, "TENANT",
                "custom-dag", "Custom", "", "published", 1, null, null, null, null, null);
        CompressionPlanTemplateVersion version = new CompressionPlanTemplateVersion(11L, 10L, 1,
                "{\"steps\":[{\"stepKey\":\"a\",\"stepType\":\"TRANSFORM\",\"subtype\":\"gguf\",\"params\":{\"x\":1}}],"
                        + "\"edges\":[{\"fromStepKey\":\"a\",\"toStepKey\":\"b\",\"condition\":\"on_success\"}]}",
                "{\"source\":true}", null, null);
        when(repository.findById(0L, 10L)).thenReturn(Optional.of(template));
        when(repository.findVersion(10L, 1)).thenReturn(Optional.of(version));
        when(planService.createPlan(any())).thenReturn(new CompressionPlanService.PlanDetail(
                new CompressionPlan(20L, 0L, "inst", "draft", "custom-dag", null, null, null,
                        "{}", "hash", 1, null, null, null), List.of(), List.of(), null,
                List.of(), null));

        service.instantiate(10L, new CompressionPlanTemplateInstantiateRequest(
                "inst", 1L, null, null));

        ArgumentCaptor<CompressionPlanCreateRequest> captor =
                ArgumentCaptor.forClass(CompressionPlanCreateRequest.class);
        verify(planService).createPlan(captor.capture());
        assertEquals("gguf", captor.getValue().steps().get(0).subtype());
        assertEquals("on_success", captor.getValue().edges().get(0).condition());
        assertEquals(1L, captor.getValue().sourceModelId());
    }

    @Test
    void updateDraftCreatesNextVersion() {
        CompressionPlanTemplate template = new CompressionPlanTemplate(10L, 0L, "TENANT",
                "custom-dag", "Custom", "", "draft", 1, null, null, null, null, null);
        when(repository.findById(0L, 10L)).thenReturn(Optional.of(template));

        service.update(10L, request("custom-dag"));

        ArgumentCaptor<CompressionPlanTemplateVersion> captor =
                ArgumentCaptor.forClass(CompressionPlanTemplateVersion.class);
        verify(repository).saveVersion(captor.capture());
        assertEquals(2, captor.getValue().version());
        verify(auditPort).record(org.mockito.ArgumentMatchers.eq("template.update"),
                org.mockito.ArgumentMatchers.eq(10L), any());
    }

    @Test
    void rollbackCreatesDraftFromHistoricalVersion() {
        CompressionPlanTemplate template = new CompressionPlanTemplate(10L, 0L, "TENANT",
                "custom-dag", "Custom", "", "published", 3, null, null, null, null, null);
        CompressionPlanTemplateVersion target = new CompressionPlanTemplateVersion(11L, 10L, 1,
                "{\"steps\":[]}", "{\"source\":true}", null, null);
        when(repository.findById(0L, 10L)).thenReturn(Optional.of(template));
        when(repository.findVersion(10L, 1)).thenReturn(Optional.of(target));

        service.rollback(10L, 1);

        ArgumentCaptor<CompressionPlanTemplateVersion> captor =
                ArgumentCaptor.forClass(CompressionPlanTemplateVersion.class);
        verify(repository).saveVersion(captor.capture());
        assertEquals(4, captor.getValue().version());
        assertEquals(target.definitionJson(), captor.getValue().definitionJson());
        verify(auditPort).record(org.mockito.ArgumentMatchers.eq("template.rollback"),
                org.mockito.ArgumentMatchers.eq(10L), any());
    }

    @Test
    void updatePublishedTemplateRejected() {
        CompressionPlanTemplate template = new CompressionPlanTemplate(10L, 0L, "TENANT",
                "custom-dag", "Custom", "", "published", 1, null, null, null, null, null);
        when(repository.findById(0L, 10L)).thenReturn(Optional.of(template));

        assertThrows(BizException.class, () -> service.update(10L, request("custom-dag")));
    }

    private static CompressionPlanTemplateCreateRequest request(String code) {
        return new CompressionPlanTemplateCreateRequest(code, "Custom", "",
                List.of(new CompressionPlanCreateRequest.Step("a", "TRANSFORM", "gguf", "GGUF",
                                Map.of("x", 1)),
                        new CompressionPlanCreateRequest.Step("b", "REGISTER", null, "REGISTER",
                                Map.of())),
                List.of(new CompressionPlanCreateRequest.Edge("a", "b", "always")),
                new ObjectMapper().createObjectNode().put("source", true));
    }
}
