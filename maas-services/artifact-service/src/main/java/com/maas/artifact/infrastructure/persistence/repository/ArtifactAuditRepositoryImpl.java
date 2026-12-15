package com.maas.artifact.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.artifact.domain.entity.ArtifactAudit;
import com.maas.artifact.domain.repository.ArtifactAuditRepository;
import com.maas.artifact.infrastructure.persistence.mapper.ArtifactAuditMapper;
import com.maas.artifact.infrastructure.persistence.po.ArtifactAuditPO;
import org.springframework.stereotype.Repository;

import java.util.List;

/** 制品审计仓储实现。 */
@Repository
public class ArtifactAuditRepositoryImpl implements ArtifactAuditRepository {

    private final ArtifactAuditMapper mapper;

    public ArtifactAuditRepositoryImpl(ArtifactAuditMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void save(ArtifactAudit audit) {
        mapper.insert(toPO(audit));
    }

    @Override
    public List<ArtifactAudit> listByArtifact(Long artifactId, int limit) {
        LambdaQueryWrapper<ArtifactAuditPO> wrapper = new LambdaQueryWrapper<ArtifactAuditPO>()
                .eq(ArtifactAuditPO::getArtifactId, artifactId)
                .orderByDesc(ArtifactAuditPO::getCreatedAt);
        return mapper.selectPage(new Page<>(1, limit), wrapper).getRecords().stream()
                .map(this::toDomain)
                .toList();
    }

    private ArtifactAuditPO toPO(ArtifactAudit audit) {
        ArtifactAuditPO po = new ArtifactAuditPO();
        po.setId(audit.getId());
        po.setTenantId(audit.getTenantId());
        po.setArtifactId(audit.getArtifactId());
        po.setAction(audit.getAction());
        po.setFromStage(audit.getFromStage());
        po.setToStage(audit.getToStage());
        po.setFromStatus(audit.getFromStatus());
        po.setToStatus(audit.getToStatus());
        po.setActor(audit.getActor());
        po.setDetailJson(audit.getDetailJson());
        po.setCreatedAt(audit.getCreatedAt());
        return po;
    }

    private ArtifactAudit toDomain(ArtifactAuditPO po) {
        ArtifactAudit audit = new ArtifactAudit();
        audit.setId(po.getId());
        audit.setTenantId(po.getTenantId());
        audit.setArtifactId(po.getArtifactId());
        audit.setAction(po.getAction());
        audit.setFromStage(po.getFromStage());
        audit.setToStage(po.getToStage());
        audit.setFromStatus(po.getFromStatus());
        audit.setToStatus(po.getToStatus());
        audit.setActor(po.getActor());
        audit.setDetailJson(po.getDetailJson());
        audit.setCreatedAt(po.getCreatedAt());
        return audit;
    }
}
