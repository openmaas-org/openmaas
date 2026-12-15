/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.persistence.converter;

import com.maas.eval.domain.entity.EvalResult;
import com.maas.eval.infrastructure.persistence.po.EvalResultPO;

/** 评测结果转换。 */
public final class EvalResultConverter {
    private EvalResultConverter() {
    }

    public static EvalResultPO toPO(EvalResult result) {
        EvalResultPO po = new EvalResultPO();
        po.setId(result.getId());
        po.setArtifactId(result.getArtifactId());
        po.setEvalSetId(result.getEvalSetId());
        po.setEvalType(result.getEvalType());
        po.setScore(result.getScore());
        po.setMetricsJson(result.getMetricsJson());
        po.setPassed(result.getPassed());
        po.setDetailUri(result.getDetailUri());
        po.setStatus(result.getStatus());
        po.setRanAt(result.getRanAt());
        po.setErrorMessage(result.getErrorMessage());
        return po;
    }
}
