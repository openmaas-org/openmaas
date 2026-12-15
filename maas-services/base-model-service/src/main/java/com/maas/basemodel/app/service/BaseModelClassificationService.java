/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.service;

import com.maas.basemodel.app.support.ModelClassification;
import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.repository.BaseModelRepository;
import com.maas.basemodel.domain.vo.BaseModelQuery;
import com.maas.common.core.result.PageResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 基模模态/任务类型分析服务（P1b 兜底采集与存量回填）。
 *
 * <p>分层：app。仅在字段缺失时写入，不覆盖已有结构化值。</p>
 */
@Service
public class BaseModelClassificationService {

    private static final Logger log = LoggerFactory.getLogger(BaseModelClassificationService.class);
    /** 单页大小（回填遍历）。 */
    private static final int PAGE_SIZE = 200;

    private final BaseModelRepository baseModelRepository;

    public BaseModelClassificationService(BaseModelRepository baseModelRepository) {
        this.baseModelRepository = baseModelRepository;
    }

    /** 缺失时补齐任务类型/模态；返回是否有变更。 */
    public boolean classifyIfMissing(BaseModel model, String archHint) {
        boolean changed = false;
        if (blank(model.getTaskType())) {
            String task = ModelClassification.taskType(model.getTags(), model.getDescription());
            if (task != null) {
                model.setTaskType(task);
                changed = true;
            }
        }
        if (blank(model.getModality())) {
            String modality = ModelClassification.modality(model.getTaskType(), model.getFamily(),
                    model.getTags(), model.getDescription(), archHint);
            model.setModality(modality);
            changed = true;
        }
        return changed;
    }

    /** 按 ID 依据架构提示补齐（扫描回报后调用）。 */
    public void classifyByHint(Long baseModelId, String archHint) {
        baseModelRepository.findById(baseModelId).ifPresent(model -> {
            if (classifyIfMissing(model, archHint)) {
                baseModelRepository.update(model);
                log.info("[MODEL CLASSIFY] baseModelId={} modality={} taskType={}",
                        baseModelId, model.getModality(), model.getTaskType());
            }
        });
    }

    /**
     * 存量回填：遍历所有基模，仅在缺失时补齐。
     *
     * @return 更新条数
     */
    public int backfill() {
        int updated = 0;
        long page = 1;
        while (true) {
            PageResult<BaseModel> result = baseModelRepository.page(
                    new BaseModelQuery(null, null, null, null, null, null, null, null, null, null, null, null), page, PAGE_SIZE);
            if (result.records().isEmpty()) {
                break;
            }
            for (BaseModel model : result.records()) {
                if (classifyIfMissing(model, null)) {
                    baseModelRepository.update(model);
                    updated++;
                }
            }
            if (page * PAGE_SIZE >= result.total()) {
                break;
            }
            page++;
        }
        log.info("[MODEL CLASSIFY BACKFILL] updated={}", updated);
        return updated;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
