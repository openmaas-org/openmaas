package com.maas.artifact.domain.repository;

import com.maas.artifact.domain.entity.ArtifactPublicCardVersion;

import java.util.List;
import java.util.Optional;

/** 公开卡版本仓储端口。 */
public interface ArtifactPublicCardVersionRepository {

    /** 追加快照。 */
    ArtifactPublicCardVersion save(ArtifactPublicCardVersion version);

    /** 倒序查询版本。 */
    List<ArtifactPublicCardVersion> list(Long artifactId, int limit);

    /** 按版本号查询。 */
    Optional<ArtifactPublicCardVersion> findByVersion(Long artifactId, int versionNo);
}
