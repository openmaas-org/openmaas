/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.file.storage;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.common.minio.StoragePathSupport;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 三域存储前缀解析：由实体 ID 解析对象存储前缀（s3://bucket/key）。 */
@Component
public class StorageResolver {

    private final JdbcTemplate jdbc;
    private final MinioTemplate minio;

    public StorageResolver(JdbcTemplate jdbc, MinioTemplate minio) {
        this.jdbc = jdbc;
        this.minio = minio;
    }

    /**
     * 解析对象前缀 URI。
     *
     * @param domain 域：base-model | dataset | artifact
     * @param id     实体 ID
     * @return s3://bucket/prefix/
     */
    public String resolveUri(String domain, long id) {
        String sql = switch (domain) {
            case "base-model" -> "SELECT model_uri FROM base_model.base_model WHERE id=? AND deleted=0";
            case "dataset" -> "SELECT storage_uri FROM dataset.dataset WHERE id=? AND deleted=0";
            case "artifact" -> "SELECT storage_uri FROM artifact.model_artifact WHERE id=? AND deleted=0";
            default -> throw new BizException(ErrorCode.INVALID_PARAM, "未知域: " + domain);
        };
        var list = jdbc.queryForList(sql, String.class, id);
        if (list.isEmpty() || list.get(0) == null || list.get(0).isBlank()) {
            throw new BizException(ErrorCode.NOT_FOUND, "对象不存在: " + domain + "/" + id);
        }
        return StoragePathSupport.directoryBase(minio, list.get(0));
    }

    /**
     * 解析“前缀 + 文件名”的对象 key。
     *
     * @param domain 域
     * @param id     实体 ID
     * @param name   文件名（相对前缀）
     * @return [bucket, objectKey]
     */
    public String[] resolveObject(String domain, long id, String name) {
        String uri = resolveUri(domain, id);
        String prefix = uri.startsWith("s3://") ? uri.substring(5) : uri;
        int slash = prefix.indexOf('/');
        String bucket = prefix.substring(0, slash);
        String base = prefix.substring(slash + 1);
        String safe = name == null ? "" : name.replace("..", "").replaceAll("^/+", "");
        return new String[]{bucket, base + safe};
    }
}
