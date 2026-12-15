/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.serving.app.support.ImageSourceFetcher;
import com.maas.serving.domain.entity.ImageGenTaskCondition;
import com.maas.serving.domain.repository.ImageGenTaskConditionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 图像生成条件参考图服务（P1：单图 subject）。
 *
 * <p>条件图参与生成，和来源对照图完全分离；feature flag 默认关闭。</p>
 */
@Service
public class ImageGenConditionService {

    private static final Logger log = LoggerFactory.getLogger(ImageGenConditionService.class);

    private final ImageGenTaskConditionRepository repository;
    private final ImageSourceFetcher imageFetcher;
    private final MinioTemplate minio;
    private final boolean enabled;
    private final List<String> allowedModels;
    private final String bucket;

    public ImageGenConditionService(
            ImageGenTaskConditionRepository repository,
            ImageSourceFetcher imageFetcher,
            MinioTemplate minio,
            @Value("${maas.imagegen.generation-reference.enabled:false}") boolean enabled,
            @Value("${maas.imagegen.generation-reference.models:Qwen/Qwen-Image-2.1,Qwen/Qwen-Image-2.1-Turbo}")
                    String models,
            @Value("${maas.imagegen.output-bucket:maas-app}") String bucket) {
        this.repository = repository;
        this.imageFetcher = imageFetcher;
        this.minio = minio;
        this.enabled = enabled;
        this.allowedModels = models == null ? List.of() : List.of(models.split(",")).stream()
                .map(String::trim).filter(s -> !s.isBlank()).toList();
        this.bucket = bucket == null || bucket.isBlank() ? "maas-app" : bucket;
    }

    /** 是否开启生成参考图。 */
    public boolean enabled() {
        return enabled;
    }

    /** 当前允许的模型列表。 */
    public List<String> allowedModels() {
        return allowedModels;
    }

    /** 校验功能和模型能力。 */
    public void assertSupported(String modelId) {
        if (!enabled) {
            throw new BizException(ErrorCode.FORBIDDEN, "生成参考图功能未启用");
        }
        if (modelId == null || allowedModels.stream().noneMatch(m -> m.equalsIgnoreCase(modelId.trim()))) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "当前模型不支持生成参考图: " + modelId);
        }
    }

    /** 保存条件图；解码失败直接抛错，由任务事务回滚。 */
    public ImageGenTaskCondition store(Long taskId, Long tenantId, byte[] bytes) {
        ImageSourceFetcher.FetchedImage image = imageFetcher.decodeImage(bytes);
        String ext = switch (image.contentType()) {
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            default -> "jpg";
        };
        String day = OffsetDateTime.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        String key = "conditions/imagegen/tenant-" + tenantId + "/" + day + "/" + taskId
                + "/subject." + ext;
        minio.putObject(bucket, key, new java.io.ByteArrayInputStream(image.data()),
                image.data().length, image.contentType());
        ImageGenTaskCondition condition = new ImageGenTaskCondition();
        condition.setTenantId(tenantId);
        condition.setTaskId(taskId);
        condition.setRole(ImageGenTaskCondition.ROLE_SUBJECT);
        condition.setBucket(bucket);
        condition.setObjectKey(key);
        condition.setContentType(image.contentType());
        condition.setChecksum(sha256(image.data()));
        condition.setSizeBytes((long) image.data().length);
        condition.setWidth(image.width());
        condition.setHeight(image.height());
        condition.setStatus(ImageGenTaskCondition.STATUS_READY);
        condition.setPreprocessVersion("native_v1");
        condition.setCreatedAt(OffsetDateTime.now());
        condition.setUpdatedAt(OffsetDateTime.now());
        try {
            return repository.save(condition);
        } catch (RuntimeException ex) {
            // 数据库失败时回收刚写入的对象，避免无主条件图长期占用存储。
            removeObject(bucket, key);
            throw ex;
        }
    }

    /** 按任务查询。 */
    public Optional<ImageGenTaskCondition> find(Long taskId) {
        return repository.findById(taskId);
    }

    /** 批量查询并按 taskId 索引。 */
    public Map<Long, ImageGenTaskCondition> findMap(Collection<Long> taskIds) {
        return repository.findByIds(taskIds).stream()
                .collect(Collectors.toMap(ImageGenTaskCondition::getTaskId, Function.identity()));
    }

    /** 读取条件图流（调用方关闭）。 */
    public InputStream open(ImageGenTaskCondition condition) {
        return minio.getObject(condition.getBucket(), condition.getObjectKey());
    }

    /** 删除任务条件图与对象。 */
    public void deleteForTask(Long taskId) {
        repository.findById(taskId).ifPresent(condition -> {
            removeObject(condition.getBucket(), condition.getObjectKey());
            repository.deleteByTaskId(taskId);
        });
    }

    /** 重试时复制条件图；失败返回 false，由调用方回滚重试任务。 */
    public boolean copy(Long fromTaskId, Long toTaskId, Long tenantId) {
        Optional<ImageGenTaskCondition> source = repository.findById(fromTaskId);
        if (source.isEmpty() || !source.get().isReady()) {
            return false;
        }
        try (InputStream in = minio.getObject(source.get().getBucket(),
                source.get().getObjectKey())) {
            byte[] bytes = in.readNBytes(ImageSourceFetcher.MAX_IMAGE_BYTES + 1);
            if (bytes.length > ImageSourceFetcher.MAX_IMAGE_BYTES) {
                log.warn("[IMAGEGEN CONDITION] copy too large from={}", fromTaskId);
                return false;
            }
            store(toTaskId, tenantId, bytes);
            return true;
        } catch (Exception ex) {
            log.warn("[IMAGEGEN CONDITION] copy failed from={} to={}: {}",
                    fromTaskId, toTaskId, ex.getMessage());
            return false;
        }
    }

    /** 删除 MinIO 对象；失败仅记录。 */
    private void removeObject(String objectBucket, String key) {
        if (objectBucket == null || key == null) return;
        try {
            minio.remove(objectBucket, key);
        } catch (Exception ex) {
            log.warn("[IMAGEGEN CONDITION] remove object failed bucket={} key={}: {}",
                    objectBucket, key, ex.getMessage());
        }
    }

    /** sha256。 */
    private static String sha256(byte[] bytes) {
        try {
            return "sha256:" + java.util.HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception ex) {
            return null;
        }
    }
}
