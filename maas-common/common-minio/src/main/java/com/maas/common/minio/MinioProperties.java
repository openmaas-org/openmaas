/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MinIO 兼容对象存储（Silo）配置项（前缀 {@code maas.minio}）。
 *
 * <p>分层：common-minio。endpoint 可带 scheme（如 http://localhost:9000）。</p>
 */
@ConfigurationProperties(prefix = "maas.minio")
public class MinioProperties {

    /** 对象存储（Silo，MinIO 兼容）地址，如 http://localhost:9000。 */
    private String endpoint = "http://localhost:9000";

    /** 对外可达地址（浏览器直传预签名用），如 http://minio.example.com:19000；空=同 endpoint。 */
    private String publicEndpoint = "";

    /** 访问密钥（AK）。 */
    private String accessKey = "";

    /** 密钥（SK）。 */
    private String secretKey = "";

    /** 是否启用 HTTPS；endpoint 已带 scheme 时以 scheme 为准。 */
    private boolean secure = false;

    /** 默认桶名（业务可覆盖）。 */
    private String bucket = "maas-models";

    /** 对象存储区域；显式配置可避免预签名时回源查询 bucket region。 */
    private String region = "us-east-1";

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getPublicEndpoint() {
        return publicEndpoint;
    }

    public void setPublicEndpoint(String publicEndpoint) {
        this.publicEndpoint = publicEndpoint;
    }

    public String getAccessKey() {
        return accessKey;
    }

    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public boolean isSecure() {
        return secure;
    }

    public void setSecure(boolean secure) {
        this.secure = secure;
    }

    public String getBucket() {
        return bucket;
    }

    public void setBucket(String bucket) {
        this.bucket = bucket;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }
}
