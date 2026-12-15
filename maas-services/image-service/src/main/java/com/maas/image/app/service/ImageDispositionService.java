/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.error.ErrorCode;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ImageDisposition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 镜像处置策略（M2-a）：构建后按严重度阈值/许可证拒绝列表计算 {@link ImageDisposition}，落库并支持豁免。
 *
 * <p>分层：app。默认阈值 critical=block、high=warn、medium/low=allow；许可证命中 deny 列表 → block。</p>
 */
@Service
public class ImageDispositionService {

    private static final Logger log = LoggerFactory.getLogger(ImageDispositionService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 计算：严重度计数 + 处置（纯函数，便于测试）。 */
    public record Result(ImageDisposition disposition, int critical, int high, int medium, int low,
                         String reason, String scanStatus) {
    }

    private final ImageArtifactRepository artifactRepository;
    private final BaseImageRepository baseImageRepository;
    private final Map<String, ImageDisposition> severityPolicy;
    private final ImageDisposition licenseDeny;

    public ImageDispositionService(ImageArtifactRepository artifactRepository,
                                   BaseImageRepository baseImageRepository,
                                   @Value("${maas.image.disposition.critical:block}") String critical,
                                   @Value("${maas.image.disposition.high:warn}") String high,
                                   @Value("${maas.image.disposition.medium:allow}") String medium,
                                   @Value("${maas.image.disposition.low:allow}") String low,
                                   @Value("${maas.image.disposition.license-deny:block}") String licenseDeny) {
        this.artifactRepository = artifactRepository;
        this.baseImageRepository = baseImageRepository;
        this.severityPolicy = Map.of(
                "critical", ImageDisposition.from(critical),
                "high", ImageDisposition.from(high),
                "medium", ImageDisposition.from(medium),
                "low", ImageDisposition.from(low));
        this.licenseDeny = ImageDisposition.from(licenseDeny);
    }

    /** 纯计算：解析 Trivy 报告计数，按策略取最严格处置；许可证拒绝命中 → 叠加处置。 */
    public Result compute(String scanJson, List<ImageComponent> components) {
        int critical = 0;
        int high = 0;
        int medium = 0;
        int low = 0;
        if (scanJson != null && !scanJson.isBlank()) {
            try {
                for (JsonNode r : MAPPER.readTree(scanJson).path("Results")) {
                    for (JsonNode v : r.path("Vulnerabilities")) {
                        String sev = v.path("Severity").asText("").toLowerCase();
                        switch (sev) {
                            case "critical" -> critical++;
                            case "high" -> high++;
                            case "medium" -> medium++;
                            case "low" -> low++;
                            default -> { /* unknown/negligible 不计 */ }
                        }
                    }
                }
            } catch (Exception ex) {  // noqa: BLE001 - 解析失败按 allow 处理，不阻断
                log.warn("[IMAGE DISPOSITION] parse scan json failed: {}", ex.getMessage());
            }
        }
        ImageDisposition disposition = ImageDisposition.ALLOW;
        StringBuilder reason = new StringBuilder();
        disposition = combine(disposition, reason, "critical", critical);
        disposition = combine(disposition, reason, "high", high);
        disposition = combine(disposition, reason, "medium", medium);
        disposition = combine(disposition, reason, "low", low);
        String license = deniedLicense(components);
        if (license != null) {
            disposition = ImageDisposition.strictest(disposition, licenseDeny);
            reason.append("license-deny:").append(license).append(';');
        }
        String scanStatus = disposition == ImageDisposition.ALLOW ? "scanned" : "flagged";
        if (reason.isEmpty()) {
            reason.append("clean");
        }
        return new Result(disposition, critical, high, medium, low, reason.toString(), scanStatus);
    }

    private ImageDisposition combine(ImageDisposition current, StringBuilder reason, String severity, int count) {
        if (count <= 0) {
            return current;
        }
        ImageDisposition action = severityPolicy.getOrDefault(severity, ImageDisposition.ALLOW);
        if (action != ImageDisposition.ALLOW) {
            reason.append(severity).append('=').append(count).append("->").append(action.wire()).append(';');
        }
        return ImageDisposition.strictest(current, action);
    }

    /** 许可证拒绝：命中返回许可证名。 */
    private String deniedLicense(List<ImageComponent> components) {
        if (components == null || licenseDeny == ImageDisposition.ALLOW) {
            return null;
        }
        Set<String> deny = licenseDenyList;
        for (ImageComponent c : components) {
            if (c != null && c.license() != null && !deny.isEmpty()
                    && deny.contains(c.license().toLowerCase())) {
                return c.license();
            }
        }
        return null;
    }

    /** 许可证拒绝列表（Spring 注入覆盖；默认空）。 */
    private java.util.Set<String> licenseDenyList = java.util.Set.of();

    /** 由配置注入拒绝许可证列表（逗号分隔）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDenyLicenses(@Value("${maas.image.scan.deny-licenses:}") String denyLicenses) {
        if (denyLicenses == null || denyLicenses.isBlank()) {
            return;
        }
        java.util.Set<String> set = new java.util.HashSet<>();
        for (String s : denyLicenses.split(",")) {
            if (!s.isBlank()) {
                set.add(s.trim().toLowerCase());
            }
        }
        this.licenseDenyList = set;
    }

    /** 计算并落库（产物/基础镜像）。 */
    public Result apply(String subjectType, Long subjectId, String scanJson, List<ImageComponent> components) {
        Result r = compute(scanJson, components);
        OffsetDateTime now = OffsetDateTime.now();
        if ("artifact".equals(subjectType)) {
            artifactRepository.updateDisposition(subjectId, r.disposition().wire(), r.critical(), r.high(),
                    r.medium(), r.low(), r.scanStatus(), now);
        } else if ("base".equals(subjectType)) {
            baseImageRepository.updateDisposition(subjectId, r.disposition().wire(), r.critical(), r.high(),
                    r.medium(), r.low(), r.scanStatus(), now);
        }
        log.info("[IMAGE DISPOSITION] subject={}/{} disposition={} c/h/m/l={}/{}/{}/{} status={} reason={}",
                subjectType, subjectId, r.disposition().wire(), r.critical(), r.high(), r.medium(), r.low(),
                r.scanStatus(), r.reason());
        return r;
    }

    /** 豁免：将阻断降级为告警（记录原因/人/时间）。 */
    public void waive(String subjectType, Long subjectId, String reason, String actor) {
        OffsetDateTime now = OffsetDateTime.now();
        if ("artifact".equals(subjectType)) {
            artifactRepository.updateWaiver(subjectId, true, reason, actor, now);
        } else if ("base".equals(subjectType)) {
            baseImageRepository.updateWaiver(subjectId, true, reason, actor, now);
        } else {
            throw new BizException(ErrorCode.INVALID_PARAM, "未知 subjectType: " + subjectType);
        }
        log.warn("[IMAGE DISPOSITION] waiver granted subject={}/{} by={} reason={}", subjectType, subjectId,
                actor, reason);
    }

    /** 产物处置行（展示）。 */
    public Map<String, Object> artifactDisposition(Long id) {
        return artifactRepository.disposition(id);
    }

    /** 基础镜像处置行（展示）。 */
    public Map<String, Object> baseDisposition(Long id) {
        return baseImageRepository.disposition(id);
    }

    /** 被阻断且未豁免的产物清单（治理）。 */
    public List<Map<String, Object>> blockedArtifacts() {
        return artifactRepository.blocked();
    }

    /** 构建闸门：基础镜像被阻断且未豁免 → 拒绝新构建。 */
    public void ensureBuildable(String repository) {
        if (repository == null || repository.isBlank()) {
            return;
        }
        Map<String, Object> row = baseImageRepository.dispositionByRepository(repository);
        if (row == null) {
            return;
        }
        ImageDisposition d = ImageDisposition.from(String.valueOf(row.get("disposition")));
        boolean waived = Boolean.TRUE.equals(row.get("waived"));
        if (d.blocking() && !waived) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "基础镜像被处置策略阻断（disposition=" + d.wire() + "）：" + repository + "；请先豁免或更换底座");
        }
    }
}
