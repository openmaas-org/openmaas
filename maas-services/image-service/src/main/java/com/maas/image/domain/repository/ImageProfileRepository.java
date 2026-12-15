/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ImageFeature;
import com.maas.image.domain.vo.ImageLayer;
import com.maas.image.domain.vo.ImageProfile;

import java.util.List;
import java.util.Optional;

/** 镜像结构档案仓储（domain）。 */
public interface ImageProfileRepository {

    /** 保存档案并返回（含生成的 ID）。 */
    ImageProfile save(ImageProfile profile);

    /** 更新档案。 */
    void update(ImageProfile profile);

    /** 按主体查询。 */
    Optional<ImageProfile> findBySubject(String subjectType, Long subjectId);

    /** 替换分层。 */
    void replaceLayers(Long profileId, List<ImageLayer> layers);

    /** 分层列表。 */
    List<ImageLayer> findLayers(Long profileId);

    /** 替换构件。 */
    void replaceComponents(Long profileId, List<ImageComponent> components);

    /** 构件列表（可选关键字）。 */
    List<ImageComponent> findComponents(Long profileId, String keyword, int offset, int limit);

    /** 构件计数。 */
    long countComponents(Long profileId, String keyword);

    /** 替换特征。 */
    void replaceFeatures(Long profileId, List<ImageFeature> features);

    /** 合并特征（按 profile+key+value 去重，不删除既有）。 */
    void mergeFeatures(Long profileId, List<ImageFeature> features);

    /** 特征列表。 */
    List<ImageFeature> findFeatures(Long profileId);

    /** 按特征查询档案 ID（subject_type=base 使用）。 */
    List<Long> findProfileIdsByFeature(String key, String value);
}
