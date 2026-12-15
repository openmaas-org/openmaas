package com.maas.compress.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.adapter.web.dto.CompressionPlanCreateRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateCreateRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateInstantiateRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateResponse;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateReviewRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateVersionResponse;
import com.maas.compress.domain.entity.CompressionPlanTemplate;
import com.maas.compress.domain.entity.CompressionPlanTemplateVersion;
import com.maas.compress.domain.port.CompressionTemplateAuditPort;
import com.maas.compress.domain.repository.CompressionPlanTemplateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 压缩方案模板服务。 */
@Service
public class CompressionPlanTemplateService {

    private final CompressionPlanTemplateRepository repository;
    private final CompressionPlanService planService;
    private final CompressionPlanCompiler compiler;
    private final ObjectMapper objectMapper;
    private final CompressionTemplateAuditPort auditPort;

    public CompressionPlanTemplateService(CompressionPlanTemplateRepository repository,
                                          CompressionPlanService planService,
                                          CompressionPlanCompiler compiler,
                                          ObjectMapper objectMapper,
                                          CompressionTemplateAuditPort auditPort) {
        this.repository = repository;
        this.planService = planService;
        this.compiler = compiler;
        this.objectMapper = objectMapper;
        this.auditPort = auditPort;
    }

    /** 模板列表。 */
    public List<CompressionPlanTemplateResponse> list() {
        long tenantId = TenantContext.getTenantId();
        return repository.list(tenantId).stream().map(this::toResponse).toList();
    }

    /** 模板详情。 */
    public CompressionPlanTemplateResponse detail(Long id) {
        CompressionPlanTemplate template = require(id);
        return toResponse(template);
    }

