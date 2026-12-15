/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import java.util.function.Predicate;

/**
 * 对象存储路径归一化工具。
 *
 * <p>业务表中的 {@code storageUri} / {@code modelUri} 既可能是目录前缀，也可能指向单个对象。
 * 预览、压缩包、Parquet 等能力都以“目录 + 相对文件名”取数，因此需要先统一成目录基准：
 * URI 以 {@code /} 结尾直接视为目录；否则通过 {@code stat} 判断是否精确对象，
 * 精确对象取父目录，普通前缀补 {@code /}。</p>
 */
public final class StoragePathSupport {

    private StoragePathSupport() {
    }

    /**
     * 将存储 URI 归一化为目录基准。
     *
     * @param minio MinIO 客户端（用于判断精确对象是否存在）
     * @param uri   存储 URI，如 {@code s3://bucket/datasets/a/v1/data.parquet}
     * @return 目录基准 URI，如 {@code s3://bucket/datasets/a/v1/}；空值返回 {@code null}
     */
    public static String directoryBase(MinioTemplate minio, String uri) {
        return directoryBase(uri, ref -> {
            try {
                minio.stat(ref[0], ref[1]);
                return true;
            } catch (Exception ex) {
                return false;
            }
        });
    }

    /**
     * 目录基准归一化（可注入对象存在性判断，便于单测）。
     *
     * @param uri    存储 URI
     * @param exists 判断 {@code [bucket, objectKey]} 是否精确存在
     * @return 目录基准 URI；空值返回 {@code null}
     */
    public static String directoryBase(String uri, Predicate<String[]> exists) {
        if (uri == null || uri.isBlank()) {
            return null;
        }
        if (uri.endsWith("/")) {
            return uri;
        }
        try {
            if (exists.test(MinioTemplate.parseUri(uri))) {
                return parent(uri);
            }
        } catch (IllegalArgumentException ignored) {
            // 非法 URI 交给调用方按原有逻辑处理；此处仅补目录分隔符
        }
        return uri + "/";
    }

    /** 取父目录；无父目录时退化为桶根。 */
    private static String parent(String uri) {
        int slash = uri.lastIndexOf('/');
        int bucketStart = uri.indexOf("://") + "://".length();
        if (slash < bucketStart) {
            return uri + "/";
        }
        return uri.substring(0, slash + 1);
    }
}
