/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.node.app.port.ModelCatalog;
import com.maas.node.app.support.MemoryEstimator;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 节点模型适配（P2）：估算"模型能否在该节点运行"，并给出替代方案（re-plan，用户主导）。
 *
 * <p>不改 scheduler-service 的 GPU 分配；仅做能力与资源判定（ADR-0005/0007）。</p>
 *
 * <p>分层：app/service。</p>
 */
@Service
public class NodeFitService {

    private final ModelCatalog modelCatalog;
    private final MemoryEstimator estimator;
    private final EngineResolver resolver;

    public NodeFitService(ModelCatalog modelCatalog, MemoryEstimator estimator, EngineResolver resolver) {
        this.modelCatalog = modelCatalog;
        this.estimator = estimator;
        this.resolver = resolver;
    }

    /** 替代方案（re-plan）：需重新格式化时显式标注，不自动转换。 */
    public record Alternative(String engine, String displayName, String status, boolean requiresReformat) {
    }

    /** 适配结果。 */
    public record NodeFitResponse(boolean fits, long requiredBytes, long budgetBytes, String memoryKind,
                                  int contextLength, int batch, String recommendedEngine,
                                  List<String> reasons, List<Alternative> alternatives) {
    }

    /**
     * 评估模型在节点上的可行性。
     *
     * @param capability    节点硬件能力
     * @param modelId       基座模型 ID
     * @param tenantId      租户 ID
     * @param contextLength 上下文长度（可选，&lt;=0 用模型默认）
     * @param batch         并发批（可选，&lt;=0 按 1）
     * @return 适配结果
     */
    public NodeFitResponse fit(JsonNode capability, long modelId, long tenantId,
                               int contextLength, int batch) {
        MemoryEstimator.ModelMeta meta = modelCatalog.meta(modelId, tenantId);
        MemoryEstimator.Estimate est = estimator.estimate(capability, meta, contextLength, batch);
        EngineResolver.EngineCompatibilityResponse engines = resolver.resolve(capability);

        String format = normalizeFormat(meta);
        List<Alternative> alternatives = new ArrayList<>();
        for (EngineResolver.EngineCompatibility e : engines.engines()) {
            boolean supported = format == null || e.modelFormats() == null || e.modelFormats().isEmpty()
                    || e.modelFormats().contains(format);
            alternatives.add(new Alternative(e.engine(), e.displayName(), e.status(), !supported));
        }

        List<String> reasons = new ArrayList<>(est.notes());
        if (engines.engines().isEmpty()) {
            reasons.add("无可用引擎");
        }
        int seq = contextLength > 0 ? contextLength
                : (meta.contextLength() == null ? 4096 : meta.contextLength());
        return new NodeFitResponse(est.fits(), est.requiredBytes(), est.budgetBytes(), est.memoryKind(),
                seq, batch > 0 ? batch : 1, engines.recommendedEngine(), reasons, alternatives);
    }

    /** 模型格式归一（用于与引擎 model_formats 比对）。 */
    private static String normalizeFormat(MemoryEstimator.ModelMeta meta) {
        String fmt = meta.weightFormat() != null ? meta.weightFormat()
                : (meta.quantFormat() != null ? meta.quantFormat() : null);
        return fmt == null ? null : fmt.toLowerCase(Locale.ROOT);
    }
}
