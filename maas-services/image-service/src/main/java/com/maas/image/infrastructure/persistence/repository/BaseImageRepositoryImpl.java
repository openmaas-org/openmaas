/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.common.mybatis.SearchText;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.vo.BaseImage;
import com.maas.image.domain.vo.BaseImageListRow;
import com.maas.image.infrastructure.persistence.mapper.BaseImageMapper;
import com.maas.image.infrastructure.persistence.po.BaseImagePO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 基础镜像仓储实现。 */
@Repository
public class BaseImageRepositoryImpl implements BaseImageRepository {

    private final BaseImageMapper mapper;

    public BaseImageRepositoryImpl(BaseImageMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long count() {
        return mapper.selectCount(new QueryWrapper<>());
    }

    @Override
    public void save(BaseImage image) {
        mapper.insert(toPO(image, true));
    }

    @Override
    public void update(BaseImage image) {
        mapper.updateById(toPO(image, false));
    }

    @Override
    public Optional<BaseImage> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toView);
    }

    @Override
    public Optional<BaseImage> findByRepository(String repository) {
        if (repository == null || repository.isBlank()) {
            return Optional.empty();
        }
        QueryWrapper<BaseImagePO> q = new QueryWrapper<>();
        q.eq("repository", repository).orderByDesc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    public Optional<BaseImage> findByRepositoryAndTag(String repository, String tag) {
        if (repository == null || repository.isBlank() || tag == null || tag.isBlank()) {
            return Optional.empty();
        }
        QueryWrapper<BaseImagePO> q = new QueryWrapper<>();
        q.eq("repository", repository).eq("tag", tag).orderByDesc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    public Optional<BaseImage> findByName(String name) {
        QueryWrapper<BaseImagePO> q = new QueryWrapper<>();
        q.eq("name", name).last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    public List<BaseImage> findByIds(java.util.Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return mapper.selectBatchIds(ids).stream().map(this::toView).toList();
    }

    @Override
    public List<BaseImage> page(int offset, int limit, String keyword, String category) {
        QueryWrapper<BaseImagePO> q = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            q.apply(SearchText.contains(keyword) != null, "name ILIKE {0}", SearchText.contains(keyword));
        }
        if (category != null && !category.isBlank()) {
            q.eq("category", category);
        }
        q.orderByDesc("id").last("limit " + limit + " offset " + offset);
        return mapper.selectList(q).stream().map(this::toView).toList();
    }

    @Override
    public List<BaseImageListRow> listRows(int offset, int limit, String keyword, String category) {
        QueryWrapper<BaseImagePO> q = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            q.apply(SearchText.contains(keyword) != null, "name ILIKE {0}", SearchText.contains(keyword));
        }
        if (category != null && !category.isBlank()) {
            q.eq("category", category);
        }
        q.orderByDesc("id").last("limit " + limit + " offset " + offset);
        return mapper.selectList(q).stream().map(BaseImageRepositoryImpl::toRow).toList();
    }

    @Override
    public void updateAnalysis(Long id, Integer layerCount, java.time.OffsetDateTime scannedAt) {
        mapper.update(null, wrapper(id).set("layer_count", layerCount).set("scanned_at", scannedAt));
    }

    @Override
    public void updateComponentCount(Long id, int count) {
        mapper.update(null, wrapper(id).set("component_count", count));
    }

    @Override
    public void updateVulnStats(Long id, int vulnCount, String scanStatus) {
        mapper.update(null, wrapper(id).set("vuln_count", vulnCount).set("scan_status", scanStatus));
    }

    @Override
    public void updateContentScan(Long id, String status, java.time.OffsetDateTime at) {
        com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BaseImagePO> w = wrapper(id);
        w.set("content_scan_status", status);
        if (at != null) {
            w.set("content_scan_at", at);
        }
        mapper.update(null, w);
    }

    @Override
    public void updateArtifact(Long id, boolean artifact) {
        mapper.update(null, wrapper(id).set("artifact", artifact));
    }

    private static com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BaseImagePO> wrapper(Long id) {
        return new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BaseImagePO>().eq("id", id);
    }

    private static BaseImageListRow toRow(BaseImagePO po) {
        return new BaseImageListRow(po.getId(), po.getName(), po.getDigest(), po.getRepository(), po.getTag(),
                po.getSourceRef(), po.getLocalRef(), po.getSizeBytes(), po.getDescription(),
                po.getLabelsJson(), po.getSource(), po.getLicense(), po.getLastUpdated(),
                po.getPlatformsJson(), po.getVendor(), po.getAccelerator(), po.getStatus(),
                po.getCategory(), po.getFramework(), po.getPlatform(),
                po.getRecommended() != null && po.getRecommended() == 1, po.getPullStatus(),
                po.getProgressDoneBytes(), po.getProgressTotalBytes(), po.getCatalogVersion(),
                po.getLockedDigest(), po.getPublishedAt(), po.getLocalAvailable() != null && po.getLocalAvailable() == 1,
                po.getScannedAt(), po.getCreatedAt(), po.getUpdatedAt(), po.getComponentCount(),
                po.getLayerCount(), po.getVulnCount(), po.getScanStatus(), po.getContentScanStatus(),
                po.getContentScanAt(), po.getArtifact() != null && po.getArtifact());
    }

    @Override
    public long count(String keyword, String category) {
        QueryWrapper<BaseImagePO> q = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            q.apply(SearchText.contains(keyword) != null, "name ILIKE {0}", SearchText.contains(keyword));
        }
        if (category != null && !category.isBlank()) {
            q.eq("category", category);
        }
        return mapper.selectCount(q);
    }

    @Override
    public void updatePullState(Long id, String digest, String localRef, Long sizeBytes, String platformsJson,
                                String pullStatus, String status, long doneBytes, long totalBytes,
                                java.time.OffsetDateTime publishedAt, Boolean localAvailable) {
        com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BaseImagePO> w =
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<>();
        w.eq("id", id)
                .set("pull_status", pullStatus)
                .set("status", status)
                .set("progress_done_bytes", doneBytes)
                .set("progress_total_bytes", totalBytes)
                .set("updated_at", OffsetDateTime.now());
        if (platformsJson != null) {
            w.set("platforms_json", platformsJson);
        }
        if (publishedAt != null) {
            w.set("published_at", publishedAt);
        }
        if (localAvailable != null) {
            w.set("local_available", localAvailable ? 1 : 0);
        }
        if (digest != null) {
            w.set("digest", digest);
        }
        if (localRef != null) {
            w.set("local_ref", localRef);
        }
        if (sizeBytes != null) {
            w.set("size_bytes", sizeBytes);
        }
        mapper.update(null, w);
    }

    @Override
    public void delete(Long id) {
        mapper.deleteById(id);
    }

    private BaseImagePO toPO(BaseImage b, boolean insert) {
        BaseImagePO po = new BaseImagePO();
        po.setId(b.id());
        po.setName(b.name());
        po.setDigest(b.digest());
        po.setRepository(b.repository());
        po.setTag(b.tag());
        po.setSourceRef(b.sourceRef());
        po.setLocalRef(b.localRef());
        po.setSizeBytes(b.sizeBytes());
        po.setDescription(b.description());
        po.setLabelsJson(b.labelsJson());
        po.setSource(b.source());
        po.setLicense(b.license());
        po.setLastUpdated(b.lastUpdated());
        po.setPlatformsJson(b.platformsJson());
        po.setVendor(b.vendor());
        po.setAccelerator(b.accelerator());
        po.setStatus(b.status());
        po.setCategory(b.category());
        po.setFramework(b.framework());
        po.setPlatform(b.platform());
        po.setRecommended(b.recommended() ? 1 : 0);
        po.setPullStatus(b.pullStatus());
        po.setProgressDoneBytes(b.progressDoneBytes());
        po.setProgressTotalBytes(b.progressTotalBytes());
        po.setCatalogVersion(b.catalogVersion());
        po.setLockedDigest(b.lockedDigest());
        po.setPublishedAt(b.publishedAt());
        po.setLocalAvailable(b.localAvailable() ? 1 : 0);
        po.setScannedAt(b.scannedAt());
        po.setUpdatedAt(b.updatedAt() != null ? b.updatedAt() : OffsetDateTime.now());
        if (insert) {
            po.setCreatedAt(b.createdAt() != null ? b.createdAt() : OffsetDateTime.now());
        }
        return po;
    }

    @Override
    public void updateDigest(Long id, String digest) {
        mapper.update(null, new UpdateWrapper<BaseImagePO>().eq("id", id).set("digest", digest));
    }

    private BaseImage toView(BaseImagePO po) {
        return new BaseImage(po.getId(), po.getName(), po.getDigest(), po.getRepository(), po.getTag(),
                po.getSourceRef(), po.getLocalRef(), po.getSizeBytes(), po.getDescription(),
                po.getLabelsJson(), po.getSource(), po.getLicense(), po.getLastUpdated(),
                po.getPlatformsJson(), po.getVendor(), po.getAccelerator(), po.getStatus(),
                po.getCategory(), po.getFramework(), po.getPlatform(),
                po.getRecommended() != null && po.getRecommended() == 1, po.getPullStatus(),
                po.getProgressDoneBytes(), po.getProgressTotalBytes(), po.getCatalogVersion(),
                po.getLockedDigest(), po.getPublishedAt(), po.getLocalAvailable() != null && po.getLocalAvailable() == 1,
                po.getScannedAt(), po.getCreatedAt(), po.getUpdatedAt(), po.getArtifact() != null && po.getArtifact());
    }

    @Override
    public void updateDisposition(Long id, String disposition, int critical, int high, int medium, int low,
                                  String scanStatus, java.time.OffsetDateTime at) {
        mapper.updateDisposition(id, disposition, critical, high, medium, low, scanStatus, at);
    }

    @Override
    public void updateWaiver(Long id, boolean waived, String reason, String by, java.time.OffsetDateTime at) {
        mapper.updateWaiver(id, waived, reason, by, at);
    }

    @Override
    public java.util.Map<String, Object> disposition(Long id) {
        return mapper.dispositionRow(id);
    }

    @Override
    public java.util.Map<String, Object> dispositionByRepository(String repository) {
        return mapper.dispositionByRepository(repository);
    }

    @Override
    public boolean isLocalAvailable(String repository, String tag) {
        if (repository == null || repository.isBlank() || tag == null || tag.isBlank()) {
            return false;
        }
        return mapper.isLocalAvailable(repository, tag);
    }
}
