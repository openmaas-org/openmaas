/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import com.maas.pipeline.adapter.web.dto.PipelinePreflightResponse;
import com.maas.pipeline.adapter.web.dto.PipelineRunCreateRequest;
import com.maas.pipeline.adapter.web.dto.PipelineRunResponse;
import com.maas.pipeline.adapter.web.dto.PipelineRunStartRequest;
import com.maas.pipeline.adapter.web.dto.PipelineTemplateResponse;
import com.maas.pipeline.adapter.web.dto.PipelineTriggerRequest;
import com.maas.pipeline.adapter.web.dto.PipelineTriggerResponse;
import com.maas.pipeline.domain.entity.PipelineTrigger;
import com.maas.pipeline.domain.repository.PipelineTriggerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 流水线触发服务。
 *
 * <p>分层：app。Cron 由调度器推进；Webhook 通过令牌触发。</p>
 */
@Service
public class PipelineTriggerService {

    private static final Logger log = LoggerFactory.getLogger(PipelineTriggerService.class);

    private final PipelineTriggerRepository repository;
    private final PipelineRunService runService;
    private final PipelinePreflightService preflightService;
    private final PipelineTemplateService templateService;
    private final ObjectMapper objectMapper;

    public PipelineTriggerService(PipelineTriggerRepository repository,
                                  PipelineRunService runService,
                                  PipelinePreflightService preflightService,
                                  PipelineTemplateService templateService,
                                  ObjectMapper objectMapper) {
        this.repository = repository;
        this.runService = runService;
        this.preflightService = preflightService;
        this.templateService = templateService;
        this.objectMapper = objectMapper;
    }

