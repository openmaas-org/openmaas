/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.image.domain.vo.BaseImage;
import com.maas.image.domain.vo.BaseImageListRow;

import java.util.List;
import java.util.Optional;

/** 基础镜像仓储（domain，全局共享）。 */
public interface BaseImageRepository {

    /** 总数。 */
    long count();

    /** 保存。 */
    void save(BaseImage image);

    /** 更新。 */
    void update(BaseImage image);

    /** 仅更新 digest（摘要修复用）。 */
    void updateDigest(Long id, String digest);

    /** 按 ID。 */
    Optional<BaseImage> findById(Long id);

    /** 按名称。 */
    Optional<BaseImage> findByName(String name);

    /** 按仓库路径。 */
    Optional<BaseImage> findByRepository(String repository);

    /** 按仓库 + tag 精确查询（构建列表基础镜像热点链接用）。 */
    Optional<BaseImage> findByRepositoryAndTag(String repository, String tag);

    /** 指定仓库+tag 是否本地可用（依赖就绪判定）。 */
    boolean isLocalAvailable(String repository, String tag);

    /** 批量按 ID 查询。 */
    List<BaseImage> findByIds(java.util.Collection<Long> ids);

    /** 分页（offset/limit，可选关键字/分类）。 */
    List<BaseImage> page(int offset, int limit, String keyword, String category);

    /** 列表行（单表，含冗余统计列）。 */
    List<BaseImageListRow> listRows(int offset, int limit, String keyword, String category);

    /** 更新结构分析冗余列（分层数/分析时间）。 */
    void updateAnalysis(Long id, Integer layerCount, java.time.OffsetDateTime scannedAt);

    /** 更新构件数冗余列。 */
    void updateComponentCount(Long id, int count);

    /** 更新漏洞统计冗余列。 */
    void updateVulnStats(Long id, int vulnCount, String scanStatus);

    /** 更新安全扫描状态冗余列。 */
    void updateContentScan(Long id, String status, java.time.OffsetDateTime at);

    /** 标记数据制品。 */
    void updateArtifact(Long id, boolean artifact);

    /** 计数（可选关键字/分类）。 */
    long count(String keyword, String category);

    /** 更新拉取状态/进度/本地信息。 */
    void updatePullState(Long id, String digest, String localRef, Long sizeBytes, String platformsJson,
                         String pullStatus, String status, long doneBytes, long totalBytes,
                         java.time.OffsetDateTime publishedAt, Boolean localAvailable);

    /** 逻辑删除。 */
    void delete(Long id);

    /** 更新处置（M2-a）。 */
    void updateDisposition(Long id, String disposition, int critical, int high, int medium, int low,
                           String scanStatus, java.time.OffsetDateTime at);

    /** 更新豁免（M2-a）。 */
    void updateWaiver(Long id, boolean waived, String reason, String by, java.time.OffsetDateTime at);

    /** 处置行（展示）。 */
    java.util.Map<String, Object> disposition(Long id);

    /** 按仓库取最新处置（构建闸门）。 */
    java.util.Map<String, Object> dispositionByRepository(String repository);
}
