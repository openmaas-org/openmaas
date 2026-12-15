/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.storage;

import com.maas.common.minio.MinioProperties;
import com.maas.common.minio.MinioTemplate;
import com.maas.dataset.domain.port.DatasetFileStorage;
import com.maas.dataset.domain.vo.StoredObject;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 基于 MinIO 的数据集文件存储实现。
 *
 * <p>分层：infrastructure。上传时以 {@link DigestInputStream} 单次读取同时计算 sha256，
 * 避免二次读取大文件。</p>
 */
@Component
public class MinioDatasetFileStorage implements DatasetFileStorage {

    private final MinioTemplate minioTemplate;
    private final MinioProperties properties;

    public MinioDatasetFileStorage(MinioTemplate minioTemplate, MinioProperties properties) {
        this.minioTemplate = minioTemplate;
        this.properties = properties;
    }

    @Override
    public StoredObject store(String objectKey, InputStream data, long size, String contentType) {
        String bucket = properties.getBucket();
        minioTemplate.ensureBucket(bucket);
        DigestInputStream digestStream = new DigestInputStream(data, sha256());
        minioTemplate.putObject(bucket, objectKey, digestStream, size, contentType);
        String checksum = HexFormat.of().formatHex(digestStream.getMessageDigest().digest());
        return new StoredObject("s3://" + bucket + "/" + objectKey, checksum, size);
    }

    @Override
    public InputStream openByUri(String uri) {
        String[] parsed = MinioTemplate.parseUri(uri);
        return minioTemplate.getObject(parsed[0], parsed[1]);
    }

    /** 构造 SHA-256 摘要器。 */
    private MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }
}
