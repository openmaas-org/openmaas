/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.common.mybatis.SearchText;
import com.maas.image.domain.repository.ImageProfileRepository;
import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ImageFeature;
import com.maas.image.domain.vo.ImageLayer;
import com.maas.image.domain.vo.ImageProfile;
import com.maas.image.infrastructure.persistence.mapper.ImageComponentMapper;
import com.maas.image.infrastructure.persistence.mapper.ImageFeatureMapper;
import com.maas.image.infrastructure.persistence.mapper.ImageLayerMapper;
import com.maas.image.infrastructure.persistence.mapper.ImageProfileMapper;
import com.maas.image.infrastructure.persistence.po.ImageComponentPO;
import com.maas.image.infrastructure.persistence.po.ImageFeaturePO;
import com.maas.image.infrastructure.persistence.po.ImageLayerPO;
import com.maas.image.infrastructure.persistence.po.ImageProfilePO;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 镜像结构档案仓储实现。 */
@Repository
public class ImageProfileRepositoryImpl implements ImageProfileRepository {

    private final ImageProfileMapper profileMapper;
    private final ImageLayerMapper layerMapper;
    private final ImageComponentMapper componentMapper;
    private final ImageFeatureMapper featureMapper;

    public ImageProfileRepositoryImpl(ImageProfileMapper profileMapper, ImageLayerMapper layerMapper,
                                      ImageComponentMapper componentMapper, ImageFeatureMapper featureMapper) {
        this.profileMapper = profileMapper;
        this.layerMapper = layerMapper;
        this.componentMapper = componentMapper;
        this.featureMapper = featureMapper;
    }

    @Override
    public ImageProfile save(ImageProfile profile) {
        ImageProfilePO po = toPO(profile);
        po.setCreatedAt(OffsetDateTime.now());
        po.setUpdatedAt(OffsetDateTime.now());
        profileMapper.insert(po);
        return copyWithId(profile, po.getId());
    }

    @Override
    public void update(ImageProfile profile) {
        ImageProfilePO po = toPO(profile);
        po.setId(profile.id());
        po.setUpdatedAt(OffsetDateTime.now());
        profileMapper.updateById(po);
    }

