/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import com.maas.common.core.tenant.TenantContext;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.vo.BuildArtifactView;
import com.maas.image.domain.vo.ImageArtifactDetail;
import com.maas.image.domain.vo.ImageArtifactView;
import com.maas.image.infrastructure.persistence.mapper.ImageArtifactMapper;
import com.maas.image.infrastructure.persistence.po.ImageArtifactPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 镜像产物仓储实现。 */
@Repository
public class ImageArtifactRepositoryImpl implements ImageArtifactRepository {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ImageArtifactMapper mapper;

    public ImageArtifactRepositoryImpl(ImageArtifactMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Long save(Long buildId, String repository, String tag, String digest, String platformsJson,
                     Long sizeBytes, String labelsJson, String sbomJson, String scanJson, String signature) {
        ImageArtifactPO po = new ImageArtifactPO();
        po.setTenantId(TenantContext.getTenantId());
        po.setBuildId(buildId);
        po.setRepository(repository);
        po.setTag(tag);
        po.setDigest(digest);
        po.setPlatformsJson(platformsJson);
        po.setSizeBytes(sizeBytes);
        po.setLabelsJson(labelsJson);
        po.setSbomJson(sbomJson);
        po.setScanJson(scanJson);
        po.setSignature(signature);
        po.setBuiltAt(OffsetDateTime.now());
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
        return po.getId();
    }

    @Override
    public PageResult<ImageArtifactView> page(long page, long size) {
        QueryWrapper<ImageArtifactPO> q = new QueryWrapper<>();
        q.orderByDesc("id");
        Page<ImageArtifactPO> result = mapper.selectPage(new Page<>(page, size), q);
        List<ImageArtifactView> records = result.getRecords().stream().map(this::toView).toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public PageResult<ImageArtifactView> page(String keyword, String sort, OffsetDateTime from,
                                              OffsetDateTime to, Long buildId, long page, long size) {
        QueryWrapper<ImageArtifactPO> q = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String kw = SearchText.contains(keyword);
            q.and(kw != null, w -> w.apply("repository ILIKE {0}", kw)
                    .or().apply("digest ILIKE {0}", kw));
        }
        if (from != null) {
            q.ge("built_at", from);
        }
        if (to != null) {
            q.le("built_at", to);
        }
        if (buildId != null) {
            q.eq("build_id", buildId);
        }
        if ("size".equalsIgnoreCase(sort)) {
            q.orderByDesc("size_bytes");
        } else {
            q.orderByDesc("built_at");
        }
        Page<ImageArtifactPO> result = mapper.selectPage(new Page<>(page, size), q);
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(),
                result.getRecords().stream().map(this::toView).toList());
    }

    @Override
    public Optional<ImageArtifactDetail> findById(Long id) {
        ImageArtifactPO po = mapper.selectById(id);
        if (po == null) {
            return Optional.empty();
        }
        return Optional.of(new ImageArtifactDetail(po.getId(), po.getBuildId(), po.getRepository(),
                po.getDigest(), po.getSizeBytes(), po.getBuiltAt(), po.getSbomJson(), po.getScanJson(),
                po.getSignature(), po.getTag()));
    }

    @Override
    public Optional<BuildArtifactView> findByBuildId(Long buildId) {
        QueryWrapper<ImageArtifactPO> q = new QueryWrapper<>();
        q.eq("build_id", buildId).orderByDesc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(po -> new BuildArtifactView(po.getId(),
                po.getRepository(), po.getDigest(), po.getSizeBytes(), po.getPlatformsJson(), po.getTag()));
    }

    @Override
    public Optional<BuildArtifactView> findByRepoDigestTag(String repository, String digest, String tag) {
        QueryWrapper<ImageArtifactPO> q = new QueryWrapper<>();
        q.eq("repository", repository).eq("digest", digest).eq("tag", tag).orderByDesc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(po -> new BuildArtifactView(po.getId(),
                po.getRepository(), po.getDigest(), po.getSizeBytes(), po.getPlatformsJson(), po.getTag()));
    }

    @Override
    public java.util.Optional<ImageArtifactView> resolveByRepoTag(String repository, String tag) {
        com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<ImageArtifactPO> q =
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<>();
        q.eq("repository", repository).eq("deleted", 0);
        if (tag != null && !tag.isBlank()) {
            q.eq("tag", tag);
        }
        q.orderByDesc("id").last("limit 1");
        var hit = mapper.selectList(q).stream().findFirst();
        if (hit.isEmpty() && repository != null && !repository.isBlank()) {
            // 兜底：调用方可能只给仓库路径（无 registry 主机前缀），按后缀匹配
            com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<ImageArtifactPO> q2 =
                    new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<>();
            q2.eq("deleted", 0).apply("repository LIKE {0}", "%/" + repository);
            if (tag != null && !tag.isBlank()) {
                q2.eq("tag", tag);
            }
            q2.orderByDesc("id").last("limit 1");
            hit = mapper.selectList(q2).stream().findFirst();
        }
        return hit.map(po -> new ImageArtifactView(po.getId(), po.getBuildId(), po.getRepository(),
                po.getDigest(), po.getSizeBytes(), po.getBuiltAt(), false, false, 0, 0, 0, 0, 0,
                po.getTag()));
    }

