/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.training.domain.entity.PipelineRunArchive;
import com.maas.training.domain.repository.PipelineRunArchiveRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流水线运行归档服务。
 *
 * <p>分层：app。保存完整运行 JSON，供 Redis TTL 过期后审计。</p>
 */
@Service
public class PipelineRunArchiveService {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() { };

    private final PipelineRunArchiveRepository repository;
    private final ObjectMapper objectMapper;

    public PipelineRunArchiveService(PipelineRunArchiveRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** 幂等归档。 */
    @Transactional
    public Map<String, Object> archive(Map<String, Object> payload) {
        String runId = text(payload.get("runId"));
        if (runId == null) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM, "runId is required");
        }
        PipelineRunArchive row = new PipelineRunArchive();
        row.setRunId(runId);
        row.setStatus(text(payload.get("status")));
        try {
            row.setPayloadJson(objectMapper.writeValueAsString(payload));
        } catch (Exception ex) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM, "invalid payload");
        }
        repository.upsert(TenantContext.getTenantId(), row);
        return payload;
    }

    /** 归档列表。 */
    public List<Map<String, Object>> list(int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (PipelineRunArchive row : repository.list(limit)) {
            Map<String, Object> item = read(row);
            item.put("archivedAt", row.getUpdatedAt() == null ? null : row.getUpdatedAt().toString());
            out.add(item);
        }
        return out;
    }

    /** 归档详情。 */
    public Map<String, Object> detail(String runId) {
        PipelineRunArchive row = repository.find(runId).orElseThrow(() ->
                new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.NOT_FOUND, "归档不存在"));
        return read(row);
    }

    private Map<String, Object> read(PipelineRunArchive row) {
        try {
            return new LinkedHashMap<>(objectMapper.readValue(row.getPayloadJson(), MAP));
        } catch (Exception ex) {
            return new LinkedHashMap<>(Map.of("runId", row.getRunId(), "status", row.getStatus()));
        }
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }
}
