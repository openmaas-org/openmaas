/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.service;

import com.maas.basemodel.app.support.ModelAssetEventPort;
import com.maas.basemodel.domain.entity.ModelAssetVariant;
import com.maas.basemodel.domain.repository.ModelAssetVariantRepository;
import com.maas.basemodel.domain.vo.AssetVariantStatus;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

/**
 * 变体合规人工确认：warn 放行（ack）或拒绝（block）。
 *
 * <p>分层：app。CAS 更新 + 事件；仅 WARN/BLOCKED/QUARANTINED 可确认。</p>
 */
@Service
public class ModelAssetComplianceService {

    private static final Logger log = LoggerFactory.getLogger(ModelAssetComplianceService.class);
    private static final int CAS_ATTEMPTS = 3;

    private final ModelAssetVariantRepository repository;
    private final ModelAssetEventPort eventPort;
    private final ModelAssetScanService scanService;

    public ModelAssetComplianceService(ModelAssetVariantRepository repository,
                                       ModelAssetEventPort eventPort,
                                       ModelAssetScanService scanService) {
        this.repository = repository;
        this.eventPort = eventPort;
        this.scanService = scanService;
    }

    /**
     * 人工确认：approved=true → ready/allow；false → blocked/block。
     *
     * @param id           变体 ID
     * @param approved     是否放行
     * @param note         备注
     * @param operatorId   操作人 ID（可空）
     * @param operatorName 操作人名称
     * @return 更新后的变体
     */
    @Transactional
    public ModelAssetVariant ack(long id, boolean approved, String note,
                                 Long operatorId, String operatorName) {
        for (int attempt = 1; attempt <= CAS_ATTEMPTS; attempt++) {
            ModelAssetVariant v = repository.findById(id)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "变体不存在: " + id));
            AssetVariantStatus from = v.getStatus();
            if (from == AssetVariantStatus.READY && approved) {
                return v;
            }
            if (from != AssetVariantStatus.WARN && from != AssetVariantStatus.BLOCKED
                    && from != AssetVariantStatus.QUARANTINED) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "当前状态不可确认: " + (from == null ? null : from.wire()));
            }
            AssetVariantStatus to = approved ? AssetVariantStatus.READY : AssetVariantStatus.BLOCKED;
            java.util.Map<String, Object> sets = new java.util.LinkedHashMap<>();
            sets.put("status", to.wire());
            sets.put("disposition", approved ? "allow" : "block");
            sets.put("acked_at", OffsetDateTime.now());
            sets.put("acked_by", operatorId);
            sets.put("ack_note", note);
            int rows = repository.casUpdate(id, from.wire(), version(v), sets);
            if (rows == 1) {
                eventPort.append(null, v.getVariant(), approved ? "ack_approved" : "ack_rejected",
                        from.wire(), to.wire(), operatorName, note);
                log.info("[ASSET ACK] variant={} approved={} by={}", v.getVariant(), approved,
                        operatorName);
                return repository.findById(id).orElse(v);
            }
            log.debug("[ASSET ACK CAS] conflict variant={} attempt={}", id, attempt);
        }
        throw new BizException(ErrorCode.INVALID_PARAM, "变体状态冲突，请重试: " + id);
    }

    private static int version(ModelAssetVariant v) {
        return v.getVersion() == null ? 0 : v.getVersion();
    }

    /**
     * 人工重扫：blocked/quarantined → scanning，并触发新的扫描任务。
     *
     * @param id           变体 ID
     * @param operatorName 操作人
     * @return 更新后的变体
     */
    @Transactional
    public ModelAssetVariant rescan(long id, String operatorName) {
        for (int attempt = 1; attempt <= CAS_ATTEMPTS; attempt++) {
            ModelAssetVariant v = repository.findById(id)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "变体不存在: " + id));
            AssetVariantStatus from = v.getStatus();
            if (from == null || from == AssetVariantStatus.ABANDONED
                    || from == AssetVariantStatus.PULLED || from == AssetVariantStatus.SCANNING
                    || from == AssetVariantStatus.VERIFYING || from == AssetVariantStatus.METADATA_EXTRACTING
                    || from == AssetVariantStatus.COMPLIANCE_CHECKING) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "当前状态不可重扫: " + (from == null ? null : from.wire()));
            }
            java.util.Map<String, Object> sets = new java.util.LinkedHashMap<>();
            sets.put("status", AssetVariantStatus.SCANNING.wire());
            sets.put("disposition", "allow");
            clearAck(sets);
            if (repository.casUpdate(id, from.wire(), version(v), sets) == 1) {
                eventPort.append(null, v.getVariant(), "rescan", from.wire(),
                        AssetVariantStatus.SCANNING.wire(), operatorName, "manual rescan");
                scanService.trigger(v.getBaseModelId(), v.getRevision(), v.getStoragePrefix());
                log.info("[ASSET RESCAN] variant={} by={}", v.getVariant(), operatorName);
                return repository.findById(id).orElse(v);
            }
        }
        throw new BizException(ErrorCode.INVALID_PARAM, "变体状态冲突，请重试: " + id);
    }

    /**
     * 永久禁用：blocked/quarantined/warn/failed → abandoned。
     *
     * @param id           变体 ID
     * @param operatorName 操作人
     * @return 更新后的变体
     */
    @Transactional
    public ModelAssetVariant abandon(long id, String operatorName) {
        for (int attempt = 1; attempt <= CAS_ATTEMPTS; attempt++) {
            ModelAssetVariant v = repository.findById(id)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "变体不存在: " + id));
            AssetVariantStatus from = v.getStatus();
            if (from == AssetVariantStatus.READY || from == AssetVariantStatus.ABANDONED) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "当前状态不可禁用: " + (from == null ? null : from.wire()));
            }
            java.util.Map<String, Object> sets = new java.util.LinkedHashMap<>();
            sets.put("status", AssetVariantStatus.ABANDONED.wire());
            sets.put("disposition", "block");
            if (repository.casUpdate(id, from.wire(), version(v), sets) == 1) {
                eventPort.append(null, v.getVariant(), "abandon", from.wire(),
                        AssetVariantStatus.ABANDONED.wire(), operatorName, "disabled permanently");
                log.info("[ASSET ABANDON] variant={} by={}", v.getVariant(), operatorName);
                return repository.findById(id).orElse(v);
            }
        }
        throw new BizException(ErrorCode.INVALID_PARAM, "变体状态冲突，请重试: " + id);
    }

    private static void clearAck(java.util.Map<String, Object> sets) {
        sets.put("acked_at", null);
        sets.put("acked_by", null);
        sets.put("ack_note", null);
    }
}
