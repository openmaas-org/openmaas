/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.port;

import java.util.Map;
import java.util.Set;

/**
 * 镜像仓库客户端（读取 manifest 摘要，用于更新判定与对比展示）。
 *
 * <p>分层：app/port，infrastructure 提供实现。</p>
 */
public interface RegistryClient {

    /**
     * 镜像 manifest 信息。
     *
     * @param image          镜像引用（host:port/repo:tag）
     * @param digest         index/顶层 manifest 摘要（可达时非空）
     * @param platformDigests 平台子清单摘要（键为 "os/arch"，如 "linux/amd64"）
     * @param reachable      registry 是否可达
     */
    record ManifestInfo(String image, String digest, Map<String, String> platformDigests,
                        boolean reachable) {

        /** registry 不可达时的占位信息。 */
        public static ManifestInfo unreachable(String image) {
            return new ManifestInfo(image, null, Map.of(), false);
        }
    }

    /**
     * 查询镜像 manifest 信息（index 摘要 + 平台子清单摘要）。
     *
     * @param image 镜像引用（host:port/repo:tag）
     * @return manifest 信息；不可用时 {@code reachable=false}
     */
    ManifestInfo query(String image);

    /**
     * 查询镜像引用的摘要集合（含 index/manifest 及平台子清单摘要）。
     *
     * @param image 镜像引用（host:port/repo:tag）
     * @return 摘要集合，不可用时为空集
     */
    Set<String> manifestDigests(String image);

    /**
     * 列出镜像仓库中某 repository 的标签（版本）。
     *
     * @param repository 镜像路径（不含 registry 主机）
     * @param registry   registry 主机（host[:port]）
     * @return 标签集合；不可达时为空
     */
    Set<String> listTags(String registry, String repository);
}
