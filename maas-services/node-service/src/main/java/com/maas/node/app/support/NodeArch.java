/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

/** 节点 CPU 架构归一化（platform.machine ↔ registry 平台命名）。 */
public final class NodeArch {

    private NodeArch() {
    }

    /**
     * 归一化为 registry 平台架构名（x86_64→amd64、aarch64→arm64、armv7l→arm）。
     *
     * @param arch 原始架构
     * @return 归一化架构；空输入返回 null
     */
    public static String normalize(String arch) {
        if (arch == null || arch.isBlank()) {
            return null;
        }
        return switch (arch.toLowerCase()) {
            case "x86_64", "amd64" -> "amd64";
            case "aarch64", "arm64", "arm64/v8" -> "arm64";
            case "armv7l", "armv7", "armhf", "armv6l", "armv6" -> "arm";
            case "i386", "i686", "386" -> "386";
            case "ppc64le" -> "ppc64le";
            case "s390x" -> "s390x";
            case "riscv64" -> "riscv64";
            default -> arch.toLowerCase();
        };
    }

    /**
     * 平台集合是否包含架构（支持变体，如 linux/arm64/v8）。
     *
     * @param platforms registry 平台列表（如 linux/amd64）
     * @param arch      归一化架构
     * @return 是否支持
     */
    public static boolean supported(Iterable<String> platforms, String arch) {
        if (platforms == null || arch == null) {
            return true;
        }
        String prefix = "linux/" + arch;
        for (String p : platforms) {
            if (p != null && (p.equals(prefix) || p.startsWith(prefix + "/"))) {
                return true;
            }
        }
        return false;
    }
}
