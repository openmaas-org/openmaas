/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.repository;

import com.maas.pipeline.domain.entity.PipelineBudget;
import com.maas.pipeline.domain.entity.PipelineCostCenter;

import java.util.List;
import java.util.Optional;

/**
 * 成本中心与预算仓储。
 *
 * <p>分层：domain。</p>
 */
public interface PipelineCostCenterRepository {
    /** 成本中心列表。 */
    List<PipelineCostCenter> listCenters();
    /** 保存成本中心。 */
    PipelineCostCenter saveCenter(PipelineCostCenter center);
    /** 更新成本中心。 */
    void updateCenter(PipelineCostCenter center);
    /** 删除成本中心。 */
    void deleteCenter(Long id);
    /** 查询成本中心。 */
    Optional<PipelineCostCenter> findCenter(Long id);
    /** 子节点数。 */
    int countChildren(Long id);
    /** 是否有预算。 */
    boolean hasBudget(Long id);
    /** 是否被运行引用。 */
    boolean hasRunReference(Long id);
    /** 查询预算。 */
    Optional<PipelineBudget> findBudget(Long costCenterId, String periodMonth);
    /** 预算列表。 */
    List<PipelineBudget> listBudgets(String periodMonth);
    /** 保存预算。 */
    void saveBudget(Long tenantId, Long costCenterId, String periodMonth, java.math.BigDecimal amountCny);
}
