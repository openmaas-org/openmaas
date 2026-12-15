package com.maas.artifact.infrastructure.persistence.repository;

import com.maas.artifact.domain.entity.ArtifactPublication;
import com.maas.artifact.domain.repository.ArtifactPublicationRepository;
import com.maas.artifact.infrastructure.persistence.mapper.ArtifactPublicationMapper;
import com.maas.artifact.infrastructure.persistence.po.ArtifactPublicationPO;
import org.springframework.stereotype.Repository;

/** 公开发布快照仓储实现。 */
@Repository
public class ArtifactPublicationRepositoryImpl implements ArtifactPublicationRepository {

    private final ArtifactPublicationMapper mapper;

    public ArtifactPublicationRepositoryImpl(ArtifactPublicationMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public ArtifactPublication save(ArtifactPublication publication) {
        ArtifactPublicationPO po = new ArtifactPublicationPO();
        po.setId(publication.getId());
        po.setTenantId(publication.getTenantId());
        po.setArtifactId(publication.getArtifactId());
        po.setTarget(publication.getTarget());
        po.setStatus(publication.getStatus());
        po.setPublicCardJson(publication.getPublicCardJson());
        po.setPreflightJson(publication.getPreflightJson());
        po.setSnapshotJson(publication.getSnapshotJson());
        po.setActor(publication.getActor());
        po.setCreatedAt(publication.getCreatedAt());
        mapper.insert(po);
        publication.setId(po.getId());
        publication.setCreatedAt(po.getCreatedAt());
        return publication;
    }
}
