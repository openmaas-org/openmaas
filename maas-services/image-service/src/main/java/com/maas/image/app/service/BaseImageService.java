/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.vo.BaseImage;
import com.maas.image.domain.vo.BaseImageListRow;
import com.maas.image.domain.vo.ImageProfile;
import com.maas.image.domain.vo.ImagePullTask;
import com.maas.image.app.support.ImageRegistryPublicUrl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/** 基础镜像：注册（含摘要，不拉取）、按需/批量拉取、结构检视（全局共享）。 */
@Service
public class BaseImageService {

    private static final Logger log = LoggerFactory.getLogger(BaseImageService.class);

    private final BaseImageRepository repository;
    private final ImageMirrorService mirrorService;
    private final ImageInspectionService inspectionService;
    private final ImagePullService pullService;
    private final LocalRegistryProbe probe;
    private final BaseImageRelocateService relocateService;
    private final ScannerService contentScanService;
    private final String publicUrl;
    private final String registryHost;

    public BaseImageService(BaseImageRepository repository, ImageMirrorService mirrorService,
                            ImageInspectionService inspectionService, ImagePullService pullService,
                            LocalRegistryProbe probe, BaseImageRelocateService relocateService,
                            ScannerService contentScanService,
                            @org.springframework.beans.factory.annotation.Value("${maas.image.registry-public-url:}") String publicUrl,
                            @org.springframework.beans.factory.annotation.Value("${maas.image.registry-url:}") String registryUrl) {
        this.repository = repository;
        this.mirrorService = mirrorService;
        this.inspectionService = inspectionService;
        this.pullService = pullService;
        this.probe = probe;
        this.relocateService = relocateService;
        this.contentScanService = contentScanService;
        this.publicUrl = publicUrl == null ? "" : publicUrl;
        this.registryHost = hostOf(publicUrl == null || publicUrl.isBlank() ? registryUrl : publicUrl);
    }

    private static String hostOf(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String s = url.replaceFirst("^https?://", "");
        int slash = s.indexOf('/');
        return slash > 0 ? s.substring(0, slash) : s;
    }

    /** 组合本地全路径引用（host/repo:tag@digest 或 host/repo:tag）。 */
    private String localRefOf(BaseImage image, String reference) {
        String displayHost = ImageRegistryPublicUrl.resolve(publicUrl, registryHost);
        String base = (displayHost.isBlank() ? "" : displayHost + "/") + image.repository() + ":" + image.tag();
        if (reference == null || reference.isBlank()) {
            return base;
        }
        return reference.startsWith("sha256:") ? base + "@" + reference : base;
    }

    /** 列表总数短 TTL 缓存（key=keyword|category）。 */
    private final java.util.Map<String, long[]> totalCache = new java.util.concurrent.ConcurrentHashMap<>();

    /** 定期清理总数缓存，避免搜索组合无限增长。 */
    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${maas.image.base-image.total-cache-clean-ms:300000}")
    public void cleanupTotalCache() {
        long cutoff = System.currentTimeMillis() - 60_000L;
        totalCache.entrySet().removeIf(entry -> entry.getValue()[1] < cutoff);
    }

    /** 列表页（单表 + 冗余统计列，总数短 TTL 缓存）。 */
    public PageResult<BaseImageListRow> pageRows(long page, long size, String keyword, String category) {
        String key = (keyword == null ? "" : keyword) + "|" + (category == null ? "" : category);
        long now = System.currentTimeMillis();
        long[] cached = totalCache.get(key);
        long total;
        if (cached != null && now - cached[1] < 10_000) {
            total = cached[0];
        } else {
            total = repository.count(keyword, category);
            totalCache.put(key, new long[]{total, now});
        }
        List<BaseImageListRow> records = repository.listRows((int) ((page - 1) * size), (int) size, keyword, category);
        return PageResult.of(page, size, total, records);
    }

    public PageResult<BaseImage> page(long page, long size, String keyword, String category) {
        long total = repository.count(keyword, category);
        List<BaseImage> records = repository.page((int) ((page - 1) * size), (int) size, keyword, category);
        return PageResult.of(page, size, total, records);
    }

    /** 按 ID 批量查询。 */
    public List<BaseImage> byIds(List<Long> ids) {
        return ids.stream().map(repository::findById).filter(java.util.Optional::isPresent)
                .map(java.util.Optional::get).toList();
    }

