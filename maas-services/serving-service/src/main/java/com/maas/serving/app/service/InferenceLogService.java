/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.common.mybatis.SearchText;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.app.support.InferenceEventPublisher;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.infrastructure.persistence.mapper.InferenceEndpointLogMapper;
import com.maas.serving.infrastructure.persistence.po.InferenceEndpointLogPO;
import io.swagger.v3.oas.annotations.media.Schema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 推理端点日志：内存热缓存 + DB 持久化 + Redis 实时推送。
 *
 * <p>分层：app。日志内容禁止包含 prompt/回复/密钥；超长内容截断。</p>
 */
@Service
public class InferenceLogService {

    private static final Logger log = LoggerFactory.getLogger(InferenceLogService.class);

    /** 单条日志上限（字符），需容纳 traceback。 */
    private static final int MAX_MESSAGE = 8000;
    /** 单次回放上限。 */
    private static final int MAX_LIMIT = 5000;

    private final InferenceInstanceRepository instanceRepository;
    private final InstanceLogStore logStore;
    private final InferenceEndpointLogMapper mapper;
    private final InferenceEventPublisher eventPublisher;

    public InferenceLogService(InferenceInstanceRepository instanceRepository,
                               InstanceLogStore logStore,
                               InferenceEndpointLogMapper mapper,
                               InferenceEventPublisher eventPublisher) {
        this.instanceRepository = instanceRepository;
        this.logStore = logStore;
        this.mapper = mapper;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 追加一条日志：写内存、落库并发布实时事件。
     *
     * @param taskId  任务 ID（通常等于端点 ID）
     * @param level   级别
     * @param message 内容
     */
    public void append(String taskId, String level, String message) {
        if (taskId == null || message == null || message.isBlank()) {
            return;
        }
        String normalizedLevel = normalizeLevel(level);
        String content = truncate(message);
        logStore.append(taskId, normalizedLevel, content);
        Long endpointId = parseLong(taskId);
        if (endpointId == null) {
            return;
        }
        InferenceEndpointLogPO po = new InferenceEndpointLogPO();
        po.setTenantId(resolveTenant());
        po.setEndpointId(endpointId);
        po.setTaskId(taskId);
        po.setTs(OffsetDateTime.now());
        po.setLevel(normalizedLevel);
        po.setMessage(content);
        try {
            mapper.insert(po);
            eventPublisher.publishLog(po.getId(), endpointId, taskId, po.getTenantId(),
                    po.getLevel(), po.getMessage(), po.getTs().toString());
        } catch (Exception ex) {  // noqa: BLE001 - 日志失败不阻塞任务主流程
            log.warn("[INFER LOG] persist failed endpointId={} error={}", endpointId, ex.getMessage());
            eventPublisher.publishLog(null, endpointId, taskId, resolveTenant(),
                    normalizedLevel, content, OffsetDateTime.now().toString());
        }
    }

    /**
     * 查询端点日志（时间正序）。
     *
     * @param id      端点 ID
     * @param limit   条数上限
     * @param level   级别过滤，可空
     * @param keyword 关键字过滤，可空
     * @return 日志行
     * @throws BizException 端点不存在 40400
     */
    public List<LogLineResponse> list(Long id, int limit, String level, String keyword) {
        if (instanceRepository.findById(id).isEmpty()) {
            throw new BizException(ErrorCode.INFERENCE_ENDPOINT_NOT_FOUND, "推理实例不存在");
        }
        QueryWrapper<InferenceEndpointLogPO> query = new QueryWrapper<>();
        query.eq("endpoint_id", id)
                .eq(level != null && !level.isBlank(), "level", normalizeLevel(level))
                .apply(SearchText.contains(keyword) != null, "message ILIKE {0}", SearchText.contains(keyword))
                .orderByDesc("id")
                .last("limit " + Math.max(1, Math.min(limit, MAX_LIMIT)));
        List<InferenceEndpointLogPO> rows = new ArrayList<>(mapper.selectList(query));
        Collections.reverse(rows);
        return rows.stream()
                .map(po -> new LogLineResponse(po.getId(), po.getTs(), po.getLevel(), po.getMessage()))
                .toList();
    }

    /**
     * 删除某端点的全部日志（端点删除时调用）。
     *
     * @param endpointId 端点 ID
     * @return 删除行数
     */
    public int deleteByEndpoint(Long endpointId) {
        logStore.clear(String.valueOf(endpointId));
        return mapper.delete(new QueryWrapper<InferenceEndpointLogPO>()
                .eq("endpoint_id", endpointId));
    }

    /**
     * 按时间清理过期日志。
     *
     * @param cutoff 截止时间
     * @return 删除行数
     */
    public int cleanupBefore(OffsetDateTime cutoff) {
        return mapper.deleteOlderThan(cutoff);
    }

    /**
     * 清理每端点超出上限的旧日志。
     *
     * @param maxRows 每端点最大行数
     * @return 删除行数
     */
    public int cleanupExcess(int maxRows) {
        return mapper.deleteBeyondPerEndpoint(Math.max(1, maxRows));
    }

    /** 解析端点 ID；非法返回 null（非端点任务不落日志表）。 */
    private static Long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** 租户：WS 消息路由会写入当前上下文；缺失时记录 0 兜底。 */
    private long resolveTenant() {
        return TenantContext.getTenantId();
    }

    /** 级别归一化。 */
    private static String normalizeLevel(String level) {
        if (level == null || level.isBlank()) {
            return "INFO";
        }
        String upper = level.trim().toUpperCase();
        if ("WARNING".equals(upper)) {
            return "WARN";
        }
        if (List.of("DEBUG", "INFO", "WARN", "ERROR").contains(upper)) {
            return upper;
        }
        return "INFO";
    }

    /** 超长截断，保留尾部（traceback 更有价值）。 */
    private static String truncate(String message) {
        return message.length() <= MAX_MESSAGE ? message : message.substring(message.length() - MAX_MESSAGE);
    }

    /**
     * 日志行响应。
     *
     * @param id      日志行 ID（实时事件去重）
     * @param time    时间
     * @param level   级别
     * @param message 内容
     */
    @Schema(description = "推理日志行")
    public record LogLineResponse(
            @Schema(description = "日志行 ID") Long id,
            @Schema(description = "时间") OffsetDateTime time,
            @Schema(description = "级别") String level,
            @Schema(description = "内容") String message) {
    }
}