    /** 创建触发器。 */
    @Transactional
    public PipelineTriggerResponse create(PipelineTriggerRequest request) {
        String type = request.type().trim().toUpperCase();
        if (!"CRON".equals(type) && !"WEBHOOK".equals(type)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "type 仅支持 CRON/WEBHOOK");
        }
        Map<String, Object> config = resolveConfig(request);
        PipelineRunCreateRequest runRequest = toRunRequest(config);
        runService.validate(runRequest);
        OffsetDateTime next = null;
        if ("CRON".equals(type)) {
            try {
                next = nextRun(request.cronExpr(), OffsetDateTime.now());
            } catch (Exception ex) {  // noqa: BLE001
                throw new BizException(ErrorCode.INVALID_PARAM, "Cron 表达式不合法");
            }
        }
        PipelineTrigger trigger = new PipelineTrigger();
        trigger.setTenantId(TenantContext.getTenantId());
        trigger.setName(request.name().trim());
        trigger.setTriggerType(type);
        trigger.setCronExpr("CRON".equals(type) ? request.cronExpr().trim() : null);
        trigger.setWebhookToken(UUID.randomUUID().toString().replace("-", ""));
        trigger.setPipelineId(request.pipelineId());
        trigger.setConfigJson(json(config));
        trigger.setEnabled(true);
        trigger.setNextRunAt(next);
        trigger.setCreatedBy(currentUserId());
        return toResponse(repository.save(trigger));
    }

    /** 解析触发器配置：优先引用流水线定义，兼容旧版内联 config。 */
    private Map<String, Object> resolveConfig(PipelineTriggerRequest request) {
        if (request.pipelineId() != null) {
            PipelineTemplateResponse template = templateService.detail(request.pipelineId());
            Map<String, Object> config = new LinkedHashMap<>();
            if (template.configJson() != null && !template.configJson().isBlank()) {
                try {
                    config = objectMapper.readValue(template.configJson(),
                            new TypeReference<LinkedHashMap<String, Object>>() { });
                } catch (Exception ex) {  // noqa: BLE001
                    throw new BizException(ErrorCode.INVALID_PARAM, "流水线配置不合法");
                }
            }
            config.put("pathType", template.pathType());
            if (template.templateKey() != null && !config.containsKey("templateKey")) {
                config.put("templateKey", template.templateKey());
            }
            return config;
        }
        if (request.config() == null || !request.config().containsKey("pathType")) {
            throw new BizException(ErrorCode.INVALID_PARAM, "请选择流水线定义");
        }
        return new LinkedHashMap<>(request.config());
    }

    private PipelineRunCreateRequest toRunRequest(Map<String, Object> config) {
        try {
            return objectMapper.convertValue(config, PipelineRunCreateRequest.class);
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "流水线配置不合法");
        }
    }

    /** 当前租户触发器列表。 */
    public List<PipelineTriggerResponse> list() {
        return repository.list(TenantContext.getTenantId()).stream().map(this::toResponse).toList();
    }

    /** 删除。 */
    @Transactional
    public void delete(Long id) {
        repository.delete(id, TenantContext.getTenantId());
    }

    /** 手动/Webhook 触发。 */
    public Map<String, Object> invoke(PipelineTrigger trigger) {
        try {
            TenantContext.set(trigger.getTenantId());
            UserContext.set(new UserContext("0", "trigger", UserContext.ROLE_PLATFORM_ADMIN,
                    trigger.getTenantId()));
            PipelineRunCreateRequest create = objectMapper.treeToValue(
                    objectMapper.readTree(trigger.getConfigJson()), PipelineRunCreateRequest.class);
            PipelineRunResponse run = runService.create(create);
            PipelinePreflightResponse preflight = preflightService.check(run.runId());
            String status = preflight.status();
            if (!"BLOCK".equals(status)) {
                run = runService.start(run.runId(),
                        new PipelineRunStartRequest(preflight.snapshotId(), true));
                status = run.status();
            }
            return Map.of("runId", run.runId(), "status", status);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[PIPELINE TRIGGER] invoke failed id={}: {}", trigger.getId(), ex.getMessage());
            throw new BizException(ErrorCode.INTERNAL_ERROR, "触发器执行失败: " + ex.getMessage());
        } finally {
            UserContext.clear();
            TenantContext.clear();
        }
    }

    /** Webhook 令牌触发。 */
    public Map<String, Object> invokeByToken(String token) {
        PipelineTrigger trigger = repository.findByToken(token)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "Webhook 触发器不存在"));
        return invoke(trigger);
    }

    /** 到期 Cron 触发器。 */
    public List<PipelineTrigger> due(int limit) {
        return repository.findDue(OffsetDateTime.now(), limit);
    }

    /** 推进触发时间；返回是否抢到本次执行权。 */
    public boolean markFired(PipelineTrigger trigger) {
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime next = nextRun(trigger.getCronExpr(), now);
        boolean claimed = repository.markFired(trigger.getId(), trigger.getNextRunAt(), next, now);
        trigger.setNextRunAt(next);
        trigger.setLastRunAt(now);
        return claimed;
    }

    /** 计算下一次 Cron 时间。 */
    public static OffsetDateTime nextRun(String cron, OffsetDateTime from) {
        CronExpression expression = CronExpression.parse(cron);
        ZonedDateTime zone = from.atZoneSameInstant(ZoneId.systemDefault());
        ZonedDateTime next = expression.next(zone);
        if (next == null) {
            throw new IllegalArgumentException("cron has no next fire time");
        }
        return next.toOffsetDateTime();
    }

    private String json(Map<String, Object> config) {
        try {
            return objectMapper.writeValueAsString(config);
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "config 不合法");
        }
    }

    private static Long currentUserId() {
        UserContext context = UserContext.get();
        if (context == null || context.getUserId() == null) {
            return null;
        }
        try {
            return Long.parseLong(context.getUserId());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private PipelineTriggerResponse toResponse(PipelineTrigger t) {
        return new PipelineTriggerResponse(t.getId(), t.getName(), t.getTriggerType(),
                t.getCronExpr(), t.getWebhookToken(), t.getPipelineId(), t.getConfigJson(), t.isEnabled(),
                t.getNextRunAt(), t.getLastRunAt(), t.getCreatedAt(), null);
    }
}