    @Override
    public void updateSecurity(Long id, String sbomJson, String scanJson) {
        com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<ImageArtifactPO> w =
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<>();
        w.eq("id", id).set("sbom_json", sbomJson).set("scan_json", scanJson);
        mapper.update(null, w);
    }

    @Override
    public void delete(Long id) {
        mapper.deleteById(id);
    }

    @Override
    public List<ImageArtifactView> findExpiredBefore(int days) {
        QueryWrapper<ImageArtifactPO> q = summaryQuery();
        q.isNotNull("built_at").lt("built_at", OffsetDateTime.now().minusDays(Math.max(1, days)));
        return mapper.selectList(q).stream().map(this::toView).toList();
    }

    @Override
    public List<ImageArtifactView> listSummaries() {
        return mapper.selectList(summaryQuery().orderByAsc("id")).stream().map(this::toView).toList();
    }

    /** 只取摘要列，避免把 SBOM/扫描大字段整体载入内存。 */
    private QueryWrapper<ImageArtifactPO> summaryQuery() {
        QueryWrapper<ImageArtifactPO> q = new QueryWrapper<>();
        q.select("id", "repository", "tag", "digest", "size_bytes", "built_at", "created_at");
        return q;
    }

    /** 转换为视图并解析安全摘要。 */
    private ImageArtifactView toView(ImageArtifactPO po) {
        int[] sev = parseSeverities(po.getScanJson());
        int components = parseComponentCount(po.getSbomJson());
        boolean sbom = po.getSbomJson() != null && !po.getSbomJson().isBlank();
        return new ImageArtifactView(po.getId(), po.getBuildId(), po.getRepository(), po.getDigest(),
                po.getSizeBytes(), po.getBuiltAt(), po.getSignature() != null && !po.getSignature().isBlank(),
                sbom, components, sev[0], sev[1], sev[2], sev[3], po.getTag());
    }

    /** 解析 trivy 扫描结果严重级别计数（critical/high/medium/low）。 */
    private int[] parseSeverities(String scanJson) {
        int[] counts = new int[4];
        if (scanJson == null || scanJson.isBlank()) {
            return counts;
        }
        try {
            for (JsonNode result : MAPPER.readTree(scanJson).path("Results")) {
                for (JsonNode vuln : result.path("Vulnerabilities")) {
                    switch (vuln.path("Severity").asText("")) {
                        case "CRITICAL" -> counts[0]++;
                        case "HIGH" -> counts[1]++;
                        case "MEDIUM" -> counts[2]++;
                        case "LOW" -> counts[3]++;
                        default -> {
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // 扫描结果解析失败不阻断列表
        }
        return counts;
    }

    /** 解析 CycloneDX SBOM 组件数。 */
    private int parseComponentCount(String sbomJson) {
        if (sbomJson == null || sbomJson.isBlank()) {
            return 0;
        }
        try {
            return MAPPER.readTree(sbomJson).path("components").size();
        } catch (Exception ignored) {
            return 0;
        }
    }

    @Override
    public List<ImageArtifactView> listAll() {
        QueryWrapper<ImageArtifactPO> q = new QueryWrapper<>();
        q.orderByAsc("id");
        return mapper.selectList(q).stream().map(this::toView).toList();
    }

    @Override
    public void updateDigest(Long id, String digest) {
        mapper.update(null, new UpdateWrapper<ImageArtifactPO>().eq("id", id).set("digest", digest));
    }

    @Override
    public void updateDisposition(Long id, String disposition, int critical, int high, int medium, int low,
                                  String scanStatus, java.time.OffsetDateTime at) {
        mapper.updateDisposition(id, disposition, critical, high, medium, low, scanStatus, at);
    }

    @Override
    public void updateWaiver(Long id, boolean waived, String reason, String by, java.time.OffsetDateTime at) {
        mapper.updateWaiver(id, waived, reason, by, at);
    }

    @Override
    public java.util.Map<String, Object> disposition(Long id) {
        return mapper.dispositionRow(id);
    }

    @Override
    public java.util.List<java.util.Map<String, Object>> blocked() {
        return mapper.blockedArtifacts();
    }
}
