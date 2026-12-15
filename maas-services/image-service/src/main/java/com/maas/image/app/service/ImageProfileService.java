/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.common.core.result.PageResult;
import com.maas.image.domain.repository.ImageProfileRepository;
import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ImageFeature;
import com.maas.image.domain.vo.ImageLayer;
import com.maas.image.domain.vo.ImageProfile;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/** 镜像结构档案查询。 */
@Service
public class ImageProfileService {

    private final ImageProfileRepository repository;

    public ImageProfileService(ImageProfileRepository repository) {
        this.repository = repository;
    }

    /** 按主体查询档案。 */
    public Optional<ImageProfile> find(String subjectType, Long subjectId) {
        return repository.findBySubject(subjectType, subjectId);
    }

    /** 分层。 */
    public List<ImageLayer> layers(Long profileId) {
        return repository.findLayers(profileId);
    }

    /** 特征列表。 */
    public List<ImageFeature> features(String subjectType, Long subjectId) {
        return repository.findBySubject(subjectType, subjectId)
                .map(p -> repository.findFeatures(p.id()))
                .orElse(List.of());
    }

    /** 按特征查档案 ID。 */
    public List<Long> profileIdsByFeature(String key, String value) {
        return repository.findProfileIdsByFeature(key, value);
    }

    /** 构件分页。 */
    public PageResult<ImageComponent> components(Long profileId, long page, long size, String keyword) {
        long total = repository.countComponents(profileId, keyword);
        List<ImageComponent> records = repository.findComponents(profileId, keyword,
                (int) ((page - 1) * size), (int) size);
        return PageResult.of(page, size, total, records);
    }
}
