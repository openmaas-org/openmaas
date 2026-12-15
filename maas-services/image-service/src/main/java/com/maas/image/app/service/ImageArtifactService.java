/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.vo.ImageArtifactDetail;
import com.maas.image.domain.vo.ImageArtifactView;
import org.springframework.stereotype.Service;

/** 镜像产物服务。分层：app/service。 */
@Service
public class ImageArtifactService {

    private final ImageArtifactRepository repository;

    /** 按（仓库,tag）解析最近产物（热点链接定位）。 */
    public java.util.Optional<com.maas.image.domain.vo.ImageArtifactView> resolveByRepoTag(String repository_,
                                                                                          String tag) {
        return repository.resolveByRepoTag(repository_, tag);
    }

    public ImageArtifactService(ImageArtifactRepository repository) {
        this.repository = repository;
    }

    /** 分页。 */
    public PageResult<ImageArtifactView> page(long page, long size) {
        return repository.page(page, size);
    }

    /** 批量删除。 */
    public int deleteBatch(java.util.List<Long> ids) {
        int n = 0;
        if (ids == null) {
            return 0;
        }
        for (Long id : ids) {
            try {
                if (repository.findById(id).isPresent()) {
                    repository.delete(id);
                    n++;
                }
            } catch (Exception ignored) {  // noqa: BLE001
                // 跳过失败项
            }
        }
        return n;
    }

    /** 分页（关键词/排序/时间/构建过滤）。 */
    public PageResult<ImageArtifactView> page(String keyword, String sort, java.time.OffsetDateTime from,
                                              java.time.OffsetDateTime to, Long buildId, long page, long size) {
        return repository.page(keyword, sort, from, to, buildId, page, size);
    }

    /** 查询详情（含 SBOM/扫描/签名）。 */
    public ImageArtifactDetail get(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "镜像产物不存在: " + id));
    }

    /** 删除（后续可通知 Zot，P4）。 */
    public void delete(Long id) {
        repository.delete(id);
    }
}
