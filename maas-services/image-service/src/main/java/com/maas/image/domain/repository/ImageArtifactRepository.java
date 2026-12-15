/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.image.domain.vo.BuildArtifactView;
import com.maas.image.domain.vo.ImageArtifactDetail;
import com.maas.image.domain.vo.ImageArtifactView;

/** 镜像产物仓储（domain）。 */
public interface ImageArtifactRepository {

    /** 保存产物。 */
    Long save(Long buildId, String repository, String tag, String digest, String platformsJson, Long sizeBytes,
              String labelsJson, String sbomJson, String scanJson, String signature);

    /** 分页。 */
    PageResult<ImageArtifactView> page(long page, long size);

    /** 分页（关键词/排序/时间/构建过滤）。 */
    PageResult<ImageArtifactView> page(String keyword, String sort, java.time.OffsetDateTime from,
                                       java.time.OffsetDateTime to, Long buildId, long page, long size);

    /** 按 ID 查询详情。 */
    java.util.Optional<ImageArtifactDetail> findById(Long id);

    /** 按构建 ID 查询产物（最近一条）。 */
    java.util.Optional<BuildArtifactView> findByBuildId(Long buildId);

    /** 按（仓库,摘要,tag）查询产物：唯一键语义，用于迟到结果去重（同一镜像被多次构建）。 */
    java.util.Optional<BuildArtifactView> findByRepoDigestTag(String repository, String digest, String tag);

    /** 按（仓库,tag）解析最近产物（热点链接定位镜像详情；tag 可空=该仓库最新）。 */
    java.util.Optional<ImageArtifactView> resolveByRepoTag(String repository, String tag);

    /** 更新安全信息（SBOM/扫描，保留签名）。 */
    void updateSecurity(Long id, String sbomJson, String scanJson);

    /** 逻辑删除。 */
    void delete(Long id);

    /**
     * 列出早于 N 天的产物（GC）。
     *
     * @param days 保留天数
     * @return 过期产物视图（含 repository/digest）
     */
    java.util.List<ImageArtifactView> findExpiredBefore(int days);

    /** 列出全部产物（完整视图；包含 SBOM/扫描大字段，慎用）。 */
    java.util.List<ImageArtifactView> listAll();

    /** 列出产物摘要（仅 id/repository/tag/digest/大小/时间，供 GC/清理/修复使用）。 */
    java.util.List<ImageArtifactView> listSummaries();

    /** 更新 digest（摘要修复用）。 */
    void updateDigest(Long id, String digest);

    /** 更新处置（M2-a：disposition/严重度计数/扫描状态）。 */
    void updateDisposition(Long id, String disposition, int critical, int high, int medium, int low,
                           String scanStatus, java.time.OffsetDateTime at);

    /** 更新豁免（M2-a）。 */
    void updateWaiver(Long id, boolean waived, String reason, String by, java.time.OffsetDateTime at);

    /** 处置行（展示）。 */
    java.util.Map<String, Object> disposition(Long id);

    /** 被阻断且未豁免的产物（治理清单）。 */
    java.util.List<java.util.Map<String, Object>> blocked();
}