    /** 详情。 */
    public BaseImage get(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "基础镜像不存在: " + id));
    }

    /**
     * 注册基础镜像（含摘要，不拉取）。
     *
     * @return 已注册镜像
     */
    public BaseImage register(String sourceRef, String name, String description, String labelsJson,
                              String vendor, String accelerator, String category, String framework,
                              String platform, boolean recommended, String digestHint) {
        if (sourceRef == null || sourceRef.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "sourceRef 不能为空");
        }
        String finalName = (name == null || name.isBlank()) ? sourceRef : name;
        repository.findByName(finalName).ifPresent(b -> {
            throw new BizException(ErrorCode.DATA_CONFLICT, "基础镜像名称已存在: " + finalName);
        });
        String digest = digestHint != null && !digestHint.isBlank() ? digestHint : mirrorService.resolveDigest(sourceRef);
        String ref = sourceRef.contains("@") ? sourceRef.substring(0, sourceRef.indexOf('@')) : sourceRef;
        int slash = ref.lastIndexOf('/');
        int colon = ref.lastIndexOf(':');
        String tag = colon > slash ? ref.substring(colon + 1) : "latest";
        // repository 存本地目标仓库（前缀 + basename），sourceRef 存源端
        String repoPath = mirrorService.defaultTargetRepository(sourceRef, category);
        BaseImage image = new BaseImage(null, finalName, digest, repoPath, tag, sourceRef, null, null,
                description, labelsJson, null, null, null, null, vendor, accelerator, "registered",
                category, framework, platform, recommended, "registered", 0L, 0L, null,
                digest, null, false, null, OffsetDateTime.now(), OffsetDateTime.now(), false);
        repository.save(image);
        return repository.findByName(finalName).orElse(image);
    }

    /** 异步拉取。 */
    public Long pull(Long id) {
        get(id);
        return pullService.pull(id);
    }

    /** 批量异步拉取。 */
    public String pullBatch(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "ids 不能为空");
        }
        return pullService.pullBatch(ids);
    }

    /** 拉取任务列表。 */
    public List<ImagePullTask> listPullTasks(String status, String batchId, int limit) {
        return pullService.list(status, batchId, limit);
    }

    /** 重试拉取任务。 */
    public void retryPullTask(Long taskId) {
        pullService.retry(taskId);
    }

    /** 清理已结束拉取任务。 */
    public int cleanupPullTasks(boolean hard) {
        return pullService.cleanupFinished(hard);
    }

    /** 取消拉取。 */
    public void cancelPull(Long id) {
        get(id);
        pullService.cancel(id);
    }

    /** 结构检视并回填大小/扫描时间（需已拉取）。 */
    public ImageProfile scan(Long id) {
        BaseImage image = get(id);
        if (image.repository() == null || image.repository().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "基础镜像尚未本地化");
        }
        // 结构检视引用优先本地摘要（localRef 的 @sha256），避免使用上游源摘要
        String structuralRef = com.maas.image.app.support.ScanReference.of(image);
        ImageProfile profile = inspectionService.inspect("base", image.id(), 0L, image.repository(),
                structuralRef, image.sourceRef(), image.localRef());
        repository.updatePullState(image.id(), image.digest(), image.localRef(), profile.sizeBytes(), null,
                image.pullStatus() == null ? "mirrored" : image.pullStatus(), image.status(), 0L, 0L, null, null);
        // 结构分析含内部构件：入队 SBOM 扫描（builder 用 syft，不依赖漏洞库）
        String reference = com.maas.image.app.support.ScanReference.of(image);
        if (image.repository() != null && !image.repository().isBlank() && reference != null) {
            contentScanService.create("base", image.id(), image.repository(), reference, "sbom");
        }
        return profile;
    }

    /** 校验本地仓库可用性并刷新平台/发布时间。 */
    public BaseImage verifyLocal(Long id) {
        BaseImage image = get(id);
        // 使用本地摘要优先的引用探测，避免用上游源摘要误判本地不可用
        String reference = com.maas.image.app.support.ScanReference.of(image);
        LocalRegistryProbe.Result result = probe.probe(image.repository(), reference);
        String platformsJson = null;
        try {
            platformsJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(result.platforms());
        } catch (Exception ignored) {
            platformsJson = null;
        }
        String localRef = result.available() ? localRefOf(image, reference) : image.localRef();
        repository.updatePullState(image.id(), null, localRef, null, platformsJson, image.pullStatus(),
                image.status(), 0L, 0L, result.publishedAt(), result.available());
        return get(id);
    }

    /** 仓内原地迁移到新命名路径（保留 digest，不重拉）。 */
    public BaseImage relocate(Long id) {
        BaseImage image = get(id);
        String legacy = BaseImageRelocateService.legacyRepository(image.sourceRef());
        // 旧仓库解析用 tag（digest 可能为上游摘要，在 legacy 仓库不可寻址）
        String reference = image.tag() != null && !image.tag().isBlank() ? image.tag()
                : com.maas.image.app.support.ScanReference.of(image);
        relocateService.relocate(legacy, reference, image.repository(), image.tag());
        return verifyLocal(id);
    }

    /**
     * 批量原地迁移（无可迁移源则标记 failed/skipped）。
     *
     * @param dryRun 仅列出候选
     * @return 报告
     */
    public RelocateReport relocateAll(boolean dryRun) {
        List<RelocateItem> items = new java.util.ArrayList<>();
        for (BaseImage b : repository.page(0, 500, null, null)) {
            if (b.repository() == null || !b.repository().startsWith("public/") || b.localAvailable()) {
                continue;
            }
            if (dryRun) {
                items.add(new RelocateItem(b.id(), b.name(), "would_relocate", null));
                continue;
            }
            try {
                relocate(b.id());
                items.add(new RelocateItem(b.id(), b.name(), "relocated", null));
            } catch (Exception ex) {  // noqa: BLE001
                items.add(new RelocateItem(b.id(), b.name(), "failed", ex.getMessage()));
            }
        }
        long relocated = items.stream().filter(i -> "relocated".equals(i.status())).count();
        long failed = items.stream().filter(i -> "failed".equals(i.status())).count();
        return new RelocateReport(items.size(), relocated, failed, items);
    }

    /** 拉取（委托，force 无变化跳过）。 */
    public Long pull(Long id, boolean force) {
        return pullService.pull(id, force);
    }

    /** 拉取预览（委托）。 */
    public ImagePullService.PullPreview pullPreview(Long id) {
        return pullService.preview(id);
    }

    /** 暂停拉取（委托）。 */
    public void pausePull(Long id) {
        pullService.pause(id);
    }

    /** 批量拉取（force）。 */
    public String pullBatch(List<Long> ids, boolean force) {
        return pullService.pullBatch(ids, force);
    }

    /** 批量暂停。 */
    public int pauseBatch(List<Long> ids) {
        return pullService.pauseBatch(ids);
    }

    /** 批量重试任务。 */
    public int retryTasks(java.util.List<Long> ids) {
        return pullService.retryTasks(ids);
    }

    /** 批量暂停任务。 */
    public int pauseTasks(java.util.List<Long> ids) {
        return pullService.pauseTasks(ids);
    }

    /** 批量取消任务。 */
    public int cancelTasks(java.util.List<Long> ids) {
        return pullService.cancelTasks(ids);
    }

    /** 清理任务（ids 空=全部已结束；hard=物理删除并清日志）。 */
    public int cleanupTasks(java.util.List<Long> ids, boolean hard) {
        return pullService.cleanupTasks(ids, hard);
    }

    /** 批量查询基础镜像（任务列表补名称用）。 */
    public java.util.Map<Long, BaseImage> findBaseImages(java.util.Collection<Long> ids) {
        java.util.Map<Long, BaseImage> map = new java.util.HashMap<>();
        for (BaseImage b : repository.findByIds(ids)) {
            map.put(b.id(), b);
        }
        return map;
    }

    /** 批量查询任务执行器。 */
    public java.util.Map<Long, String[]> pullTaskExecutors(java.util.Collection<Long> taskIds) {
        return pullService.executorByIds(taskIds);
    }

    /** 拉取日志（增量，afterId 之后）。 */
    public java.util.List<com.maas.image.domain.vo.ImagePullLog> listPullLogs(Long id, Long afterId, int limit) {
        return pullService.listLogs(id, afterId, limit);
    }

    /** 原地迁移（可选清理旧 tag）。 */
    public BaseImage relocate(Long id, boolean pruneOld) {
        BaseImage image = get(id);
        String legacy = BaseImageRelocateService.legacyRepository(image.sourceRef());
        // 旧仓库解析用 tag（digest 可能为上游摘要，在 legacy 仓库不可寻址）
        String reference = image.tag() != null && !image.tag().isBlank() ? image.tag()
                : com.maas.image.app.support.ScanReference.of(image);
        relocateService.relocate(legacy, reference, image.repository(), image.tag(), image.tag(), pruneOld);
        return verifyLocal(id);
    }

    /** 批量原地迁移（可选清理旧 tag）。 */
    public RelocateReport relocateAll(boolean dryRun, boolean pruneOld) {
        List<RelocateItem> items = new java.util.ArrayList<>();
        for (BaseImage b : repository.page(0, 500, null, null)) {
            if (b.repository() == null || !b.repository().startsWith("public/") || b.localAvailable()) {
                continue;
            }
            if (dryRun) {
                items.add(new RelocateItem(b.id(), b.name(), "would_relocate", null));
                continue;
            }
            try {
                relocate(b.id(), pruneOld);
                items.add(new RelocateItem(b.id(), b.name(), "relocated", null));
            } catch (Exception ex) {  // noqa: BLE001
                items.add(new RelocateItem(b.id(), b.name(), "failed", ex.getMessage()));
            }
        }
        long relocated = items.stream().filter(i -> "relocated".equals(i.status())).count();
        long failed = items.stream().filter(i -> "failed".equals(i.status())).count();
        return new RelocateReport(items.size(), relocated, failed, items);
    }

    /** 删除。 */
    public void delete(Long id) {
        repository.delete(id);
    }

    /**
     * 迁移明细。
     *
     * @param id     镜像 ID
     * @param name   名称
     * @param status would_relocate|relocated|failed
     * @param error  错误
     */
    public record RelocateItem(Long id, String name, String status, String error) {
    }

    /**
     * 迁移报告。
     *
     * @param total     总数
     * @param relocated 成功
     * @param failed    失败
     * @param items     明细
     */
    public record RelocateReport(int total, long relocated, long failed, List<RelocateItem> items) {
    }
}
