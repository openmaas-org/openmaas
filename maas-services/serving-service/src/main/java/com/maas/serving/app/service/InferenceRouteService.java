/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.entity.InferenceRoute;
import com.maas.serving.domain.entity.InferenceRouteEvent;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.repository.InferenceRouteEventRepository;
import com.maas.serving.domain.repository.InferenceRouteRepository;
import com.maas.serving.domain.vo.InstanceStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 推理路由服务：创建/权重调整/会话级 sticky 解析。
 *
 * <p>分层：app。1b 先做手动权重，不自动晋级。</p>
 */
@Service
public class InferenceRouteService {

    private static final Logger log = LoggerFactory.getLogger(InferenceRouteService.class);

    private final InferenceRouteRepository routeRepository;
    private final InferenceRouteEventRepository eventRepository;
    private final InferenceInstanceRepository instanceRepository;
    private final ObjectMapper objectMapper;
    private final InferenceRouteAlertNotifier alertNotifier;

    public InferenceRouteService(InferenceRouteRepository routeRepository,
                                 InferenceRouteEventRepository eventRepository,
                                 InferenceInstanceRepository instanceRepository,
                                 ObjectMapper objectMapper,
                                 InferenceRouteAlertNotifier alertNotifier) {
        this.routeRepository = routeRepository;
        this.eventRepository = eventRepository;
        this.instanceRepository = instanceRepository;
        this.objectMapper = objectMapper;
        this.alertNotifier = alertNotifier;
    }

