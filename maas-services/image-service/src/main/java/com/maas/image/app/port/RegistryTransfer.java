/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.port;

import java.util.Optional;

/** 跨 registry 传输（拉取/推送 manifest 与 blob）。分层：app/port。 */
public interface RegistryTransfer {

    /**
     * 解析 tag 对应 digest。
     *
     * @param endpoint registry 端点
     * @param repository 仓库
     * @param reference tag 或 digest
     * @return digest
     */
    Optional<String> resolveDigest(Endpoint endpoint, String repository, String reference);

    /**
     * 读取 manifest。
     *
     * @param endpoint registry 端点
     * @param repository 仓库
     * @param reference tag 或 digest
     * @return manifest
     */
    Optional<Manifest> getManifest(Endpoint endpoint, String repository, String reference);

    /**
     * 读取 blob（小对象，如 config）。
     *
     * @param endpoint registry 端点
     * @param repository 仓库
     * @param digest blob 摘要
     * @return blob
     */
    Optional<byte[]> getBlob(Endpoint endpoint, String repository, String digest);

    /**
     * 流式复制 blob（源 → 目标），校验 digest，支持进度回调；目标已存在则跳过。
     *
     * @param source   源端点
     * @param srcRepo  源仓库
     * @param digest   blob 摘要
     * @param target   目标端点
     * @param dstRepo  目标仓库
     * @param listener 进度监听（可空）
     * @return 是否实际复制（false 表示目标已存在）
     */
    boolean copyBlob(Endpoint source, String srcRepo, String digest, Endpoint target, String dstRepo,
                     BlobProgressListener listener);

    /**
     * blob 是否已存在。
     *
     * @param endpoint registry 端点
     * @param repository 仓库
     * @param digest blob 摘要
     * @return 是否存在
     */
    boolean blobExists(Endpoint endpoint, String repository, String digest);

    /**
     * 推送 blob（monolithic 或分片）。
     *
     * @param endpoint registry 端点
     * @param repository 仓库
     * @param digest blob 摘要
     * @param data blob 字节
     */
    void putBlob(Endpoint endpoint, String repository, String digest, byte[] data);

    /**
     * 删除 manifest/tag（用于覆盖既有 tag；不存在时忽略）。
     *
     * @param endpoint  registry 端点
     * @param repository 仓库
     * @param reference  tag 或 digest
     * @return 是否删除成功
     */
    boolean deleteManifest(Endpoint endpoint, String repository, String reference);

    /**
     * 跨仓库挂载 blob（同 registry 内已存在该 digest 时零拷贝复用）。
     *
     * @param target         目标端点
     * @param repository     目标仓库
     * @param digest         blob 摘要
     * @param fromRepository 来源仓库（已存在该 blob）
     * @return 是否挂载成功
     */
    boolean mountBlob(Endpoint target, String repository, String digest, String fromRepository);

    /**
     * 推送 manifest。
     *
     * @param endpoint registry 端点
     * @param repository 仓库
     * @param reference tag 或 digest
     * @param mediaType 媒体类型
     * @param body manifest 字节
     */
    void putManifest(Endpoint endpoint, String repository, String reference, String mediaType, byte[] body);

    /**
     * registry 端点。
     *
     * @param baseUrl  基础地址（如 http://registry.example.com:15000）
     * @param username 用户名（可空）
     * @param password 密码（可空）
     */
    record Endpoint(String baseUrl, String username, String password) {
    }

    /** blob 进度监听：bytesInBlob 为当前 blob 已复制字节。 */
    @FunctionalInterface
    interface BlobProgressListener {
        /**
         * 进度回调。
         *
         * @param digest      blob 摘要
         * @param bytesInBlob 当前 blob 已复制字节
         */
        void onProgress(String digest, long bytesInBlob);
    }

    /**
     * manifest 结果。
     *
     * @param mediaType 媒体类型
     * @param digest    manifest 摘要
     * @param body      manifest 字节
     */
    record Manifest(String mediaType, String digest, byte[] body) {
    }
}
