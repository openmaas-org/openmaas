/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.repository.BaseModelRepository;
import com.maas.basemodel.domain.vo.BaseModelQuery;
import com.maas.basemodel.infrastructure.persistence.converter.BaseModelConverter;
import com.maas.basemodel.infrastructure.persistence.mapper.BaseModelMapper;
import com.maas.basemodel.infrastructure.persistence.po.BaseModelPO;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 基模仓储实现。
 *
 * <p>分层：infrastructure。租户过滤与逻辑删除由 MyBatis-Plus 拦截器自动完成。</p>
 */
@Repository
public class BaseModelRepositoryImpl implements BaseModelRepository {

    private final BaseModelMapper mapper;

    public BaseModelRepositoryImpl(BaseModelMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<BaseModel> findById(Long id) {
        return Optional.ofNullable(BaseModelConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Optional<BaseModel> findByNameAndWeightFormat(String name, String weightFormat) {
        LambdaQueryWrapper<BaseModelPO> wrapper = new LambdaQueryWrapper<BaseModelPO>()
                .eq(BaseModelPO::getName, name);
        if (weightFormat == null || weightFormat.isBlank()) {
            wrapper.isNull(BaseModelPO::getWeightFormat);
        } else {
            wrapper.eq(BaseModelPO::getWeightFormat, weightFormat);
        }
        List<BaseModelPO> list = mapper.selectList(wrapper);
        return list.isEmpty() ? Optional.empty()
                : Optional.ofNullable(BaseModelConverter.toDomain(list.get(0)));
    }

    @Override
    public Optional<BaseModel> findBySource(String source, String sourceRepoId, String revision) {
        if (source == null || source.isBlank() || sourceRepoId == null || sourceRepoId.isBlank()) {
            return Optional.empty();
        }
        String rev = revision == null || revision.isBlank() ? "main" : revision.trim();
        LambdaQueryWrapper<BaseModelPO> wrapper = new LambdaQueryWrapper<BaseModelPO>()
                .eq(BaseModelPO::getSource, source.trim().toLowerCase())
                .eq(BaseModelPO::getSourceRepoId, sourceRepoId.trim());
        if ("main".equals(rev)) {
            wrapper.and(w -> w.eq(BaseModelPO::getSourceRevision, "main")
                    .or().isNull(BaseModelPO::getSourceRevision));
        } else {
            wrapper.eq(BaseModelPO::getSourceRevision, rev);
        }
        List<BaseModelPO> list = mapper.selectList(wrapper.orderByDesc(BaseModelPO::getId).last("limit 1"));
        return list.isEmpty() ? Optional.empty()
                : Optional.ofNullable(BaseModelConverter.toDomain(list.get(0)));
    }

    @Override
    public BaseModel save(BaseModel model) {
        BaseModelPO po = BaseModelConverter.toPO(model);
        mapper.insert(po);
        return BaseModelConverter.toDomain(po);
    }

    @Override
    public void update(BaseModel model) {
        mapper.updateById(BaseModelConverter.toPO(model));
    }

    @Override
    public PageResult<BaseModel> page(BaseModelQuery query, long page, long size) {
        LambdaQueryWrapper<BaseModelPO> wrapper = new LambdaQueryWrapper<>();
        String kw = SearchText.contains(query.keyword());
        wrapper.and(kw != null, w -> w.apply("name ILIKE {0}", kw)
                        .or().apply("source_repo_id ILIKE {0}", kw)
                        .or().apply("provider ILIKE {0}", kw))
                .eq(query.family() != null && !query.family().isBlank(),
                        BaseModelPO::getFamily, query.family())
                .eq(query.status() != null, BaseModelPO::getStatus,
                        query.status() == null ? null : query.status().wire())
                .eq(query.source() != null && !query.source().isBlank(), BaseModelPO::getSource,
                        query.source() == null ? null : query.source().trim().toLowerCase())
                .eq(query.licenseCommercialOk() != null, BaseModelPO::getLicenseCommercialOk,
                        query.licenseCommercialOk())
                .eq(query.modality() != null && !query.modality().isBlank(), BaseModelPO::getModality,
                        query.modality() == null ? null : query.modality().trim().toLowerCase())
                .eq(query.taskType() != null && !query.taskType().isBlank(), BaseModelPO::getTaskType,
                        query.taskType() == null ? null : query.taskType().trim().toLowerCase())
                .eq(query.parameterScale() != null && !query.parameterScale().isBlank(),
                        BaseModelPO::getParameterScale, query.parameterScale())
                .isNull(isNone(query.weightFormat()), BaseModelPO::getWeightFormat)
                .eq(isReal(query.weightFormat()), BaseModelPO::getWeightFormat,
                        query.weightFormat() == null ? null : query.weightFormat())
                .apply(query.minVariantSize() != null || query.maxVariantSize() != null,
                        "id IN (SELECT base_model_id FROM model_asset_variant WHERE deleted = 0 "
                                + "GROUP BY base_model_id HAVING MIN(size_bytes) <= "
                                + (query.maxVariantSize() == null ? Long.MAX_VALUE : query.maxVariantSize())
                                + " AND MAX(size_bytes) >= "
                                + (query.minVariantSize() == null ? 0 : query.minVariantSize()) + ")")
                .orderByDesc(BaseModelPO::getCreatedAt);
        applyTaskCategory(wrapper, query.taskCategory());
        Page<BaseModelPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<BaseModel> records = result.getRecords().stream()
                .map(BaseModelConverter::toDomain)
                .toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    /** 任务大类 → pipeline_tag 集合（一级→二级分类）。 */
    private static final java.util.Map<String, java.util.List<String>> TASK_CATEGORIES = java.util.Map.of(
            "nlp", java.util.List.of("text-generation", "text2text-generation", "text-classification",
                    "token-classification", "question-answering", "summarization", "translation", "fill-mask",
                    "feature-extraction", "sentence-similarity", "zero-shot-classification", "table-question-answering"),
            "vision", java.util.List.of("image-classification", "image-segmentation", "object-detection",
                    "image-to-text", "image-to-image", "text-to-image", "depth-estimation", "mask-generation",
                    "zero-shot-image-classification", "video-classification", "text-to-video", "image-to-video"),
            "audio", java.util.List.of("automatic-speech-recognition", "audio-classification", "text-to-speech",
                    "audio-to-audio", "voice-activity-detection", "text-to-audio"),
            "multimodal", java.util.List.of("visual-question-answering", "image-text-to-text", "any-to-any"));

    /** 应用任务大类过滤（other = 不在已知集合内）。 */
    private static void applyTaskCategory(LambdaQueryWrapper<BaseModelPO> wrapper, String category) {
        if (category == null || category.isBlank()) {
            return;
        }
        String c = category.trim().toLowerCase(java.util.Locale.ROOT);
        if ("other".equals(c)) {
            java.util.List<String> known = TASK_CATEGORIES.values().stream()
                    .flatMap(java.util.Collection::stream).toList();
            wrapper.isNotNull(BaseModelPO::getTaskType).notIn(BaseModelPO::getTaskType, known);
            return;
        }
        java.util.List<String> tags = TASK_CATEGORIES.get(c);
        if (tags != null) {
            wrapper.in(BaseModelPO::getTaskType, tags);
        }
    }

    /** 是否为“未标注”筛选（空值）。 */
    private static boolean isNone(String v) {
        return v != null && ("__none__".equalsIgnoreCase(v) || "none".equalsIgnoreCase(v));
    }

    /** 是否为真实取值筛选。 */
    private static boolean isReal(String v) {
        return v != null && !v.isBlank() && !isNone(v);
    }

    @Override
    public void softDelete(Long id) {
        mapper.deleteById(id);
    }
}
