package com.maas.artifact.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.artifact.domain.entity.ArtifactPublicCardVersion;
import com.maas.artifact.domain.repository.ArtifactPublicCardVersionRepository;
import com.maas.artifact.infrastructure.persistence.mapper.ArtifactPublicCardVersionMapper;
import com.maas.artifact.infrastructure.persistence.po.ArtifactPublicCardVersionPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 公开卡版本仓储实现。 */
@Repository
public class ArtifactPublicCardVersionRepositoryImpl implements ArtifactPublicCardVersionRepository {

    private final ArtifactPublicCardVersionMapper mapper;

    public ArtifactPublicCardVersionRepositoryImpl(ArtifactPublicCardVersionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public ArtifactPublicCardVersion save(ArtifactPublicCardVersion version) {
        ArtifactPublicCardVersionPO po = toPO(version);
        mapper.insert(po);
        version.setId(po.getId());
        version.setCreatedAt(po.getCreatedAt());
        return version;
    }

    @Override
    public List<ArtifactPublicCardVersion> list(Long artifactId, int limit) {
        LambdaQueryWrapper<ArtifactPublicCardVersionPO> wrapper =
                new LambdaQueryWrapper<ArtifactPublicCardVersionPO>()
                        .eq(ArtifactPublicCardVersionPO::getArtifactId, artifactId)
                        .orderByDesc(ArtifactPublicCardVersionPO::getVersionNo);
        return mapper.selectPage(new Page<>(1, limit), wrapper).getRecords().stream()
                .map(this::toDomain).toList();
    }

    @Override
    public Optional<ArtifactPublicCardVersion> findByVersion(Long artifactId, int versionNo) {
        LambdaQueryWrapper<ArtifactPublicCardVersionPO> wrapper =
                new LambdaQueryWrapper<ArtifactPublicCardVersionPO>()
                        .eq(ArtifactPublicCardVersionPO::getArtifactId, artifactId)
                        .eq(ArtifactPublicCardVersionPO::getVersionNo, versionNo);
        return Optional.ofNullable(mapper.selectOne(wrapper)).map(this::toDomain);
    }

    private ArtifactPublicCardVersionPO toPO(ArtifactPublicCardVersion version) {
        ArtifactPublicCardVersionPO po = new ArtifactPublicCardVersionPO();
        po.setId(version.getId());
        po.setTenantId(version.getTenantId());
        po.setArtifactId(version.getArtifactId());
        po.setVersionNo(version.getVersionNo());
        po.setPublicCardJson(version.getPublicCardJson());
        po.setStatus(version.getStatus());
        po.setActor(version.getActor());
        po.setCreatedAt(version.getCreatedAt());
        return po;
    }

    private ArtifactPublicCardVersion toDomain(ArtifactPublicCardVersionPO po) {
        ArtifactPublicCardVersion version = new ArtifactPublicCardVersion();
        version.setId(po.getId());
        version.setTenantId(po.getTenantId());
        version.setArtifactId(po.getArtifactId());
        version.setVersionNo(po.getVersionNo());
        version.setPublicCardJson(po.getPublicCardJson());
        version.setStatus(po.getStatus());
        version.setActor(po.getActor());
        version.setCreatedAt(po.getCreatedAt());
        return version;
    }
}
