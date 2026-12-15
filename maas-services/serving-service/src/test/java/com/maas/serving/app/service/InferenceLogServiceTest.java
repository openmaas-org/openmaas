/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.app.support.InferenceEventPublisher;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.infrastructure.persistence.mapper.InferenceEndpointLogMapper;
import com.maas.serving.infrastructure.persistence.po.InferenceEndpointLogPO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;

/** 推理日志持久化与实时发布。 */
class InferenceLogServiceTest {

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void appendPersistsAndPublishesNormalizedLog() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        InferenceEndpointLogMapper mapper = Mockito.mock(InferenceEndpointLogMapper.class);
        InferenceEventPublisher events = Mockito.mock(InferenceEventPublisher.class);
        InferenceLogService service = new InferenceLogService(
                repo, new InstanceLogStore(), mapper, events);
        TenantContext.set(7L);

        service.append("123", "warning", "engine ready");

        ArgumentCaptor<InferenceEndpointLogPO> captor =
                ArgumentCaptor.forClass(InferenceEndpointLogPO.class);
        verify(mapper).insert(captor.capture());
        assertEquals(123L, captor.getValue().getEndpointId());
        assertEquals(7L, captor.getValue().getTenantId());
        assertEquals("WARN", captor.getValue().getLevel());
        verify(events).publishLog(any(), anyLong(), anyString(), anyLong(),
                anyString(), anyString(), anyString());
    }
}
