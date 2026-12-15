/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import java.util.Set;

/**
 * 文件预览辅助：对象键拼接、名称安全校验、二进制嗅探。
 *
 * <p>分层：common-minio。供各域文件预览接口复用。</p>
 */
public final class FilePreviewSupport {

    private static final Set<String> BINARY_EXT = Set.of(
            "parquet", "bin", "pt", "pth", "safetensors", "gguf", "onnx", "zip", "gz", "tar",
            "7z", "rar", "png", "jpg", "jpeg", "gif", "webp", "mp3", "mp4", "wav", "flac",
            "pdf", "npy", "npz", "pkl", "ckpt");

    private FilePreviewSupport() {
    }

    /**
     * 校验并归一化文件名（禁止绝对路径与 `..` 穿越）。
     *
     * @param name 文件名/相对路径
     * @return 归一化名称（去前导 `/`）
     * @throws IllegalArgumentException 非法名称
     */
    public static String sanitizeName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("file name is required");
        }
        String normalized = name.replace('\\', '/').replaceFirst("^/+", "");
        for (String segment : normalized.split("/")) {
            if (segment.equals("..") || segment.isEmpty()) {
                throw new IllegalArgumentException("invalid file name: " + name);
            }
        }
        return normalized;
    }

    /**
     * 拼接对象键：前缀（可空，自动补 `/`）+ 安全名称。
     *
     * @param prefix 键前缀（如 `datasets/tenant-0/1/v1/`）
     * @param name   安全名称
     * @return 完整对象键
     */
    public static String resolveKey(String prefix, String name) {
        String safe = sanitizeName(name);
        if (prefix == null || prefix.isBlank()) {
            return safe;
        }
        return prefix.endsWith("/") ? prefix + safe : prefix + "/" + safe;
    }

    /**
     * 二进制嗅探：含 NUL 字节或扩展名在二进制集合中。
     *
     * @param head 首片字节（可空）
     * @param name 文件名
     * @return 是否二进制
     */
    public static boolean looksBinary(byte[] head, String name) {
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot >= 0) {
                String ext = name.substring(dot + 1).toLowerCase();
                if (BINARY_EXT.contains(ext)) {
                    return true;
                }
            }
        }
        if (head == null) {
            return false;
        }
        for (byte b : head) {
            if (b == 0) {
                return true;
            }
        }
        return false;
    }
}
