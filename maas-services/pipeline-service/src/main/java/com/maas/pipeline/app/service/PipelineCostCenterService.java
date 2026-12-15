/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.pipeline.domain.entity.PipelineBudget;
import com.maas.pipeline.domain.entity.PipelineCostCenter;
import com.maas.pipeline.domain.repository.PipelineCostCenterRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.repository.PipelineRunRepository;
import com.maas.pipeline.domain.vo.PipelineRunQuery;
import com.maas.pipeline.domain.vo.PipelineRunStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 成本中心与预算服务。
 *
 * <p>分层：app。</p>
 */
@Service
public class PipelineCostCenterService {

    private final PipelineCostCenterRepository repository;
    private final PipelineRunRepository runRepository;
    private final ObjectMapper objectMapper;

    public PipelineCostCenterService(PipelineCostCenterRepository repository,
                                     PipelineRunRepository runRepository,
                                     ObjectMapper objectMapper) {
        this.repository = repository;
        this.runRepository = runRepository;
        this.objectMapper = objectMapper;
    }

    /** 成本中心列表。 */
    public List<PipelineCostCenter> list() {
        return repository.listCenters();
    }

    /** 创建成本中心。 */
    @Transactional
    public PipelineCostCenter create(PipelineCostCenter center) {
        validate(center, null);
        return repository.saveCenter(center);
    }

    /** 更新成本中心。 */
    @Transactional
    public void update(Long id, PipelineCostCenter center) {
        validate(center, id);
        center.setId(id);
        repository.updateCenter(center);
    }

    /** 删除成本中心。 */
    @Transactional
    public void delete(Long id) {
        if (repository.countChildren(id) > 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "存在子成本中心，不能删除");
        }
        if (repository.hasBudget(id)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "存在预算，不能删除");
        }
        if (repository.hasRunReference(id)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "已被流水线运行引用，不能删除");
        }
        repository.deleteCenter(id);
    }

    /** 预算列表。 */
    public List<Map<String, Object>> budgets(String periodMonth) {
        List<PipelineBudget> rows = repository.listBudgets(period(periodMonth));
        return rows.stream().map(row -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.getId());
            item.put("costCenterId", row.getCostCenterId());
            item.put("periodMonth", row.getPeriodMonth());
            item.put("amountCny", row.getAmountCny());
            return item;
        }).toList();
    }

    /** 成本中心实际/预算/剩余汇总。 */
    public List<Map<String, Object>> summary(String periodMonth) {
        YearMonth period = YearMonth.parse(period(periodMonth));
        OffsetDateTime from = period.atDay(1).atStartOfDay().atOffset(OffsetDateTime.now().getOffset());
        OffsetDateTime to = period.atEndOfMonth().atTime(23, 59, 59).atOffset(OffsetDateTime.now().getOffset());
        Map<Long, BigDecimal> actual = new LinkedHashMap<>();
        long page = 1;
        while (true) {
            var result = runRepository.page(
                    new PipelineRunQuery(null, PipelineRunStatus.SUCCEEDED, null, from, to, null), page, 200);
            for (PipelineRun run : result.records()) {
                BigDecimal cost = actualCost(run);
                if (cost.signum() == 0) {
                    continue;
                }
                Long project = parseId(run.getProjectId());
                if (project == null) {
                    continue;
                }
                actual.merge(project, cost, BigDecimal::add);
            }
            if (page * 200 >= result.total()) {
                break;
            }
            page++;
        }
        Map<Long, Long> parents = new LinkedHashMap<>();
        for (PipelineCostCenter center : repository.listCenters()) {
            parents.put(center.getId(), center.getParentId());
        }
        for (Long project : new java.util.ArrayList<>(actual.keySet())) {
            Long parent = parents.get(project);
            while (parent != null) {
                actual.merge(parent, actual.get(project), BigDecimal::add);
                parent = parents.get(parent);
            }
        }
        Map<Long, BigDecimal> budgets = new LinkedHashMap<>();
        for (PipelineBudget budget : repository.listBudgets(period.toString())) {
            if (budget.getCostCenterId() != null) {
                budgets.put(budget.getCostCenterId(), budget.getAmountCny());
            }
        }
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (PipelineCostCenter center : repository.listCenters()) {
            BigDecimal spent = actual.getOrDefault(center.getId(), BigDecimal.ZERO);
            BigDecimal budget = budgets.getOrDefault(center.getId(), BigDecimal.ZERO);
            if (spent.signum() == 0 && budget.signum() == 0) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", center.getId());
            row.put("name", center.getName());
            row.put("type", center.getType());
            row.put("actualCny", spent);
            row.put("budgetCny", budget);
            row.put("remainingCny", budget.subtract(spent));
            out.add(row);
        }
        return out;
    }

    private BigDecimal actualCost(PipelineRun run) {
        try {
            JsonNode node = run.getCostActualJson() == null ? null
                    : objectMapper.readTree(run.getCostActualJson());
            return node != null && node.hasNonNull("totalCny")
                    ? node.path("totalCny").decimalValue() : BigDecimal.ZERO;
        } catch (Exception ex) {  // noqa: BLE001
            return BigDecimal.ZERO;
        }
    }

    private static Long parseId(String value) {
        try {
            return value == null ? null : Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** 设置预算。 */
    @Transactional
    public void setBudget(Long costCenterId, String periodMonth, BigDecimal amountCny) {
        repository.saveBudget(TenantContext.getTenantId(), costCenterId, period(periodMonth),
                amountCny == null ? BigDecimal.ZERO : amountCny);
    }

    private void validate(PipelineCostCenter center, Long selfId) {
        if (center.getCode() == null || center.getCode().isBlank()
                || center.getName() == null || center.getName().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "code/name 不能为空");
        }
        String type = center.getType() == null ? "" : center.getType().toUpperCase();
        if (!"DEPARTMENT".equals(type) && !"PROJECT".equals(type)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "type 仅支持 DEPARTMENT/PROJECT");
        }
        center.setType(type);
        if (center.getParentId() != null) {
            if (selfId != null && selfId.equals(center.getParentId())) {
                throw new BizException(ErrorCode.INVALID_PARAM, "成本中心不能以自身为父级");
            }
            PipelineCostCenter parent = repository.findCenter(center.getParentId())
                    .orElseThrow(() -> new BizException(ErrorCode.INVALID_PARAM, "父成本中心不存在"));
            if ("PROJECT".equals(type) && !"DEPARTMENT".equals(parent.getType())) {
                throw new BizException(ErrorCode.INVALID_PARAM, "项目只能挂在部门下");
            }
            Long cursor = parent.getParentId();
            java.util.Set<Long> visited = new java.util.HashSet<>();
            while (cursor != null && visited.add(cursor)) {
                if (selfId != null && selfId.equals(cursor)) {
                    throw new BizException(ErrorCode.INVALID_PARAM, "成本中心父子关系存在循环");
                }
                cursor = repository.findCenter(cursor).map(PipelineCostCenter::getParentId).orElse(null);
            }
        }
    }

    private static String period(String value) {
        try {
            return YearMonth.parse(value).toString();
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "periodMonth 必须为 yyyy-MM");
        }
    }
}
