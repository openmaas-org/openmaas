/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

/**
 * 镜像引用解析：本地命名空间（{@code maas/}、{@code public/}）补全 registry 主机，供节点拉取。
 *
 * <p>分层：app/support。引擎部署与作业下发（run_job）共用，避免各写一份导致遗漏。</p>
 */
public final class ImageRefResolver {

    private ImageRefResolver() {
    }

    /**
     * 本地命名空间镜像补全 registry 主机。
     *
     * @param image        镜像引用（可含 tag），如 {@code maas/model-trainer:0.1.0}
     * @param registryHost registry 主机（host[:port]，可含 scheme，可空）
     * @return 限定后的镜像引用；非本地命名空间或 registry 空时原样返回
     */
    public static String qualify(String image, String registryHost) {
        if (image == null || image.isBlank() || registryHost == null || registryHost.isBlank()) {
            return image;
        }
        if (!image.startsWith("public/") && !image.startsWith("maas/")) {
            return image;
        }
        return registryHost.replaceFirst("^https?://", "").replaceAll("/+$", "") + "/" + image;
    }
}
