/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.pipeline.domain.entity.PipelineStageEvent;
import com.maas.pipeline.domain.repository.PipelineEventRepository;
import com.maas.pipeline.domain.vo.PipelineEventType;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 流水线事件服务。
 *
 * <p>分层：app。事件按运行内递增序号写入。</p>
 */
@Service
public class PipelineEventService {

    private final PipelineEventRepository repository;
    private final ObjectMapper objectMapper;

    public PipelineEventService(PipelineEventRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** 追加事件。 */
    public PipelineStageEvent append(String runId, String stageKey,
                                     PipelineEventType type, Map<String, Object> payload, String actor) {
        PipelineStageEvent event = new PipelineStageEvent();
        event.setRunId(runId);
        event.setStageKey(stageKey);
        event.setType(type);
        event.setActor(actor);
        try {
            event.setPayloadJson(payload == null ? null : objectMapper.writeValueAsString(payload));
        } catch (Exception ex) {  // noqa: BLE001
            event.setPayloadJson(null);
        }
        return repository.append(event);
    }

    /** 查询事件。 */
    public List<PipelineStageEvent> listAfter(String runId, long after, int limit) {
        return repository.listAfter(runId, after, limit);
    }
}
