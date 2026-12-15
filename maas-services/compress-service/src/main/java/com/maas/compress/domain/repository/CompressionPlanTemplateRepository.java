package com.maas.compress.domain.repository;

import com.maas.compress.domain.entity.CompressionPlanTemplate;
import com.maas.compress.domain.entity.CompressionPlanTemplateVersion;

import java.util.List;
import java.util.Optional;

/** 压缩方案模板仓储。 */
public interface CompressionPlanTemplateRepository {
    CompressionPlanTemplate save(CompressionPlanTemplate template);
    void update(CompressionPlanTemplate template);
    void saveVersion(CompressionPlanTemplateVersion version);
    void updateVersion(CompressionPlanTemplateVersion version);
    Optional<CompressionPlanTemplate> findById(Long tenantId, Long id);
    Optional<CompressionPlanTemplate> findByCode(Long tenantId, String code);
    List<CompressionPlanTemplate> list(Long tenantId);
    Optional<CompressionPlanTemplateVersion> findVersion(Long templateId, int version);

    List<CompressionPlanTemplateVersion> listVersions(Long templateId);

    void markVersionPublished(Long templateId, int version, Long userId);

    long countPlansByTemplate(Long tenantId, String templateId);
}
