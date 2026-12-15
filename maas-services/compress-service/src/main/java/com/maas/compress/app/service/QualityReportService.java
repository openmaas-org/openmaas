/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.adapter.web.dto.QualityOverviewResponse;
import com.maas.compress.adapter.web.dto.QualityReportImportRequest;
import com.maas.compress.adapter.web.dto.QualityReportResponse;
import com.maas.compress.domain.entity.QualityReport;
import com.maas.compress.domain.repository.QualityReportRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

/**
 * 质量报告快照服务：导入、查询与总览聚合。
 *
 * <p>分层：app。报告只读；源文件仍是事实源。</p>
 */
@Service
public class QualityReportService {

    private static final Logger log = LoggerFactory.getLogger(QualityReportService.class);
    private static final Set<String> SCOPE_TYPES = Set.of("artifact", "job", "global");
    private static final Set<String> REPORT_TYPES = Set.of("overview", "golden", "judge", "gate");

    private final QualityReportRepository repository;
    private final ObjectMapper objectMapper;

    public QualityReportService(QualityReportRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** 导入报告；同 checksum 幂等。 */
    @Transactional
    public QualityReportResponse importReport(QualityReportImportRequest request) {
        String scopeType = requireScopeType(request.scopeType());
        String reportType = requireReportType(request.reportType());
        if (!"global".equals(scopeType) && request.scopeId() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "scopeId 不能为空");
        }
        if (!request.payload().isObject()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "payload 必须是 JSON 对象");
        }
        boolean legacyUnlinked = validateBindings(reportType, request);
        String payload = request.payload().toString();
        String checksum = request.checksum() == null || request.checksum().isBlank()
                ? sha256(payload) : request.checksum();
        Long tenantId = TenantContext.getTenantId();
        QualityReport existing = repository.findByChecksum(tenantId, "compress", scopeType,
                request.scopeId(), reportType, request.profileRef(), checksum).orElse(null);
        if (existing != null) {
            return toResponse(existing);
        }
        QualityReport report = new QualityReport();
        report.setTenantId(tenantId);
        report.setDomain("compress");
        report.setScopeType(scopeType);
        report.setScopeId(request.scopeId());
        report.setReportType(reportType);
        report.setProfileRef(request.profileRef());
        report.setStatus(request.status());
        report.setSchemaVersion(request.schemaVersion());
        report.setSourceUri(request.sourceUri());
        report.setChecksum(checksum);
        report.setEvalSetId(request.evalSetId());
        report.setDatasetChecksum(request.datasetChecksum());
        report.setGoldenReleaseVersion(request.goldenReleaseVersion());
        report.setCalibrationDatasetId(request.calibrationDatasetId());
        report.setCalibrationChecksum(request.calibrationChecksum());
        report.setLegacyUnlinked(legacyUnlinked);
        report.setPayload(payload);
        report.setImportedBy(AuditUser.current());
        report.setImportedAt(OffsetDateTime.now());
        QualityReport saved = repository.save(report);
        log.info("[QUALITY] imported id={} type={} scope={}:{} profile={}",
                saved.getId(), reportType, scopeType, request.scopeId(), request.profileRef());
        return toResponse(saved);
    }

    /** 报告列表。 */
    public List<QualityReportResponse> list(String scopeType, Long scopeId, String reportType,
                                             String profileRef, Integer limit) {
        return repository.list(TenantContext.getTenantId(), "compress", scopeType, scopeId,
                        reportType, profileRef, limit == null ? 50 : limit)
                .stream().map(this::toResponse).toList();
    }

    /** 报告详情。 */
    public QualityReportResponse get(Long id) {
        return repository.findById(TenantContext.getTenantId(), id)
                .map(this::toResponse)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "质量报告不存在: " + id));
    }

    /** 内部使用：读取报告实体（GATE 质量报告联动）。 */
    public QualityReport require(Long id) {
        return repository.findById(TenantContext.getTenantId(), id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "质量报告不存在: " + id));
    }

    /** 总览：最新 gate/judge + golden 列表。 */
    public QualityOverviewResponse overview(String profileRef) {
        QualityReport gate = latest("global", null, "gate", profileRef);
        QualityReport judge = latest("global", null, "judge", profileRef);
        String effectiveProfile = profileRef;
        if (effectiveProfile == null || effectiveProfile.isBlank()) {
            effectiveProfile = gate != null ? gate.getProfileRef()
                    : judge != null ? judge.getProfileRef() : null;
        }
        List<QualityReportResponse> golden = repository.list(TenantContext.getTenantId(), "compress",
                        "artifact", null, "golden", effectiveProfile, 100)
                .stream().map(this::toResponse).toList();
        return new QualityOverviewResponse(effectiveProfile,
                gate == null ? null : toResponse(gate),
                judge == null ? null : toResponse(judge), golden);
    }

    private QualityReport latest(String scopeType, Long scopeId, String reportType, String profileRef) {
        List<QualityReport> rows = repository.list(TenantContext.getTenantId(), "compress",
                scopeType, scopeId, reportType, profileRef, 1);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private QualityReportResponse toResponse(QualityReport report) {
        return new QualityReportResponse(report.getId(), report.getScopeType(), report.getScopeId(),
                report.getReportType(), report.getProfileRef(), report.getStatus(),
                report.getSchemaVersion(), report.getSourceUri(), report.getChecksum(),
                report.getEvalSetId(), report.getDatasetChecksum(), report.getGoldenReleaseVersion(),
                report.getCalibrationDatasetId(), report.getCalibrationChecksum(),
                report.isLegacyUnlinked(), parse(report.getPayload()),
                report.getImportedBy(), report.getImportedAt());
    }

    private JsonNode parse(String payload) {
        try {
            return objectMapper.readTree(payload);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "质量报告 payload 解析失败");
        }
    }

    /** 校验金标/校准绑定字段；旧金标报告允许完全缺省并标记 legacy。 */
    private boolean validateBindings(String reportType, QualityReportImportRequest request) {
        boolean goldenBound = request.evalSetId() != null
                && !isBlank(request.datasetChecksum())
                && !isBlank(request.goldenReleaseVersion());
        boolean goldenEmpty = request.evalSetId() == null
                && isBlank(request.datasetChecksum())
                && isBlank(request.goldenReleaseVersion());
        if ("golden".equals(reportType) && !goldenBound && !goldenEmpty) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "金标报告绑定字段不完整：evalSetId/datasetChecksum/goldenReleaseVersion 需同时提供");
        }
        boolean calibrationEmpty = request.calibrationDatasetId() == null
                && isBlank(request.calibrationChecksum());
        boolean calibrationBound = request.calibrationDatasetId() != null
                && !isBlank(request.calibrationChecksum());
        if (!calibrationEmpty && !calibrationBound) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "校准绑定字段不完整：calibrationDatasetId/calibrationChecksum 需同时提供");
        }
        return "golden".equals(reportType) && !goldenBound;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String requireScopeType(String value) {
        if (!SCOPE_TYPES.contains(value)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法 scopeType: " + value);
        }
        return value;
    }

    private String requireReportType(String value) {
        if (!REPORT_TYPES.contains(value)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法 reportType: " + value);
        }
        return value;
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                out.append(String.format("%02x", b));
            }
            return out.toString();
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "checksum 计算失败");
        }
    }
}
