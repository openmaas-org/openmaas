/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.common.core.result.PageResult;
import com.maas.compress.domain.entity.CompressionPlan;
import com.maas.compress.domain.entity.CompressionPlanListItem;
import com.maas.compress.domain.entity.CompressionPlanEdge;
import com.maas.compress.domain.entity.CompressionPlanRun;
import com.maas.compress.domain.entity.CompressionPlanStep;
import com.maas.compress.domain.entity.CompressionStepRun;
import com.maas.compress.domain.repository.CompressionPlanRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Optional;

/** 压缩方案仓储实现（JdbcTemplate）。 */
@Repository
public class CompressionPlanRepositoryImpl implements CompressionPlanRepository {

    private final JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public CompressionPlanRepositoryImpl(JdbcTemplate jdbc,
                                         com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public CompressionPlan save(CompressionPlan plan) {
        long id = plan.id() == null ? IdWorker.getId() : plan.id();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO compression_plan
                  (id, tenant_id, name, status, template_id, profile_ref, profile_snapshot,
                   profile_hash, inputs_json, plan_hash, revision, created_by, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?::jsonb, ?, ?, ?, ?, ?)
                """, id, plan.tenantId(), plan.name(), plan.status(), plan.templateId(),
                plan.profileRef(), plan.profileSnapshot(), plan.profileHash(), plan.inputsJson(),
                plan.planHash(), plan.revision() == null ? 1 : plan.revision(),
                plan.createdBy(), now, now);
        return new CompressionPlan(id, plan.tenantId(), plan.name(), plan.status(),
                plan.templateId(), plan.profileRef(), plan.profileSnapshot(), plan.profileHash(),
                plan.inputsJson(), plan.planHash(), plan.revision() == null ? 1 : plan.revision(),
                plan.createdBy(), now, now);
    }

    @Override
    public CompressionPlanStep saveStep(CompressionPlanStep step) {
        long id = step.id() == null ? IdWorker.getId() : step.id();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO compression_plan_step
                  (id, tenant_id, plan_id, step_key, step_type, subtype, display_name,
                   params_json, inputs_json, outputs_schema, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?)
                """, id, step.tenantId(), step.planId(), step.stepKey(), step.stepType(),
                step.subtype(), step.displayName(), step.paramsJson(), step.inputsJson(),
                step.outputsSchema(), now);
        return new CompressionPlanStep(id, step.tenantId(), step.planId(), step.stepKey(),
                step.stepType(), step.subtype(), step.displayName(), step.paramsJson(),
                step.inputsJson(), step.outputsSchema(), now);
    }

    @Override
    public CompressionPlanRun saveRun(CompressionPlanRun run) {
        long id = run.id() == null ? IdWorker.getId() : run.id();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO compression_plan_run
                  (id, tenant_id, plan_id, status, profile_hash, triggered_by, started_at,
                   finished_at, error_message, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, run.tenantId(), run.planId(), run.status(), run.profileHash(),
                run.triggeredBy(), run.startedAt(), run.finishedAt(), run.errorMessage(), now);
        return new CompressionPlanRun(id, run.tenantId(), run.planId(), run.status(),
                run.profileHash(), run.triggeredBy(), run.startedAt(), run.finishedAt(),
                run.errorMessage(), now);
    }

