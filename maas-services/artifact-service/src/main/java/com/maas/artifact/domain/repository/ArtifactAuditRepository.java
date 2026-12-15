package com.maas.artifact.domain.repository;

import com.maas.artifact.domain.entity.ArtifactAudit;

import java.util.List;

/** 制品审计仓储端口。 */
public interface ArtifactAuditRepository {

    /** 追加审计记录。 */
    void save(ArtifactAudit audit);

    /** 按制品倒序查询最近记录。 */
    List<ArtifactAudit> listByArtifact(Long artifactId, int limit);
}
