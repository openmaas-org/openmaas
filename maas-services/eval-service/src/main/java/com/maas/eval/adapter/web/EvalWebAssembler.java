/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.adapter.web;

import com.maas.eval.adapter.web.dto.EvalSetResponse;
import com.maas.eval.adapter.web.dto.EvalTaskResponse;
import com.maas.eval.domain.entity.EvalSet;
import com.maas.eval.domain.entity.EvalTask;

/** Web 层装配器。 */
public final class EvalWebAssembler {
    private EvalWebAssembler() {
    }

    /** 金标集 → 响应。 */
    public static EvalSetResponse toSetResponse(EvalSet set, long tenantId) {
        return new EvalSetResponse(set.getId(), tenantId, set.getCode(), set.getName(),
                set.getTaskType(), set.getVersion(), set.getRowCount(), set.getDatasetId(),
                set.getStorageUri(), set.getChecksum(), set.getStatus(),
                set.getCreatedAt(), set.getUpdatedAt());
    }

    /** 评测任务 → 响应。 */
    public static EvalTaskResponse toTaskResponse(EvalTask task, long tenantId) {
        return new EvalTaskResponse(task.getId(), tenantId, task.getName(), task.getArtifactId(),
                task.getInferenceInstanceId(), task.getEvalSetId(),
                task.getEvalType() == null ? null : task.getEvalType().wire(),
                task.getMetricsConfigJson(), task.getMetricsResultJson(), task.getScore(),
                task.getGatePassed(),
                task.getStatus() == null ? null : task.getStatus().wire(),
                task.getErrorMessage(), task.getStartedAt(), task.getFinishedAt(), task.getCreatedAt());
    }
}
