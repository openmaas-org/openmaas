/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.image.domain.entity.ImageSpecHistory;

import java.util.List;
import java.util.Optional;

/** 规约历史仓储（domain）。 */
public interface ImageSpecHistoryRepository {

    /** 追加版本快照。 */
    ImageSpecHistory append(ImageSpecHistory history);

    /** 按规约列出历史（新→旧）。 */
    List<ImageSpecHistory> listBySpec(Long specId);

    /** 按 ID。 */
    Optional<ImageSpecHistory> findById(Long id);

    /** 批量统计各规约历史版本数（specId → count）。 */
    java.util.Map<Long, Long> countsBySpecIds(java.util.List<Long> specIds);
}
