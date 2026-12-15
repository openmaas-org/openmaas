package com.maas.compress.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.compress.domain.entity.CompressionPlanTemplate;
import com.maas.compress.domain.entity.CompressionPlanTemplateVersion;
import com.maas.compress.domain.repository.CompressionPlanTemplateRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** JDBC 方案模板仓储。 */
@Repository
public class CompressionPlanTemplateRepositoryImpl implements CompressionPlanTemplateRepository {

    private final JdbcTemplate jdbc;

    public CompressionPlanTemplateRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public CompressionPlanTemplate save(CompressionPlanTemplate t) {
        long id = t.id() == null ? IdWorker.getId() : t.id();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO compression_plan_template
                  (id, tenant_id, scope, code, name, description, status, current_version,
                   created_by, created_at, updated_at, published_at, archived_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, t.tenantId(), t.scope(), t.code(), t.name(), t.description(), t.status(),
                t.currentVersion() == null ? 1 : t.currentVersion(), t.createdBy(), now, now,
                t.publishedAt(), t.archivedAt());
        return new CompressionPlanTemplate(id, t.tenantId(), t.scope(), t.code(), t.name(),
                t.description(), t.status(), t.currentVersion() == null ? 1 : t.currentVersion(),
                t.createdBy(), now, now, t.publishedAt(), t.archivedAt());
    }

    @Override
    public void update(CompressionPlanTemplate t) {
        jdbc.update("""
                UPDATE compression_plan_template SET name=?, description=?, status=?,
                  current_version=?, updated_at=now(), published_at=?, archived_at=?
                WHERE id=? AND tenant_id=?
                """, t.name(), t.description(), t.status(), t.currentVersion(),
                t.publishedAt(), t.archivedAt(), t.id(), t.tenantId());
    }

    @Override
    public void saveVersion(CompressionPlanTemplateVersion v) {
        long id = v.id() == null ? IdWorker.getId() : v.id();
        jdbc.update("""
                INSERT INTO compression_plan_template_version
                  (id, template_id, version, definition_json, input_schema_json, created_by,
                   created_at, published_at, published_by)
                VALUES (?, ?, ?, ?::jsonb, ?::jsonb, ?, now(), ?, ?)
                """, id, v.templateId(), v.version(), v.definitionJson(), v.inputSchemaJson(),
                v.createdBy(), v.publishedAt(), v.publishedBy());
    }

    @Override
    public void updateVersion(CompressionPlanTemplateVersion v) {
        jdbc.update("""
                UPDATE compression_plan_template_version SET definition_json=?::jsonb,
                  input_schema_json=?::jsonb WHERE template_id=? AND version=?
                """, v.definitionJson(), v.inputSchemaJson(), v.templateId(), v.version());
    }

    @Override
    public Optional<CompressionPlanTemplate> findById(Long tenantId, Long id) {
        return jdbc.query("""
                SELECT * FROM compression_plan_template
                WHERE id=? AND (scope='BUILTIN' OR tenant_id=?)
                """, templateMapper(), id, tenantId).stream().findFirst();
    }

    @Override
    public Optional<CompressionPlanTemplate> findByCode(Long tenantId, String code) {
        return jdbc.query("""
                SELECT * FROM compression_plan_template
                WHERE code=? AND (scope='BUILTIN' OR tenant_id=?)
                ORDER BY tenant_id DESC LIMIT 1
                """, templateMapper(), code, tenantId).stream().findFirst();
    }

    @Override
    public List<CompressionPlanTemplate> list(Long tenantId) {
        return jdbc.query("""
                SELECT * FROM compression_plan_template
                WHERE status <> 'archived' AND (scope='BUILTIN' OR tenant_id=?)
                ORDER BY scope DESC, updated_at DESC
                """, templateMapper(), tenantId);
    }

    @Override
    public Optional<CompressionPlanTemplateVersion> findVersion(Long templateId, int version) {
        return jdbc.query("""
                SELECT * FROM compression_plan_template_version
                WHERE template_id=? AND version=?
                """, versionMapper(), templateId, version).stream().findFirst();
    }

    @Override
    public List<CompressionPlanTemplateVersion> listVersions(Long templateId) {
        return jdbc.query("""
                SELECT * FROM compression_plan_template_version
                WHERE template_id=? ORDER BY version DESC
                """, versionMapper(), templateId);
    }

    @Override
    public void markVersionPublished(Long templateId, int version, Long userId) {
        jdbc.update("""
                UPDATE compression_plan_template_version
                SET published_at=now(), published_by=?
                WHERE template_id=? AND version=?
                """, userId, templateId, version);
    }

    @Override
    public long countPlansByTemplate(Long tenantId, String templateId) {
        Long count = jdbc.queryForObject(
                "SELECT count(*) FROM compression_plan WHERE tenant_id=? AND template_id=?",
                Long.class, tenantId, templateId);
        return count == null ? 0 : count;
    }

    private RowMapper<CompressionPlanTemplate> templateMapper() {
        return (rs, i) -> new CompressionPlanTemplate(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getString("scope"), rs.getString("code"), rs.getString("name"),
                rs.getString("description"), rs.getString("status"), rs.getInt("current_version"),
                rs.getObject("created_by", Long.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class),
                rs.getObject("published_at", OffsetDateTime.class),
                rs.getObject("archived_at", OffsetDateTime.class));
    }

    private RowMapper<CompressionPlanTemplateVersion> versionMapper() {
        return (rs, i) -> new CompressionPlanTemplateVersion(rs.getLong("id"),
                rs.getLong("template_id"), rs.getInt("version"), rs.getString("definition_json"),
                rs.getString("input_schema_json"), rs.getObject("created_by", Long.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("published_at", OffsetDateTime.class),
                rs.getObject("published_by", Long.class));
    }
}
