/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.port;

import java.util.Optional;

/** 镜像仓库客户端（OCI Registry v2）。分层：app/port。 */
public interface RegistryClient {

    /**
     * 删除镜像 manifest（按 digest）。
     *
     * @param repository 仓库
     * @param digest     摘要
     * @return 是否成功
     */
    boolean deleteManifest(String repository, String digest);

    /**
     * 读取 manifest（tag 或 digest）。
     *
     * @param repository 仓库
     * @param reference  tag 或 digest
     * @return manifest 内容（含 mediaType/digest/body）
     */
    Optional<Manifest> getManifest(String repository, String reference);

    /**
     * 解析 tag 对应的 manifest digest（HEAD）。
     *
     * @param repository 仓库
     * @param reference  tag 或 digest
     * @return digest（sha256:...）
     */
    Optional<String> resolveDigest(String repository, String reference);

    /**
     * 读取 blob（config 或 layer）。
     *
     * @param repository 仓库
     * @param digest     blob 摘要
     * @return blob 字节
     */
    Optional<byte[]> getBlob(String repository, String digest);

    /**
     * manifest 结果。
     *
     * @param mediaType 媒体类型
     * @param digest    manifest 摘要（Docker-Content-Digest）
     * @param body      manifest 原始字节
     */
    record Manifest(String mediaType, String digest, byte[] body) {
    }
}
