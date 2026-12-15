package com.maas.compress.domain.entity;

import java.time.OffsetDateTime;

/** 压缩方案模板版本。 */
public record CompressionPlanTemplateVersion(
        Long id, Long templateId, Integer version, String definitionJson,
        String inputSchemaJson, Long createdBy, OffsetDateTime createdAt,
        OffsetDateTime publishedAt, Long publishedBy) {

    /** 兼容未发布版本构造。 */
    public CompressionPlanTemplateVersion(Long id, Long templateId, Integer version,
                                          String definitionJson, String inputSchemaJson,
                                          Long createdBy, OffsetDateTime createdAt) {
        this(id, templateId, version, definitionJson, inputSchemaJson, createdBy, createdAt,
                null, null);
    }
}