    /** 创建路由。 */
    @Transactional
    public InferenceRoute create(String name, Long stableEndpointId, Long canaryEndpointId,
                                 Integer canaryWeight, String stickyKey, String gatePolicyJson) {
        if (stableEndpointId.equals(canaryEndpointId)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "stable/canary 端点不能相同");
        }
        requireEndpoint(stableEndpointId);
        requireEndpoint(canaryEndpointId);
        InferenceRoute route = new InferenceRoute();
        route.setTenantId(TenantContext.getTenantId());
        route.setName(name);
        route.setStableEndpointId(stableEndpointId);
        route.setCanaryEndpointId(canaryEndpointId);
        int weight = canaryWeight == null ? 0 : Math.max(0, Math.min(100, canaryWeight));
        route.setCanaryWeight(weight);
        route.setStickyKey(stickyKey == null || stickyKey.isBlank() ? "session" : stickyKey);
        route.setStatus(weight == 0 ? "draft" : weight >= 100 ? "production" : "canary");
        route.setGatePolicyJson(gatePolicyJson);
        route.setCreatedBy(AuditUser.current());
        route.setCreatedAt(OffsetDateTime.now());
        route.setUpdatedAt(OffsetDateTime.now());
        InferenceRoute saved = routeRepository.save(route);
        recordEvent(saved, "created", null, saved.getCanaryWeight(), null, saved.getStatus(),
                "route created", null, AuditUser.current());
        log.info("[ROUTE] created id={} stable={} canary={} weight={}",
                saved.getId(), stableEndpointId, canaryEndpointId, saved.getCanaryWeight());
        return saved;
    }

    /** 调整灰度权重。 */
    @Transactional
    public InferenceRoute updateWeight(Long id, int weight) {
        InferenceRoute route = requireRoute(id);
        int fromWeight = route.getCanaryWeight();
        String fromStatus = route.getStatus();
        route.applyWeight(weight);
        route.setApprovedBy(AuditUser.current());
        routeRepository.update(route);
        recordEvent(route, "weight_changed", fromWeight, route.getCanaryWeight(),
                fromStatus, route.getStatus(), "manual weight update", null, AuditUser.current());
        log.info("[ROUTE] weight id={} weight={} status={}", id, route.getCanaryWeight(),
                route.getStatus());
        return route;
    }

    /** 查询路由事件。 */
    public List<InferenceRouteEvent> events(Long id) {
        InferenceRoute route = requireRoute(id);
        return eventRepository.list(route.getTenantId(), route.getId(), 200);
    }

    /** 自动回滚到 stable；由回滚调度器调用。 */
    @Transactional
    public InferenceRoute autoRollback(InferenceRoute route, String reason, String metricsJson) {
        int fromWeight = route.getCanaryWeight();
        String fromStatus = route.getStatus();
        route.applyWeight(0);
        route.setApprovedBy("auto-rollback");
        routeRepository.update(route);
        recordEvent(route, "auto_rollback", fromWeight, 0, fromStatus, route.getStatus(),
                reason, metricsJson, "auto-rollback");
        alertNotifier.rollback(route, "auto_rollback", reason, metricsJson);
        log.warn("[ROUTE] auto-rollback id={} fromWeight={} reason={}", route.getId(),
                fromWeight, reason);
        return route;
    }

    /** 更新门禁/回滚策略。 */
    @Transactional
    public InferenceRoute updatePolicy(Long id, String gatePolicyJson) {
        try {
            JsonNode node = objectMapper.readTree(gatePolicyJson);
            if (node == null || !node.isObject()) {
                throw new BizException(ErrorCode.INVALID_PARAM, "门禁策略必须是 JSON 对象");
            }
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "门禁策略不是合法 JSON");
        }
        InferenceRoute route = requireRoute(id);
        route.setGatePolicyJson(gatePolicyJson);
        routeRepository.update(route);
        recordEvent(route, "policy_changed", route.getCanaryWeight(), route.getCanaryWeight(),
                route.getStatus(), route.getStatus(), "policy updated", gatePolicyJson,
                AuditUser.current());
        return route;
    }

    /** 手动回滚到 stable。 */
    @Transactional
    public InferenceRoute manualRollback(Long id, String reason) {
        InferenceRoute route = requireRoute(id);
        int fromWeight = route.getCanaryWeight();
        String fromStatus = route.getStatus();
        route.applyWeight(0);
        route.setApprovedBy(AuditUser.current());
        routeRepository.update(route);
        String detail = reason == null || reason.isBlank() ? "manual rollback" : reason;
        recordEvent(route, "manual_rollback", fromWeight, 0, fromStatus, route.getStatus(),
                detail, null, AuditUser.current());
        alertNotifier.rollback(route, "manual_rollback", detail, null);
        log.warn("[ROUTE] manual-rollback id={} fromWeight={}", id, fromWeight);
        return route;
    }

    /** 查询路由。 */
    public InferenceRoute get(Long id) {
        return requireRoute(id);
    }

    /** 租户路由列表。 */
    public List<InferenceRoute> list() {
        return routeRepository.list(TenantContext.getTenantId());
    }

    /** 会话级 sticky 解析：同会话稳定命中同一分支。 */
    public ResolveResult resolve(Long id, String sessionId) {
        InferenceRoute route = requireRoute(id);
        if (!route.resolvable()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "路由未启用，请先调整权重");
        }
        if (route.getCanaryWeight() <= 0) {
            return new ResolveResult(route.getStableEndpointId(), "stable", 0);
        }
        if (!isRunning(route.getCanaryEndpointId())) {
            return new ResolveResult(route.getStableEndpointId(), "stable", route.getCanaryWeight());
        }
        if (route.getCanaryWeight() >= 100) {
            return new ResolveResult(route.getCanaryEndpointId(), "canary", 100);
        }
        int bucket = bucket(TenantContext.getTenantId(), sessionId);
        boolean canary = bucket < route.getCanaryWeight();
        return new ResolveResult(canary ? route.getCanaryEndpointId() : route.getStableEndpointId(),
                canary ? "canary" : "stable", route.getCanaryWeight());
    }

    private void recordEvent(InferenceRoute route, String type, Integer fromWeight, Integer toWeight,
                             String fromStatus, String toStatus, String reason, String metricsJson,
                             String operator) {
        InferenceRouteEvent event = new InferenceRouteEvent();
        event.setTenantId(route.getTenantId());
        event.setRouteId(route.getId());
        event.setEventType(type);
        event.setFromWeight(fromWeight);
        event.setToWeight(toWeight);
        event.setFromStatus(fromStatus);
        event.setToStatus(toStatus);
        event.setReason(reason);
        event.setMetricsJson(metricsJson);
        event.setOperator(operator);
        eventRepository.save(event);
    }

    private InferenceRoute requireRoute(Long id) {
        return routeRepository.findById(TenantContext.getTenantId(), id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "推理路由不存在: " + id));
    }

    private InferenceInstance requireEndpoint(Long id) {
        return instanceRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "推理端点不存在: " + id));
    }

    private boolean isRunning(Long id) {
        return instanceRepository.findById(id)
                .map(instance -> instance.getStatus() == InstanceStatus.RUNNING)
                .orElse(false);
    }

    private int bucket(long tenantId, String sessionId) {
        String key = tenantId + ":" + (sessionId == null || sessionId.isBlank() ? "anonymous" : sessionId);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(StandardCharsets.UTF_8));
            int value = ((digest[0] & 0xff) << 24) | ((digest[1] & 0xff) << 16)
                    | ((digest[2] & 0xff) << 8) | (digest[3] & 0xff);
            return Math.floorMod(value, 100);
        } catch (Exception ex) {
            return Math.floorMod(key.hashCode(), 100);
        }
    }

    /** 解析结果。 */
    public record ResolveResult(Long endpointId, String branch, int canaryWeight) {
    }
}