    @Override
    public Optional<ImageProfile> findBySubject(String subjectType, Long subjectId) {
        QueryWrapper<ImageProfilePO> q = new QueryWrapper<>();
        q.eq("subject_type", subjectType).eq("subject_id", subjectId).last("limit 1");
        return profileMapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    @Transactional
    public void replaceLayers(Long profileId, List<ImageLayer> layers) {
        layerMapper.delete(new QueryWrapper<ImageLayerPO>().eq("profile_id", profileId));
        for (ImageLayer l : layers) {
            ImageLayerPO po = new ImageLayerPO();
            po.setProfileId(profileId);
            po.setSeq(l.seq());
            po.setDigest(l.digest());
            po.setSizeBytes(l.sizeBytes());
            po.setMediaType(l.mediaType());
            po.setCreatedBy(l.createdBy());
            po.setEmptyLayer(l.emptyLayer() ? 1 : 0);
            layerMapper.insert(po);
        }
    }

    @Override
    public List<ImageLayer> findLayers(Long profileId) {
        QueryWrapper<ImageLayerPO> q = new QueryWrapper<>();
        q.eq("profile_id", profileId).orderByAsc("seq");
        return layerMapper.selectList(q).stream()
                .map(po -> new ImageLayer(po.getId(), po.getProfileId(), po.getSeq(), po.getDigest(),
                        po.getSizeBytes(), po.getMediaType(), po.getCreatedBy(),
                        po.getEmptyLayer() != null && po.getEmptyLayer() == 1))
                .toList();
    }

    @Override
    @Transactional
    public void replaceComponents(Long profileId, List<ImageComponent> components) {
        componentMapper.delete(new QueryWrapper<ImageComponentPO>().eq("profile_id", profileId));
        for (ImageComponent c : components) {
            ImageComponentPO po = new ImageComponentPO();
            po.setProfileId(profileId);
            po.setName(c.name());
            po.setVersion(c.version());
            po.setType(c.type());
            po.setLicense(c.license());
            po.setPurl(c.purl());
            po.setSource(c.source());
            po.setEcosystem(c.ecosystem());
            po.setCategory(c.category());
            componentMapper.insert(po);
        }
    }

    @Override
    public List<ImageComponent> findComponents(Long profileId, String keyword, int offset, int limit) {
        QueryWrapper<ImageComponentPO> q = new QueryWrapper<>();
        q.eq("profile_id", profileId);
        if (keyword != null && !keyword.isBlank()) {
            q.apply(SearchText.contains(keyword) != null, "name ILIKE {0}", SearchText.contains(keyword));
        }
        q.orderByAsc("name").last("limit " + limit + " offset " + offset);
        return componentMapper.selectList(q).stream()
                .map(po -> new ImageComponent(po.getId(), po.getProfileId(), po.getName(), po.getVersion(),
                        po.getType(), po.getLicense(), po.getPurl(), po.getSource(), po.getEcosystem(),
                        po.getCategory()))
                .toList();
    }

    @Override
    public long countComponents(Long profileId, String keyword) {
        QueryWrapper<ImageComponentPO> q = new QueryWrapper<>();
        q.eq("profile_id", profileId);
        if (keyword != null && !keyword.isBlank()) {
            q.apply(SearchText.contains(keyword) != null, "name ILIKE {0}", SearchText.contains(keyword));
        }
        return componentMapper.selectCount(q);
    }

    @Override
    public void replaceFeatures(Long profileId, List<ImageFeature> features) {
        featureMapper.delete(new QueryWrapper<ImageFeaturePO>().eq("profile_id", profileId));
        for (ImageFeature f : features) {
            ImageFeaturePO po = new ImageFeaturePO();
            po.setProfileId(profileId);
            po.setKey(f.key());
            po.setValue(f.value());
            po.setKind(f.kind());
            po.setSource(f.source());
            featureMapper.insert(po);
        }
    }

    @Override
    public void mergeFeatures(Long profileId, List<ImageFeature> features) {
        if (features == null || features.isEmpty()) {
            return;
        }
        for (ImageFeature f : features) {
            Long exists = featureMapper.selectCount(new QueryWrapper<ImageFeaturePO>()
                    .eq("profile_id", profileId).eq("key", f.key()).eq("value", f.value()));
            if (exists != null && exists > 0) {
                continue;
            }
            ImageFeaturePO po = new ImageFeaturePO();
            po.setProfileId(profileId);
            po.setKey(f.key());
            po.setValue(f.value());
            po.setKind(f.kind());
            po.setSource(f.source());
            featureMapper.insert(po);
        }
    }

    @Override
    public List<ImageFeature> findFeatures(Long profileId) {
        QueryWrapper<ImageFeaturePO> q = new QueryWrapper<>();
        q.eq("profile_id", profileId).orderByAsc("kind").orderByAsc("key");
        return featureMapper.selectList(q).stream()
                .map(po -> new ImageFeature(po.getId(), po.getProfileId(), po.getKey(), po.getValue(),
                        po.getKind(), po.getSource()))
                .toList();
    }

    @Override
    public List<Long> findProfileIdsByFeature(String key, String value) {
        QueryWrapper<ImageFeaturePO> q = new QueryWrapper<>();
        q.eq("key", key);
        if (value != null && !value.isBlank()) {
            q.eq("value", value);
        }
        return featureMapper.selectList(q).stream().map(ImageFeaturePO::getProfileId).distinct().toList();
    }

    private ImageProfile copyWithId(ImageProfile p, Long id) {
        return new ImageProfile(id, p.tenantId(), p.subjectType(), p.subjectId(), p.repository(), p.digest(),
                p.mediaType(), p.os(), p.architecture(), p.variant(), p.sizeBytes(), p.layerCount(),
                p.configJson(), p.sourceRef(), p.localRef(), p.scanStatus(), p.scanner(), p.scannerVersion(),
                p.publishedAt(), p.scannedAt(), p.platformDigests());
    }

    private ImageProfilePO toPO(ImageProfile p) {
        ImageProfilePO po = new ImageProfilePO();
        po.setTenantId(p.tenantId());
        po.setSubjectType(p.subjectType());
        po.setSubjectId(p.subjectId());
        po.setRepository(p.repository());
        po.setDigest(p.digest());
        po.setPlatformDigests(p.platformDigests());
        po.setMediaType(p.mediaType());
        po.setOs(p.os());
        po.setArchitecture(p.architecture());
        po.setVariant(p.variant());
        po.setSizeBytes(p.sizeBytes());
        po.setLayerCount(p.layerCount());
        po.setConfigJson(p.configJson());
        po.setSourceRef(p.sourceRef());
        po.setLocalRef(p.localRef());
        po.setScanStatus(p.scanStatus());
        po.setScanner(p.scanner());
        po.setScannerVersion(p.scannerVersion());
        po.setPublishedAt(p.publishedAt());
        po.setScannedAt(p.scannedAt());
        return po;
    }

    private ImageProfile toView(ImageProfilePO po) {
        return new ImageProfile(po.getId(), po.getTenantId(), po.getSubjectType(), po.getSubjectId(),
                po.getRepository(), po.getDigest(), po.getMediaType(), po.getOs(), po.getArchitecture(),
                po.getVariant(), po.getSizeBytes(), po.getLayerCount(), po.getConfigJson(),
                po.getSourceRef(), po.getLocalRef(), po.getScanStatus(), po.getScanner(),
                po.getScannerVersion(), po.getPublishedAt(), po.getScannedAt(), po.getPlatformDigests());
    }
}
