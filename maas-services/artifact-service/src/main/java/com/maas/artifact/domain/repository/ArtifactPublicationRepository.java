package com.maas.artifact.domain.repository;

import com.maas.artifact.domain.entity.ArtifactPublication;

/** 公开发布快照仓储端口。 */
public interface ArtifactPublicationRepository {

    /** 追加导出快照。 */
    ArtifactPublication save(ArtifactPublication publication);
}
