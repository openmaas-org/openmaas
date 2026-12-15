/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InstanceStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.Mockito.when;

/** STOPPING 超时置 FAILED。 */
class InferenceStopReaperTest {

    @Test
    void marksStoppingTimeoutFailed() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        com.maas.serving.app.support.InferenceEventPublisher events =
                Mockito.mock(com.maas.serving.app.support.InferenceEventPublisher.class);
        InferenceStopReaper reaper = new InferenceStopReaper(repo, events, 5);

        InferenceInstance instance = new InferenceInstance();
        instance.setId(2L);
        instance.setStatus(InstanceStatus.STOPPING);
        instance.setUpdatedAt(OffsetDateTime.now().minusMinutes(1));
        when(repo.findByStatus(InstanceStatus.STOPPING)).thenReturn(List.of(instance));

        reaper.scan();

        org.junit.jupiter.api.Assertions.assertEquals(InstanceStatus.FAILED, instance.getStatus());
    }
}
