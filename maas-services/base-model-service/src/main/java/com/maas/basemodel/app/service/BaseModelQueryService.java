/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.service;

import com.maas.basemodel.app.dto.BaseModelPageQuery;
import com.maas.basemodel.app.dto.BaseModelWithLatest;
import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.BaseModelRepository;
import com.maas.basemodel.domain.repository.ModelAssetVariantRepository;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.entity.ModelAssetVariant;
import com.maas.basemodel.domain.vo.AssetSummary;
import com.maas.basemodel.domain.vo.BaseModelQuery;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 基模读服务（app 层）。
 *
 * <p>分层：app。提供分页、详情与最近拉取任务查询。</p>
 */
@Service
public class BaseModelQueryService {

    private final BaseModelRepository baseModelRepository;
    private final ModelPullTaskRepository pullTaskRepository;
    private final ModelAssetVariantRepository assetVariantRepository;

    public BaseModelQueryService(BaseModelRepository baseModelRepository,
                                 ModelPullTaskRepository pullTaskRepository,
                                 ModelAssetVariantRepository assetVariantRepository) {
        this.baseModelRepository = baseModelRepository;
        this.pullTaskRepository = pullTaskRepository;
        this.assetVariantRepository = assetVariantRepository;
    }

    /** 汇总单基模变体资产。 */
    public AssetSummary assetSummary(Long baseModelId) {
        return summarize(assetVariantRepository.listByModel(baseModelId, null, 0));
    }

    /** 批量汇总变体资产（key=baseModelId）。 */
    public Map<Long, AssetSummary> assetSummaries(List<Long> baseModelIds) {
        List<ModelAssetVariant> all = assetVariantRepository.listByModelIds(baseModelIds);
        return all.stream().collect(Collectors.groupingBy(ModelAssetVariant::getBaseModelId,
                Collectors.collectingAndThen(Collectors.toList(), BaseModelQueryService::summarize)));
    }

    private static AssetSummary summarize(List<ModelAssetVariant> variants) {
        long schedulable = 0;
        long awaiting = 0;
        long blocked = 0;
        long quarantined = 0;
        for (ModelAssetVariant v : variants) {
            if (v.schedulable()) {
                schedulable += 1;
            }
            if (v.awaitingAck()) {
                awaiting += 1;
            }
            if ("block".equalsIgnoreCase(v.getDisposition())) {
                blocked += 1;
            }
            if ("quarantine".equalsIgnoreCase(v.getDisposition())) {
                quarantined += 1;
            }
        }
        return new AssetSummary(variants.size(), schedulable, awaiting, blocked, quarantined);
    }

    /**
     * 分页查询基模。
     *
     * @param query 查询条件
     * @return 分页结果
     */
    public PageResult<BaseModel> page(BaseModelPageQuery query) {
        BaseModelQuery domainQuery = new BaseModelQuery(
                query.keyword(), query.family(), query.status(), query.source(), query.licenseCommercialOk(),
                query.modality(), query.taskType(), query.parameterScale(), query.weightFormat(), query.minVariantSize(), query.maxVariantSize(), query.taskCategory());
        return baseModelRepository.page(domainQuery, query.page(), query.size());
    }

    /**
     * 按来源 + 仓库 ID 查询（外部重复检测）。
     *
     * @param source 来源
     * @param repoId 仓库 ID
     * @return 基模，可空
     */
    public Optional<BaseModel> findBySource(String source, String repoId, String revision) {
        return baseModelRepository.findBySource(source, repoId, revision);
    }

    /**
     * 查询基模详情。
     *
     * @param id 基模 ID
     * @return 基模
     * @throws BizException 不存在返回 40400
     */
    public BaseModel detail(Long id) {
        return baseModelRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在"));
    }

    /**
     * 查询某基模最近一次拉取任务。
     *
     * @param baseModelId 基模 ID
     * @return 最近任务，可空
     */
    public Optional<ModelPullTask> latestPullTask(Long baseModelId) {
        return pullTaskRepository.findLatestByBaseModelId(baseModelId);
    }

    /**
     * 分页查询基模并附带最近一次拉取任务摘要。
     *
     * @param query 查询条件
     * @return 组合视图分页
     */
    /**
     * 变体文件大小范围（含组件）：baseModelId → [min,max]，无变体不含该键。
     *
     * @param baseModelIds 基模 ID 列表
     * @return 范围映射
     */
    public Map<Long, long[]> variantSizeRanges(List<Long> baseModelIds) {
        List<ModelAssetVariant> all = assetVariantRepository.listByModelIds(baseModelIds);
        Map<Long, long[]> out = new java.util.HashMap<>();
        for (ModelAssetVariant v : all) {
            if (v.getSizeBytes() == null) {
                continue;
            }
            long[] r = out.get(v.getBaseModelId());
            if (r == null) {
                out.put(v.getBaseModelId(), new long[]{v.getSizeBytes(), v.getSizeBytes()});
            } else {
                r[0] = Math.min(r[0], v.getSizeBytes());
                r[1] = Math.max(r[1], v.getSizeBytes());
            }
        }
        return out;
    }

    public PageResult<BaseModelWithLatest> pageWithLatest(BaseModelPageQuery query) {
        PageResult<BaseModel> page = page(query);
        List<BaseModelWithLatest> views = page.records().stream()
                .map(model -> new BaseModelWithLatest(
                        model, pullTaskRepository.findLatestByBaseModelId(model.getId()).orElse(null)))
                .toList();
        return PageResult.of(page.page(), page.size(), page.total(), views);
    }

    /**
     * 查询基模详情并附带最近一次拉取任务摘要。
     *
     * @param id 基模 ID
     * @return 组合视图
     * @throws BizException 不存在返回 40400
     */
    public BaseModelWithLatest detailWithLatest(Long id) {
        BaseModel model = detail(id);
        return new BaseModelWithLatest(
                model, pullTaskRepository.findLatestByBaseModelId(id).orElse(null));
    }
}
