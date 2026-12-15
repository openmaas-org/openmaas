/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.image.app.support.SpecDependencies;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageDependencyRepository;
import com.maas.image.domain.vo.BaseImage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 底座扇出重建（M2-c）：底座 digest 变更 → 找出依赖其构建的产物并批量重入队。
 *
 * <p>分层：app。默认仅返回计划（dryRun），执行需显式请求；重入队仅重写 {@code baseImageDigest}。</p>
 */
@Service
public class ImageFanoutService {

    private static final Logger log = LoggerFactory.getLogger(ImageFanoutService.class);

    private final ImageDependencyRepository dependencyRepository;
    private final BaseImageRepository baseImageRepository;
    private final BuildTaskService buildTaskService;

    public ImageFanoutService(ImageDependencyRepository dependencyRepository,
                              BaseImageRepository baseImageRepository,
                              BuildTaskService buildTaskService) {
        this.dependencyRepository = dependencyRepository;
        this.baseImageRepository = baseImageRepository;
        this.buildTaskService = buildTaskService;
    }

    /** 计划项。 */
    public record PlanItem(String outputRepository, String outputTag, String oldDigest, String baseRepository) {
    }

    /** 扇出计划（不执行）。 */
    public Map<String, Object> plan(String repository) {
        String repo = normalize(repository);
        BaseImage base = baseImageRepository.findByRepository(repo)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "基础镜像不存在: " + repo));
        String newDigest = base.digest();
        List<Map<String, Object>> rows = dependencyRepository.listByBaseRepository(repo);
        List<PlanItem> items = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            String oldDigest = str(r.get("basedigest"));
            if (newDigest != null && newDigest.equals(oldDigest)) {
                continue;  // 摘要未变化，跳过
            }
            items.add(new PlanItem(str(r.get("outputrepository")), str(r.get("outputtag")), oldDigest, repo));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repository", repo);
        out.put("newDigest", newDigest);
        out.put("dependentCount", rows.size());
        out.put("rebuildCount", items.size());
        out.put("items", items);
        return out;
    }

    /** 执行扇出：重写 baseImageDigest 并重入队，返回新构建 ID。 */
    public Map<String, Object> execute(String repository, boolean dryRun) {
        String repo = normalize(repository);
        plan(repo);
        BaseImage base = baseImageRepository.findByRepository(repo)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "基础镜像不存在: " + repo));
        String newDigest = base.digest();
        List<Map<String, Object>> rows = dependencyRepository.listByBaseRepository(repo);
        List<Map<String, Object>> results = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            String oldDigest = str(r.get("basedigest"));
            if (newDigest != null && newDigest.equals(oldDigest)) {
                continue;
            }
            String specJson = str(r.get("specjson"));
            String rebuiltSpec = SpecDependencies.withBaseDigest(specJson, newDigest);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("outputRepository", str(r.get("outputrepository")));
            item.put("outputTag", str(r.get("outputtag")));
            item.put("oldDigest", oldDigest);
            if (!dryRun) {
                Long specId = r.get("specid") instanceof Number n ? n.longValue() : null;
                var task = buildTaskService.create(specId, rebuiltSpec, null, "fanout", "system");
                item.put("buildId", task.getId());
                item.put("status", task.getStatus() == null ? null : task.getStatus().wire());
                log.info("[IMAGE FANOUT] rebuild enqueued repo={} output={}:{} buildId={}", repo,
                        item.get("outputRepository"), item.get("outputTag"), task.getId());
            }
            results.add(item);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repository", repo);
        out.put("newDigest", newDigest);
        out.put("dryRun", dryRun);
        out.put("enqueued", results.size());
        out.put("items", results);
        return out;
    }

    /** 指定底座仓库的依赖清单（治理查看）。 */
    public List<Map<String, Object>> dependents(String repository) {
        return dependencyRepository.listByBaseRepository(normalize(repository));
    }

    private static String normalize(String repository) {
        if (repository == null || repository.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "repository 不能为空");
        }
        String r = repository.trim();
        int slash = r.indexOf('/');
        if (slash > 0 && (r.substring(0, slash).contains(".") || r.substring(0, slash).contains(":"))) {
            r = r.substring(slash + 1);
        }
        return r;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
