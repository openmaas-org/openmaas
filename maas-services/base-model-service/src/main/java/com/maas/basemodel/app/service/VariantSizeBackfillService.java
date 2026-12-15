/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.service;

import com.maas.basemodel.domain.entity.ModelAssetVariant;
import com.maas.basemodel.domain.repository.ModelAssetVariantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 变体文件大小回填（存量：size_bytes 为空时按扫描报告汇总）。
 *
 * <p>分层：app。逐条读取扫描报告汇总 files[].size 并写回，内存占用低。</p>
 */
@Service
public class VariantSizeBackfillService {

    private static final Logger log = LoggerFactory.getLogger(VariantSizeBackfillService.class);
    private static final int BATCH = 200;
    private static final int MAX_BATCHES = 50;

    private final ModelAssetVariantRepository variantRepository;
    private final ModelAssetScanDetailService scanDetailService;

    public VariantSizeBackfillService(ModelAssetVariantRepository variantRepository,
                                      ModelAssetScanDetailService scanDetailService) {
        this.variantRepository = variantRepository;
        this.scanDetailService = scanDetailService;
    }

    /**
     * 回填变体大小。
     *
     * @return 更新条数
     */
    public int backfill() {
        int updated = 0;
        for (int i = 0; i < MAX_BATCHES; i++) {
            List<ModelAssetVariant> todo = variantRepository.listBySizeNull(BATCH);
            if (todo.isEmpty()) {
                break;
            }
            for (ModelAssetVariant v : todo) {
                try {
                    long size = scanDetailService.sizeBytes(v);
                    v.setSizeBytes(size);
                    variantRepository.update(v);
                    updated++;
                } catch (Exception ex) {  // noqa: BLE001
                    log.warn("[VARIANT SIZE BACKFILL] variant={} failed: {}", v.getId(), ex.getMessage());
                }
            }
        }
        log.info("[VARIANT SIZE BACKFILL] updated={}", updated);
        return updated;
    }
}
