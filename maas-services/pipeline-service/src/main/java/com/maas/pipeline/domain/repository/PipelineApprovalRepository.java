/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.repository;

import com.maas.pipeline.domain.entity.PipelineApprovalRule;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** 审批规则与审批记录仓储。 */
public interface PipelineApprovalRepository {
    /** 规则列表。 */ List<PipelineApprovalRule> listRules();
    /** 保存规则。 */ PipelineApprovalRule saveRule(PipelineApprovalRule rule);
    /** 更新规则。 */ void updateRule(PipelineApprovalRule rule);
    /** 删除规则。 */ void deleteRule(Long id);
    /** 匹配规则。 */ Optional<PipelineApprovalRule> match(String pathType, BigDecimal estimatedCny);
    /** 记录审批。 */ int approve(String runId, Integer level, Long approverId, String decision, String note);
    /** 审批通过人数。 */ int countApproved(String runId, Integer level);
    /** 是否已审批。 */ boolean hasDecision(String runId, Integer level, Long approverId);
}
