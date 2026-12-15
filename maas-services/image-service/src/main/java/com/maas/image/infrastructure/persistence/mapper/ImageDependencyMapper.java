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

/** 镜像依赖注册 Mapper（M2-c）。 */
@Mapper
public interface ImageDependencyMapper {

    /** 注册一条依赖。 */
    @Insert("INSERT INTO image.image_dependency (id, tenant_id, artifact_id, build_id, spec_id, spec_json, "
            + "output_repository, output_tag, base_repository, base_digest, created_at) VALUES "
            + "(#{id}, #{tenantId}, #{artifactId}, #{buildId}, #{specId}, #{specJson}, #{outputRepository}, "
            + "#{outputTag}, #{baseRepository}, #{baseDigest}, now())")
    int insert(@Param("id") Long id, @Param("tenantId") Long tenantId, @Param("artifactId") Long artifactId,
               @Param("buildId") Long buildId, @Param("specId") Long specId, @Param("specJson") String specJson,
               @Param("outputRepository") String outputRepository, @Param("outputTag") String outputTag,
               @Param("baseRepository") String baseRepository, @Param("baseDigest") String baseDigest);

    /** 指定底座仓库的依赖（按产物去重，保留最新一条）。 */
    @Select("SELECT DISTINCT ON (output_repository, output_tag) id, artifact_id AS artifactId, "
            + "build_id AS buildId, spec_id AS specId, spec_json AS specJson, output_repository AS outputRepository, "
            + "output_tag AS outputTag, base_repository AS baseRepository, base_digest AS baseDigest, "
            + "created_at AS createdAt FROM image.image_dependency WHERE base_repository=#{repository} "
            + "ORDER BY output_repository, output_tag, id DESC")
    List<Map<String, Object>> listByBaseRepository(@Param("repository") String repository);
}