    /** 创建草稿模板。 */
    @Transactional
    public CompressionPlanTemplateResponse create(CompressionPlanTemplateCreateRequest request) {
        long tenantId = TenantContext.getTenantId();
        if (repository.findByCode(tenantId, request.code()).isPresent()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "模板编码已存在: " + request.code());
        }
        validateDefinition(request);
        Long userId = auditUserId();
        CompressionPlanTemplate template = repository.save(new CompressionPlanTemplate(null, tenantId,
                "TENANT", request.code(), request.name(), request.description(), "draft", 1,
                userId, null, null, null, null));
        repository.saveVersion(new CompressionPlanTemplateVersion(null, template.id(), 1,
                definitionJson(request), schemaJson(request), userId, null));
        audit("template.create", template.id(), Map.of("code", request.code(), "version", 1));
        return toResponse(template);
    }

    /** 更新草稿模板；已发布不可改。 */
    @Transactional
    public CompressionPlanTemplateResponse update(Long id, CompressionPlanTemplateCreateRequest request) {
        CompressionPlanTemplate old = requireOwned(id);
        if (!"draft".equals(old.status())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅草稿模板可编辑");
        }
        repository.findByCode(old.tenantId(), request.code())
                .filter(t -> !t.id().equals(old.id()))
                .ifPresent(t -> {
                    throw new BizException(ErrorCode.INVALID_PARAM, "模板编码已存在: " + request.code());
                });
        validateDefinition(request);
        int nextVersion = (old.currentVersion() == null ? 1 : old.currentVersion()) + 1;
        CompressionPlanTemplate updated = new CompressionPlanTemplate(old.id(), old.tenantId(),
                old.scope(), request.code(), request.name(), request.description(), "draft",
                nextVersion, old.createdBy(), old.createdAt(), OffsetDateTime.now(),
                old.publishedAt(), old.archivedAt());
        repository.update(updated);
        repository.saveVersion(new CompressionPlanTemplateVersion(null, old.id(), nextVersion,
                definitionJson(request), schemaJson(request), auditUserId(), null));
        audit("template.update", old.id(), detail("code", request.code(), "version", nextVersion,
                "fromVersion", old.currentVersion()));
        return toResponse(updated);
    }

    /** 提交审核：draft -> reviewing。 */
    @Transactional
    public CompressionPlanTemplateResponse submitReview(Long id) {
        CompressionPlanTemplate old = requireOwned(id);
        if (!"draft".equals(old.status())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅草稿模板可提交审核");
        }
        CompressionPlanTemplate reviewing = new CompressionPlanTemplate(old.id(), old.tenantId(),
                old.scope(), old.code(), old.name(), old.description(), "reviewing",
                old.currentVersion(), old.createdBy(), old.createdAt(), OffsetDateTime.now(),
                old.publishedAt(), old.archivedAt());
        repository.update(reviewing);
        audit("template.submit_review", old.id(), Map.of("code", old.code(),
                "version", old.currentVersion()));
        return toResponse(reviewing);
    }

    /** 审核通过：reviewing -> published。 */
    @Transactional
    public CompressionPlanTemplateResponse approve(Long id, CompressionPlanTemplateReviewRequest request) {
        CompressionPlanTemplate old = requireOwned(id);
        if (!"reviewing".equals(old.status())) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "仅审核中模板可通过");
        }
        CompressionPlanTemplate published = new CompressionPlanTemplate(old.id(), old.tenantId(),
                old.scope(), old.code(), old.name(), old.description(), "published",
                old.currentVersion(), old.createdBy(), old.createdAt(), OffsetDateTime.now(),
                OffsetDateTime.now(), old.archivedAt());
        repository.update(published);
        repository.markVersionPublished(old.id(), old.currentVersion(), auditUserId());
        audit("template.approve", old.id(), detail("code", old.code(),
                "version", old.currentVersion(), "note", request == null ? null : request.note()));
        return toResponse(published);
    }

    /** 审核驳回：reviewing -> draft。 */
    @Transactional
    public CompressionPlanTemplateResponse reject(Long id, CompressionPlanTemplateReviewRequest request) {
        CompressionPlanTemplate old = requireOwned(id);
        if (!"reviewing".equals(old.status())) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "仅审核中模板可驳回");
        }
        CompressionPlanTemplate draft = new CompressionPlanTemplate(old.id(), old.tenantId(),
                old.scope(), old.code(), old.name(), old.description(), "draft",
                old.currentVersion(), old.createdBy(), old.createdAt(), OffsetDateTime.now(),
                old.publishedAt(), old.archivedAt());
        repository.update(draft);
        audit("template.reject", old.id(), detail("code", old.code(),
                "version", old.currentVersion(), "note", request == null ? null : request.note()));
        return toResponse(draft);
    }

    /** 发布模板。 */
    @Transactional
    public CompressionPlanTemplateResponse publish(Long id) {
        CompressionPlanTemplate old = requireOwned(id);
        CompressionPlanTemplate published = new CompressionPlanTemplate(old.id(), old.tenantId(),
                old.scope(), old.code(), old.name(), old.description(), "published",
                old.currentVersion(), old.createdBy(), old.createdAt(), OffsetDateTime.now(),
                OffsetDateTime.now(), old.archivedAt());
        repository.update(published);
        repository.markVersionPublished(old.id(), old.currentVersion(), auditUserId());
        audit("template.publish", old.id(), Map.of("code", old.code(),
                "version", old.currentVersion()));
        return toResponse(published);
    }

    /** 归档模板；已实例化版本仍保留。 */
    @Transactional
    public CompressionPlanTemplateResponse archive(Long id) {
        CompressionPlanTemplate old = requireOwned(id);
        CompressionPlanTemplate archived = new CompressionPlanTemplate(old.id(), old.tenantId(),
                old.scope(), old.code(), old.name(), old.description(), "archived",
                old.currentVersion(), old.createdBy(), old.createdAt(), OffsetDateTime.now(),
                old.publishedAt(), OffsetDateTime.now());
        repository.update(archived);
        audit("template.archive", old.id(), Map.of("code", old.code(),
                "version", old.currentVersion()));
        return toResponse(archived);
    }

    /** 从模板实例化 draft 方案。 */
    @Transactional
    public CompressionPlanService.PlanDetail instantiate(Long id,
                                                          CompressionPlanTemplateInstantiateRequest request) {
        CompressionPlanTemplate template = require(id);
        if ("archived".equals(template.status()) || "draft".equals(template.status())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "模板未发布，不能实例化");
        }
        CompressionPlanTemplateVersion version = repository.findVersion(template.id(),
                template.currentVersion()).orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND,
                "模板版本不存在"));
        JsonNode definition = read(version.definitionJson());
        List<CompressionPlanCreateRequest.Step> steps = new ArrayList<>();
        for (JsonNode step : definition.path("steps")) {
            steps.add(new CompressionPlanCreateRequest.Step(step.path("stepKey").asText(),
                    step.path("stepType").asText(), step.path("subtype").asText(null),
                    step.path("displayName").asText(null),
                    objectMapper.convertValue(step.path("params"), java.util.Map.class)));
        }
        List<CompressionPlanCreateRequest.Edge> edges = new ArrayList<>();
        for (JsonNode edge : definition.path("edges")) {
            edges.add(new CompressionPlanCreateRequest.Edge(edge.path("fromStepKey").asText(),
                    edge.path("toStepKey").asText(), edge.path("condition").asText("always")));
        }
        CompressionPlanService.PlanDetail detail = planService.createPlan(
                new CompressionPlanCreateRequest(request.name(), template.code(),
                        request.sourceModelId(), request.sourceArtifactId(),
                        request.calibrationDatasetId(), steps, edges, null));
        audit("template.instantiate", template.id(), detail("code", template.code(),
                "version", template.currentVersion(), "planId", detail.plan().id()));
        return detail;
    }

    /** 模板历史版本。 */
    public List<CompressionPlanTemplateVersionResponse> versions(Long id) {
        CompressionPlanTemplate template = require(id);
        return repository.listVersions(template.id()).stream()
                .map(this::toVersionResponse).toList();
    }

    /** 回滚为新的草稿版本；历史版本不改。 */
    @Transactional
    public CompressionPlanTemplateResponse rollback(Long id, int version) {
        CompressionPlanTemplate old = requireOwned(id);
        if ("archived".equals(old.status())) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "归档模板不可回滚");
        }
        CompressionPlanTemplateVersion target = repository.findVersion(old.id(), version)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "模板版本不存在: " + version));
        int nextVersion = (old.currentVersion() == null ? 1 : old.currentVersion()) + 1;
        CompressionPlanTemplate updated = new CompressionPlanTemplate(old.id(), old.tenantId(),
                old.scope(), old.code(), old.name(), old.description(), "draft", nextVersion,
                old.createdBy(), old.createdAt(), OffsetDateTime.now(), old.publishedAt(),
                old.archivedAt());
        repository.saveVersion(new CompressionPlanTemplateVersion(null, old.id(), nextVersion,
                target.definitionJson(), target.inputSchemaJson(), auditUserId(), null));
        repository.update(updated);
        audit("template.rollback", old.id(), detail("code", old.code(), "version", nextVersion,
                "fromVersion", version));
        return toResponse(updated);
    }

    private void validateDefinition(CompressionPlanTemplateCreateRequest request) {
        compiler.validateDefinition(new CompressionPlanCreateRequest("t", "template", 1L, null,
                null, request.steps(), request.edges(), null));
    }

    private CompressionPlanTemplate require(Long id) {
        return repository.findById(TenantContext.getTenantId(), id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "方案模板不存在"));
    }

    private CompressionPlanTemplate requireOwned(Long id) {
        CompressionPlanTemplate template = require(id);
        if ("BUILTIN".equals(template.scope())) {
            throw new BizException(ErrorCode.FORBIDDEN, "内置模板不可修改");
        }
        return template;
    }

    private String definitionJson(CompressionPlanTemplateCreateRequest request) {
        ObjectNode node = objectMapper.createObjectNode();
        node.set("steps", objectMapper.valueToTree(request.steps()));
        node.set("edges", objectMapper.valueToTree(request.edges() == null ? List.of() : request.edges()));
        return node.toString();
    }

    private String schemaJson(CompressionPlanTemplateCreateRequest request) {
        return request.inputSchema() == null ? "{\"source\":true}" : request.inputSchema().toString();
    }

    private CompressionPlanTemplateVersionResponse toVersionResponse(
            CompressionPlanTemplateVersion version) {
        return new CompressionPlanTemplateVersionResponse(version.id(), version.version(),
                read(version.definitionJson()), read(version.inputSchemaJson()),
                version.createdBy(), version.createdAt(), version.publishedAt(),
                version.publishedBy());
    }

    private void audit(String action, Long templateId, Map<String, Object> detail) {
        auditPort.record(action, templateId, detail);
    }

    private Map<String, Object> detail(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }

    private Long auditUserId() {
        String value = AuditUser.current();
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private CompressionPlanTemplateResponse toResponse(CompressionPlanTemplate template) {
        CompressionPlanTemplateVersion version = repository.findVersion(template.id(),
                template.currentVersion()).orElse(null);
        return new CompressionPlanTemplateResponse(template.id(), template.tenantId(),
                template.scope(), template.code(), template.name(), template.description(),
                template.status(), template.currentVersion(),
                version == null ? null : read(version.definitionJson()),
                version == null ? null : read(version.inputSchemaJson()),
                template.createdAt(), template.updatedAt(), template.publishedAt(),
                repository.countPlansByTemplate(template.tenantId(), template.code()));
    }

    private JsonNode read(String json) {
        try {
            return json == null || json.isBlank() ? objectMapper.createObjectNode()
                    : objectMapper.readTree(json);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }
}
