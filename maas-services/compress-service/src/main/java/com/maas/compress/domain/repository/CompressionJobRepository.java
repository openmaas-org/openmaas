/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.CompressStatus;

import java.util.List;
import java.util.Optional;

/** 压缩任务仓储端口。 */
public interface CompressionJobRepository {

    Optional<CompressionJob> findById(Long id);

    CompressionJob save(CompressionJob job);

    void update(CompressionJob job);

    PageResult<CompressionJob> page(String keyword, CompressMethod method, CompressStatus status,
                                  java.time.LocalDate createdFrom, java.time.LocalDate createdTo,
                                  long page, long size);

    List<CompressionJob> findByStatus(CompressStatus status);
}