    @Override
    public CompressionStepRun saveStepRun(CompressionStepRun stepRun) {
        long id = stepRun.id() == null ? IdWorker.getId() : stepRun.id();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO compression_step_run
                  (id, tenant_id, run_id, step_id, status, attempt, progress, job_id,
                   outputs_json, metrics_json, error_message, started_at, finished_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?, ?)
                """, id, stepRun.tenantId(), stepRun.runId(), stepRun.stepId(),
                stepRun.status(), stepRun.attempt(), stepRun.progress(), stepRun.jobId(),
                stepRun.outputsJson(), stepRun.metricsJson(), stepRun.errorMessage(),
                stepRun.startedAt(), stepRun.finishedAt(), now);
        return new CompressionStepRun(id, stepRun.tenantId(), stepRun.runId(), stepRun.stepId(),
                stepRun.status(), stepRun.attempt(), stepRun.progress(), stepRun.jobId(),
                stepRun.outputsJson(), stepRun.metricsJson(), stepRun.errorMessage(),
                stepRun.startedAt(), stepRun.finishedAt(), now);
    }

    @Override
    public CompressionPlanEdge saveEdge(CompressionPlanEdge edge) {
        long id = edge.id() == null ? IdWorker.getId() : edge.id();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO compression_plan_edge
                  (id, tenant_id, plan_id, from_step_id, to_step_id, condition, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, edge.tenantId(), edge.planId(), edge.fromStepId(), edge.toStepId(),
                edge.condition(), now);
        return new CompressionPlanEdge(id, edge.tenantId(), edge.planId(), edge.fromStepId(),
                edge.toStepId(), edge.condition(), now);
    }

    @Override
    public Optional<CompressionPlan> findById(Long tenantId, Long planId) {
        return jdbc.query("SELECT * FROM compression_plan WHERE tenant_id=? AND id=?",
                planMapper(), tenantId, planId).stream().findFirst();
    }

    @Override
    public PageResult<CompressionPlanListItem> pagePlans(Long tenantId, String keyword,
                                                          String status, String method,
                                                          java.time.LocalDate createdFrom,
                                                          java.time.LocalDate createdTo,
                                                          String scope, Long currentUserId,
                                                          String sort, long page, long size) {
        String where = """
                WHERE p.tenant_id=?
                  AND (?::text IS NULL OR p.name ILIKE ?::text
                       OR COALESCE(b.name,a.name,'') ILIKE ?::text
                       OR COALESCE(u.display_name,u.username,'') ILIKE ?::text)
                  AND (?::text IS NULL OR p.status=?::text)
                  AND (?::text IS NULL OR EXISTS (SELECT 1 FROM compression_plan_step s
                       WHERE s.plan_id=p.id AND s.subtype=?::text))
                  AND (CASE ?::text
                       WHEN 'default' THEN p.archived_at IS NULL
                         AND (p.created_at >= now() - interval '30 days'
                              OR p.status IN ('draft','validated','running'))
                       WHEN 'mine' THEN p.archived_at IS NULL
                         AND (p.created_at >= now() - interval '30 days'
                              OR p.status IN ('draft','validated','running'))
                         AND p.created_by=?::bigint
                       WHEN 'failed' THEN p.archived_at IS NULL AND p.status='failed'
                       WHEN 'recent_success' THEN p.archived_at IS NULL AND p.status='succeeded'
                         AND p.updated_at >= now() - interval '30 days'
                       WHEN 'archived' THEN p.archived_at IS NOT NULL
                       ELSE TRUE END)
                  AND (?::date IS NULL OR p.created_at >= ?::date)
                  AND (?::date IS NULL OR p.created_at < (?::date + interval '1 day'))
                """;
        String like = keyword == null || keyword.isBlank() ? null : "%" + keyword + "%";
        String effectiveScope = scope == null || scope.isBlank() ? "default" : scope;
        long userId = currentUserId == null ? -1L : currentUserId;
        String order = switch (sort == null ? "updated_desc" : sort) {
            case "created_desc" -> "p.created_at DESC";
            case "created_asc" -> "p.created_at ASC";
            case "status" -> "p.status ASC, p.updated_at DESC";
            default -> "p.updated_at DESC";
        };
        Long total = jdbc.queryForObject("""
                SELECT count(*) FROM compression_plan p
                LEFT JOIN base_model.base_model b ON (p.inputs_json->>'sourceModelId')::bigint = b.id
                LEFT JOIN artifact.model_artifact a ON (p.inputs_json->>'sourceArtifactId')::bigint = a.id
                LEFT JOIN admin.sys_user u ON u.id = p.created_by
                """ + where, Long.class, tenantId, like, like, like, like, status, status,
                method, method, effectiveScope, userId, createdFrom, createdFrom,
                createdTo, createdTo);
        List<CompressionPlanListItem> rows = jdbc.query("""
                SELECT p.id,p.name,p.status,p.template_id,p.inputs_json,p.created_at,p.updated_at,
                       p.created_by,p.archived_at,p.archived_by,
                       COALESCE(b.name,a.name,'') AS source_name,
                       COALESCE(u.display_name,u.username,'') AS creator_name
                FROM compression_plan p
                LEFT JOIN base_model.base_model b ON (p.inputs_json->>'sourceModelId')::bigint = b.id
                LEFT JOIN artifact.model_artifact a ON (p.inputs_json->>'sourceArtifactId')::bigint = a.id
                LEFT JOIN admin.sys_user u ON u.id = p.created_by
                """ + where + " ORDER BY " + order + " LIMIT ? OFFSET ?",
                (rs, i) -> {
                    String inputs = rs.getString("inputs_json");
                    long modelId = 0L;
                    long artifactId = 0L;
                    try {
                        JsonNode node = objectMapper.readTree(inputs == null ? "{}" : inputs);
                        modelId = node.path("sourceModelId").asLong(0);
                        artifactId = node.path("sourceArtifactId").asLong(0);
                    } catch (Exception ignored) {
                        // 保持 0
                    }
                    return new CompressionPlanListItem(rs.getLong("id"), rs.getString("name"),
                            rs.getString("status"), rs.getString("template_id"),
                            modelId == 0 ? null : modelId, artifactId == 0 ? null : artifactId,
                            rs.getString("source_name"),
                            rs.getObject("created_by", Long.class), rs.getString("creator_name"),
                            rs.getObject("archived_at", OffsetDateTime.class),
                            rs.getObject("archived_by", Long.class),
                            rs.getObject("created_at", OffsetDateTime.class),
                            rs.getObject("updated_at", OffsetDateTime.class));
                }, tenantId, like, like, like, like, status, status,
                method, method, effectiveScope, userId, createdFrom, createdFrom,
                createdTo, createdTo, Math.max(1, Math.min(100, size)),
                Math.max(0, (page - 1) * size));
        return PageResult.of(page, size, total == null ? 0 : total, rows);
    }

    @Override
    public Optional<CompressionPlan> findByJobId(Long tenantId, Long jobId) {
        return jdbc.query("""
                SELECT p.* FROM compression_plan p
                JOIN compression_job j ON j.plan_id = p.id
                WHERE j.tenant_id=? AND j.id=?
                """, planMapper(), tenantId, jobId).stream().findFirst();
    }

    @Override
    public List<CompressionPlanStep> listSteps(Long tenantId, Long planId) {
        return jdbc.query("""
                SELECT * FROM compression_plan_step WHERE tenant_id=? AND plan_id=? ORDER BY id
                """, stepMapper(), tenantId, planId);
    }

    @Override
    public List<CompressionPlanEdge> listEdges(Long tenantId, Long planId) {
        return jdbc.query("""
                SELECT * FROM compression_plan_edge WHERE tenant_id=? AND plan_id=? ORDER BY id
                """, edgeMapper(), tenantId, planId);
    }

    @Override
    public List<CompressionPlanRun> listRunningRuns(int limit) {
        return jdbc.query("""
                SELECT * FROM compression_plan_run WHERE status='running'
                ORDER BY created_at ASC LIMIT ?
                """, runMapper(), Math.max(1, Math.min(200, limit)));
    }

    @Override
    public Optional<CompressionPlanRun> latestRun(Long tenantId, Long planId) {
        return jdbc.query("""
                SELECT * FROM compression_plan_run WHERE tenant_id=? AND plan_id=?
                ORDER BY created_at DESC LIMIT 1
                """, runMapper(), tenantId, planId).stream().findFirst();
    }

    @Override
    public List<CompressionStepRun> listStepRuns(Long tenantId, Long runId) {
        return jdbc.query("""
                SELECT * FROM compression_step_run WHERE tenant_id=? AND run_id=? ORDER BY id
                """, stepRunMapper(), tenantId, runId);
    }

    @Override
    public Optional<CompressionStepRun> findStepRun(Long tenantId, Long stepRunId) {
        return jdbc.query("SELECT * FROM compression_step_run WHERE tenant_id=? AND id=?",
                stepRunMapper(), tenantId, stepRunId).stream().findFirst();
    }

    @Override
    public void updateStepRun(CompressionStepRun stepRun) {
        jdbc.update("""
                UPDATE compression_step_run
                SET status=?, attempt=?, progress=?, job_id=?, outputs_json=?::jsonb,
                    metrics_json=?::jsonb, error_message=?, started_at=?, finished_at=?
                WHERE tenant_id=? AND id=?
                """, stepRun.status(), stepRun.attempt(), stepRun.progress(), stepRun.jobId(),
                stepRun.outputsJson(), stepRun.metricsJson(), stepRun.errorMessage(),
                stepRun.startedAt(), stepRun.finishedAt(), stepRun.tenantId(), stepRun.id());
    }

    @Override
    public void updateRun(CompressionPlanRun run) {
        jdbc.update("""
                UPDATE compression_plan_run
                SET status=?, finished_at=?, error_message=?
                WHERE tenant_id=? AND id=?
                """, run.status(), run.finishedAt(), run.errorMessage(), run.tenantId(), run.id());
    }

    @Override
    public void updatePlanStatus(Long tenantId, Long planId, String status) {
        jdbc.update("UPDATE compression_plan SET status=?, updated_at=now() WHERE tenant_id=? AND id=?",
                status, tenantId, planId);
    }

    @Override
    public void deleteDraft(Long tenantId, Long planId) {
        jdbc.update("DELETE FROM compression_plan_edge WHERE tenant_id=? AND plan_id=?", tenantId, planId);
        jdbc.update("DELETE FROM compression_plan_step WHERE tenant_id=? AND plan_id=?", tenantId, planId);
        jdbc.update("DELETE FROM compression_plan WHERE tenant_id=? AND id=? AND status='draft'",
                tenantId, planId);
    }

    @Override
    public void archive(Long tenantId, Long planId, Long userId) {
        jdbc.update("""
                UPDATE compression_plan SET archived_at=now(), archived_by=?, updated_at=now()
                WHERE tenant_id=? AND id=?
                """, userId, tenantId, planId);
    }

    @Override
    public void unarchive(Long tenantId, Long planId) {
        jdbc.update("""
                UPDATE compression_plan SET archived_at=NULL, archived_by=NULL, updated_at=now()
                WHERE tenant_id=? AND id=?
                """, tenantId, planId);
    }

    @Override
    public void clearDefinition(Long tenantId, Long planId) {
        jdbc.update("DELETE FROM compression_plan_edge WHERE tenant_id=? AND plan_id=?", tenantId, planId);
        jdbc.update("DELETE FROM compression_plan_step WHERE tenant_id=? AND plan_id=?", tenantId, planId);
    }

    @Override
    public void updatePlan(CompressionPlan plan) {
        jdbc.update("""
                UPDATE compression_plan
                SET name=?, template_id=?, inputs_json=?::jsonb, plan_hash=?, revision=?, updated_at=now()
                WHERE tenant_id=? AND id=?
                """, plan.name(), plan.templateId(), plan.inputsJson(), plan.planHash(),
                plan.revision(), plan.tenantId(), plan.id());
    }

    @Override
    public void saveLayout(Long tenantId, Long planId, String layoutJson) {
        jdbc.update("UPDATE compression_plan SET layout_json=?::jsonb, updated_at=now() "
                + "WHERE tenant_id=? AND id=?", layoutJson, tenantId, planId);
    }

    @Override
    public String findLayout(Long tenantId, Long planId) {
        List<String> rows = jdbc.query(
                "SELECT layout_json::text FROM compression_plan WHERE tenant_id=? AND id=?",
                (rs, i) -> rs.getString(1), tenantId, planId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    public boolean tryAcquireExecutorLease(String owner, int ttlSeconds) {
        int updated = jdbc.update("""
                UPDATE plan_executor_lease
                SET owner=?, locked_until=now() + (? * interval '1 second'), updated_at=now()
                WHERE id=1 AND (owner=? OR locked_until IS NULL OR locked_until < now())
                """, owner, Math.max(5, ttlSeconds), owner);
        return updated > 0;
    }

    private RowMapper<CompressionPlan> planMapper() {
        return (rs, i) -> new CompressionPlan(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getString("name"), rs.getString("status"), rs.getString("template_id"),
                rs.getString("profile_ref"), rs.getString("profile_snapshot"),
                rs.getString("profile_hash"), rs.getString("inputs_json"), rs.getString("plan_hash"),
                rs.getInt("revision"), rs.getObject("created_by", Long.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class));
    }

    private RowMapper<CompressionPlanStep> stepMapper() {
        return (rs, i) -> new CompressionPlanStep(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getLong("plan_id"), rs.getString("step_key"), rs.getString("step_type"),
                rs.getString("subtype"), rs.getString("display_name"), rs.getString("params_json"),
                rs.getString("inputs_json"), rs.getString("outputs_schema"),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private RowMapper<CompressionPlanRun> runMapper() {
        return (rs, i) -> new CompressionPlanRun(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getLong("plan_id"), rs.getString("status"), rs.getString("profile_hash"),
                rs.getObject("triggered_by", Long.class),
                rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("finished_at", OffsetDateTime.class), rs.getString("error_message"),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private RowMapper<CompressionPlanEdge> edgeMapper() {
        return (rs, i) -> new CompressionPlanEdge(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getLong("plan_id"), rs.getLong("from_step_id"), rs.getLong("to_step_id"),
                rs.getString("condition"), rs.getObject("created_at", OffsetDateTime.class));
    }

    private RowMapper<CompressionStepRun> stepRunMapper() {
        return (rs, i) -> new CompressionStepRun(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getLong("run_id"), rs.getLong("step_id"), rs.getString("status"),
                rs.getInt("attempt"), rs.getInt("progress"), rs.getObject("job_id", Long.class),
                rs.getString("outputs_json"), rs.getString("metrics_json"),
                rs.getString("error_message"), rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("finished_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
