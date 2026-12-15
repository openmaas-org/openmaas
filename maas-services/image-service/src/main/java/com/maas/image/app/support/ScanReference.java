/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.maas.image.domain.vo.BaseImage;

/** 扫描引用解析：优先使用本地仓库实际摘要（localRef 的 @sha256），避免上游摘要与镜像不一致。 */
public final class ScanReference {

    private ScanReference() {
    }

    /**
     * 解析扫描引用（localRef 摘要 → digest → tag）。
     *
     * @param image 基础镜像
     * @return 引用；均缺失返回 null
     */
    public static String of(BaseImage image) {
        if (image == null) {
            return null;
        }
        String local = localDigest(image.localRef());
        if (local != null) {
            return local;
        }
        if (image.digest() != null && !image.digest().isBlank()) {
            return image.digest();
        }
        return image.tag() != null && !image.tag().isBlank() ? image.tag() : null;
    }

    /** 从 localRef 提取 @sha256: 摘要。 */
    static String localDigest(String localRef) {
        if (localRef == null) {
            return null;
        }
        int at = localRef.indexOf('@');
        if (at >= 0 && at + 1 < localRef.length()) {
            String d = localRef.substring(at + 1).trim();
            return d.startsWith("sha256:") ? d : null;
        }
        return null;
    }
}
