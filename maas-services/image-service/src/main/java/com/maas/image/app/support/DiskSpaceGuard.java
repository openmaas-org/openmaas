/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/** 拉取前磁盘水位校验（安全水位拒绝）。 */
@Component
public class DiskSpaceGuard {

    private final String storagePath;
    private final long minFreeBytes;
    private final int minFreePercent;

    public DiskSpaceGuard(@Value("${maas.image.pull.storage-path:}") String storagePath,
                          @Value("${maas.image.pull.min-free-bytes:5000000000}") long minFreeBytes,
                          @Value("${maas.image.pull.min-free-percent:10}") int minFreePercent) {
        this.storagePath = storagePath;
        this.minFreeBytes = minFreeBytes;
        this.minFreePercent = minFreePercent;
    }

    /**
     * 校验是否有足够空间（扣除安全水位）。
     *
     * @param neededBytes 本次所需字节
     */
    public void require(long neededBytes) {
        if (storagePath == null || storagePath.isBlank() || neededBytes <= 0) {
            return;
        }
        try {
            var store = Files.getFileStore(Path.of(storagePath));
            long usable = store.getUsableSpace();
            long total = store.getTotalSpace();
            long reserve = Math.max(minFreeBytes, total * minFreePercent / 100);
            if (usable - neededBytes < reserve) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "磁盘空间不足：可用 " + mb(usable) + "MB，需要 " + mb(neededBytes)
                                + "MB，安全水位 " + mb(reserve) + "MB");
            }
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            // 无法读取时放行（避免误阻断）
        }
    }

    private long mb(long bytes) {
        return bytes / 1024 / 1024;
    }

    /** 读取磁盘用量（未配置路径返回 null）。 */
    public Usage usage() {
        if (storagePath == null || storagePath.isBlank()) {
            return null;
        }
        try {
            var store = Files.getFileStore(Path.of(storagePath));
            long total = store.getTotalSpace();
            long usable = store.getUsableSpace();
            long used = total - usable;
            double usedPercent = total > 0 ? (double) used / total * 100.0 : 0.0;
            return new Usage(usable, total, usedPercent);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /**
     * 磁盘用量。
     *
     * @param freeBytes   可用字节
     * @param totalBytes  总字节
     * @param usedPercent 已用百分比
     */
    public record Usage(long freeBytes, long totalBytes, double usedPercent) {
    }
}
