/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.image.domain.vo.ScannerResult;

import java.util.Optional;

/** 镜像扫描结果仓储。 */
public interface ScannerResultRepository {

    /** 查询主体最新扫描结果。 */
    Optional<ScannerResult> findBySubject(String subjectType, Long subjectId);

    /** 写入或更新主体扫描结果。 */
    void upsert(ScannerResult scan);
}
