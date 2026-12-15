/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/** 镜像产物索引 Mapper（M2-b）。 */
@Mapper
public interface ImageIndexMapper {

    /** 读取产物元数据（供归档：镜像/标签/digest/labels/扫描/disposition）。 */
    @Select("SELECT id, repository, tag, digest, platforms_json AS platformsJson, labels_json AS labelsJson, "
            + "size_bytes AS sizeBytes, sbom_json AS sbomJson, scan_json AS scanJson, built_at AS builtAt, "
            + "disposition, critical_count AS critical, high_count AS high, medium_count AS medium, "
            + "low_count AS low FROM image.image_artifact WHERE id=#{id} AND deleted=0")
    Map<String, Object> artifactMeta(@Param("id") Long id);

    /** 归档索引写入（按 artifactId 幂等覆盖）。 */
    @Insert("INSERT INTO image.image_index (id, tenant_id, artifact_id, role, vendor, repository, tag, digest, "
            + "platforms_json, size_bytes, manifest_key, sbom_key, scan_key, meta_key, disposition, "
            + "critical_count, high_count, medium_count, low_count, built_at, created_at) VALUES "
            + "(#{id}, #{tenantId}, #{artifactId}, #{role}, #{vendor}, #{repository}, #{tag}, #{digest}, "
            + "#{platformsJson}, #{sizeBytes}, #{manifestKey}, #{sbomKey}, #{scanKey}, #{metaKey}, #{disposition}, "
            + "#{critical}, #{high}, #{medium}, #{low}, #{builtAt}, now()) "
            + "ON CONFLICT (artifact_id) DO UPDATE SET role=EXCLUDED.role, vendor=EXCLUDED.vendor, "
            + "repository=EXCLUDED.repository, tag=EXCLUDED.tag, digest=EXCLUDED.digest, "
            + "platforms_json=EXCLUDED.platforms_json, size_bytes=EXCLUDED.size_bytes, "
            + "manifest_key=EXCLUDED.manifest_key, sbom_key=EXCLUDED.sbom_key, scan_key=EXCLUDED.scan_key, "
            + "meta_key=EXCLUDED.meta_key, disposition=EXCLUDED.disposition, "
            + "critical_count=EXCLUDED.critical_count, high_count=EXCLUDED.high_count, "
            + "medium_count=EXCLUDED.medium_count, low_count=EXCLUDED.low_count, built_at=EXCLUDED.built_at")
    int upsert(@Param("id") Long id, @Param("tenantId") Long tenantId, @Param("artifactId") Long artifactId,
               @Param("role") String role, @Param("vendor") String vendor, @Param("repository") String repository,
               @Param("tag") String tag, @Param("digest") String digest, @Param("platformsJson") String platformsJson,
               @Param("sizeBytes") Long sizeBytes, @Param("manifestKey") String manifestKey,
               @Param("sbomKey") String sbomKey, @Param("scanKey") String scanKey, @Param("metaKey") String metaKey,
               @Param("disposition") String disposition, @Param("critical") int critical, @Param("high") int high,
               @Param("medium") int medium, @Param("low") int low,
               @Param("builtAt") java.time.OffsetDateTime builtAt);

    /** 检索（可选 role/tag/disposition/keyword）。 */
    /** 检索总数。 */
    @Select("<script>SELECT count(*) FROM image.image_index WHERE deleted=0 "
            + "<if test='role != null and role != \"\"'> AND role=#{role}</if>"
            + "<if test='tag != null and tag != \"\"'> AND tag ILIKE '%'||#{tag}||'%'</if>"
            + "<if test='disposition != null and disposition != \"\"'> AND disposition=#{disposition}</if>"
            + "<if test='keyword != null and keyword != \"\"'> AND (repository ILIKE '%'||#{keyword}||'%' OR tag ILIKE '%'||#{keyword}||'%' OR digest ILIKE '%'||#{keyword}||'%')</if>"
            + "</script>")
    long count(@Param("role") String role, @Param("tag") String tag,
               @Param("disposition") String disposition, @Param("keyword") String keyword);

    /** 检索（可选 role/tag/disposition/keyword）。 */
    @Select("<script>SELECT id, artifact_id AS artifactId, role, vendor, repository, tag, digest, "
            + "size_bytes AS sizeBytes, disposition, critical_count AS critical, high_count AS high, "
            + "medium_count AS medium, low_count AS low, manifest_key AS manifestKey, sbom_key AS sbomKey, "
            + "scan_key AS scanKey, meta_key AS metaKey, built_at AS builtAt "
            + "FROM image.image_index WHERE deleted=0 "
            + "<if test='role != null and role != \"\"'> AND role=#{role}</if>"
            + "<if test='tag != null and tag != \"\"'> AND tag ILIKE '%'||#{tag}||'%'</if>"
            + "<if test='disposition != null and disposition != \"\"'> AND disposition=#{disposition}</if>"
            + "<if test='keyword != null and keyword != \"\"'> AND (repository ILIKE '%'||#{keyword}||'%' OR tag ILIKE '%'||#{keyword}||'%' OR digest ILIKE '%'||#{keyword}||'%')</if>"
            + " ORDER BY built_at DESC NULLS LAST, id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<Map<String, Object>> list(@Param("role") String role, @Param("tag") String tag,
                                   @Param("disposition") String disposition, @Param("keyword") String keyword,
                                   @Param("limit") int limit, @Param("offset") int offset);
}
