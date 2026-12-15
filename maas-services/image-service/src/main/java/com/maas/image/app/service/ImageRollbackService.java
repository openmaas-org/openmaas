/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.image.app.support.ImageRefs;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.vo.ImageArtifactDetail;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * tag 回滚（M2-d）：registry 标签不可覆盖，故以“同仓库新别名 tag 指向既有 digest”实现回滚。
 *
 * <p>分层：app。返回别名与摘要供消费方按 digest 固定使用。</p>
 */
@Service
public class ImageRollbackService {

    private static final Logger log = LoggerFactory.getLogger(ImageRollbackService.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    private final ImageArtifactRepository artifactRepository;
    private final ImageMirrorService mirrorService;

    public ImageRollbackService(ImageArtifactRepository artifactRepository, ImageMirrorService mirrorService) {
        this.artifactRepository = artifactRepository;
        this.mirrorService = mirrorService;
    }

    /** 回滚到指定产物：创建别名 tag（默认 `<tag>-rollback-<yyyyMMddHHmm>`）。 */
    public Map<String, Object> rollback(Long artifactId, String tag) {
        ImageArtifactDetail detail = artifactRepository.findById(artifactId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "产物不存在: " + artifactId));
        String repoPath = ImageRefs.repositoryOf(detail.repository());
        String alias = tag != null && !tag.isBlank()
                ? tag.trim() : detail.tag() + "-rollback-" + TS.format(LocalDateTime.now());
        String aliasDigest = mirrorService.aliasTag(repoPath, detail.digest(), alias);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repository", repoPath);
        out.put("digest", detail.digest());
        out.put("aliasTag", alias);
        out.put("aliasDigest", aliasDigest);
        log.warn("[IMAGE ROLLBACK] artifact={} repo={} alias={}:{} digest={}", artifactId, repoPath, alias,
                aliasDigest, detail.digest());
        return out;
    }
}
