package com.maas.artifact.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.artifact.app.dto.PublicCardDiffItem;
import com.maas.artifact.app.dto.PublicCardVersionView;
import com.maas.artifact.app.dto.FastPublishResult;
import com.maas.artifact.app.dto.PublicExportContent;
import com.maas.artifact.app.dto.PublicExportResult;
import com.maas.artifact.app.dto.PublicModelCardView;
import com.maas.artifact.app.dto.PublicationLaneView;
import com.maas.artifact.app.dto.PublicPreflightCheck;
import com.maas.artifact.app.dto.PublicPreflightResult;
import com.maas.artifact.app.support.PublicModelCardExporter;
import com.maas.artifact.app.support.PublicModelCardSupport;
import com.maas.artifact.domain.entity.ArtifactAudit;
import com.maas.artifact.domain.entity.ArtifactPublicCardVersion;
import com.maas.artifact.domain.entity.ArtifactPublication;
import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.repository.ArtifactAuditRepository;
import com.maas.artifact.domain.repository.ArtifactPublicCardVersionRepository;
import com.maas.artifact.domain.repository.ArtifactPublicationRepository;
import com.maas.artifact.domain.repository.ModelArtifactRepository;
import com.maas.artifact.domain.vo.PublicationPlatform;
import com.maas.artifact.domain.vo.PublicationStatus;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 公开 Model Card 状态机、审批、版本、预检与导出。 */
@Service
public class PublicModelCardService {

    private static final Set<PublicationStatus> EDITABLE = Set.of(
            PublicationStatus.DRAFT, PublicationStatus.REJECTED,
            PublicationStatus.APPROVED, PublicationStatus.EXPORTED);
    private static final Set<PublicationStatus> SUBMITTABLE = Set.of(
            PublicationStatus.DRAFT, PublicationStatus.REJECTED);
    private static final Set<PublicationStatus> EXPORTABLE = Set.of(
            PublicationStatus.APPROVED, PublicationStatus.EXPORTED);

    private final ModelArtifactRepository artifactRepository;
    private final ArtifactPublicationRepository publicationRepository;
    private final ArtifactPublicCardVersionRepository versionRepository;
    private final ArtifactAuditRepository auditRepository;
    private final ObjectMapper objectMapper;
    private final PublicationLaneService laneService;
    private final PublicationPolicyService policyService;
    private final JdbcTemplate jdbc;

    public PublicModelCardService(ModelArtifactRepository artifactRepository,
                                  ArtifactPublicationRepository publicationRepository,
                                  ArtifactPublicCardVersionRepository versionRepository,
                                  ArtifactAuditRepository auditRepository,
                                  ObjectMapper objectMapper,
                                  PublicationLaneService laneService,
                                  PublicationPolicyService policyService,
                                  JdbcTemplate jdbc) {
        this.artifactRepository = artifactRepository;
        this.publicationRepository = publicationRepository;
        this.versionRepository = versionRepository;
        this.auditRepository = auditRepository;
        this.objectMapper = objectMapper;
        this.laneService = laneService;
        this.policyService = policyService;
        this.jdbc = jdbc;
    }

    /** 查询公开卡与发布状态。 */
    public PublicModelCardView get(Long id) {
        return view(find(id));
    }

    /** 保存公开卡草稿；审批中/已发布不可编辑。 */
    @Transactional
    public PublicModelCardView save(Long id, String publicCardJson) {
        ModelArtifact artifact = find(id);
        requireEditable(artifact);
        ObjectNode card = PublicModelCardSupport.parse(publicCardJson);
        artifact.setPublicModelCardJson(card.toString());
        artifact.setPublicationStatus(PublicationStatus.DRAFT.wire());
        clearReview(artifact);
        artifact.setPublicationUpdatedAt(OffsetDateTime.now());
        int version = nextVersion(artifact);
        artifactRepository.update(artifact);
        saveVersion(artifact, card, version);
        audit(artifact, "PUBLIC_CARD_UPDATE", "{\"status\":\"draft\",\"version\":" + version + "}");
        return view(artifact);
    }

    /** 从内部卡生成公开草稿（不落库）。 */
    public PublicModelCardView draft(Long id) {
        ModelArtifact artifact = find(id);
        PublicationLaneView lane = laneService.detect(id);
        ObjectNode card = lane.eligible()
                ? PublicModelCardSupport.draftFast(artifact, lane)
                : PublicModelCardSupport.draft(artifact);
        applyPolicyDefaults(card);
        PublicModelCardView current = view(artifact);
        return new PublicModelCardView(card.toString(),
                current.publicationStatus(), current.publicationTarget(), current.submittedBy(),
                current.submittedAt(), current.reviewedBy(), current.reviewedAt(),
                current.reviewNote(), current.version(), current.publishedAt());
    }

    /** 公开预检。 */
    public PublicPreflightResult preflight(Long id) {
        ModelArtifact artifact = find(id);
        return PublicModelCardSupport.preflight(artifact, card(artifact));
    }

    /** 提交审批：要求预检通过，WARN 需确认。 */
    @Transactional
    public PublicModelCardView submit(Long id, boolean acknowledgeWarnings) {
        ModelArtifact artifact = find(id);
        requireStatus(artifact, SUBMITTABLE, "当前状态不可提交审批");
        PublicPreflightResult preflight = PublicModelCardSupport.preflight(artifact, card(artifact));
        requirePreflight(preflight, acknowledgeWarnings);
        artifact.setPublicationStatus(PublicationStatus.PENDING_APPROVAL.wire());
        artifact.setPublicationSubmittedBy(actor());
        artifact.setPublicationSubmittedAt(OffsetDateTime.now());
        artifact.setPublicationReviewedBy(null);
        artifact.setPublicationReviewedAt(null);
        artifact.setPublicationReviewNote(null);
        artifact.setPublicationUpdatedAt(OffsetDateTime.now());
        artifactRepository.update(artifact);
        audit(artifact, "PUBLIC_SUBMIT", "{}");
        return view(artifact);
    }

    /** 审批通过。 */
    @Transactional
    public PublicModelCardView approve(Long id, String note) {
        ModelArtifact artifact = find(id);
        requireStatus(artifact, Set.of(PublicationStatus.PENDING_APPROVAL), "当前状态不可审批");
        PublicationPolicyService.Policy policy = policyService.current();
        if (policy.requireSecondConfirm()
                && actor().equals(artifact.getPublicationSubmittedBy())) {
            throw new BizException(ErrorCode.FORBIDDEN, "租户策略要求第二人审批");
        }
        PublicPreflightResult preflight = PublicModelCardSupport.preflight(artifact, card(artifact));
        if (!preflight.ready()) {
            throw new BizException(ErrorCode.ARTIFACT_RELEASE_GATE_FAILED,
                    "公开预检未通过：" + failureMessages(preflight));
        }
        review(artifact, PublicationStatus.APPROVED, note);
        audit(artifact, "PUBLIC_APPROVE", "{}");
        return view(artifact);
    }

    /** 审批驳回。 */
    @Transactional
    public PublicModelCardView reject(Long id, String note) {
        ModelArtifact artifact = find(id);
        requireStatus(artifact, Set.of(PublicationStatus.PENDING_APPROVAL), "当前状态不可审批");
        review(artifact, PublicationStatus.REJECTED, note);
        audit(artifact, "PUBLIC_REJECT", "{}");
        return view(artifact);
    }

    /** 快速发布：校验通道与声明；租户策略可要求人工/第二人审批。 */
    @Transactional
    public FastPublishResult fastPublish(Long id, String publicCardJson, String target,
                                         boolean attestation) {
        if (!attestation) {
            throw new BizException(ErrorCode.INVALID_PARAM, "快速通道必须确认未使用内部数据");
        }
        PublicationPolicyService.Policy policy = policyService.current();
        PublicationLaneView lane = laneService.detect(id);
        if (!lane.eligible()) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "当前制品不满足快速通道：" + String.join("；", lane.reasons()));
        }
        save(id, publicCardJson);
        ModelArtifact artifact = find(id);
        PublicPreflightResult preflight = PublicModelCardSupport.preflight(artifact, card(artifact));
        if (!preflight.ready()) {
            throw new BizException(ErrorCode.ARTIFACT_RELEASE_GATE_FAILED,
                    "公开预检未通过：" + failureMessages(preflight));
        }
        String provenance = json(lane);
        jdbc.update("""
                UPDATE artifact.model_artifact
                SET publication_lane='fast', publication_provenance_json=?::jsonb,
                    fast_lane_attested_by=?, fast_lane_attested_at=now()
                WHERE id=?
                """, provenance, actor(), id);
        if (!policy.fastAutoApprove() || policy.requireSecondConfirm()) {
            PublicModelCardView submitted = submit(id, true);
            audit(artifact, "PUBLIC_FAST_SUBMIT", "{\"policy\":\"manual_approval\"}");
            return new FastPublishResult(submitted.publicationStatus(), true,
                    "已保存并提交审批；租户策略要求人工审批", null);
        }
        review(artifact, PublicationStatus.APPROVED, "快速通道自动批准");
        audit(artifact, "PUBLIC_FAST_APPROVE", "{\"lane\":\"fast\"}");
        PublicExportResult result = doExport(id, target, true, provenance);
        audit(artifact, "PUBLIC_FAST_PUBLISH", "{\"target\":\"" + target + "\"}");
        return new FastPublishResult("exported", false, "快速发布完成", result);
    }

    private void applyPolicyDefaults(ObjectNode card) {
        PublicationPolicyService.Policy policy = policyService.current();
        if ((card.path("publicContact").asText("") == null
                || card.path("publicContact").asText("").isBlank())
                && !policy.publicContact().isBlank()) {
            card.put("publicContact", policy.publicContact());
        }
        if (!policy.defaultTags().isEmpty()) {
            com.fasterxml.jackson.databind.node.ArrayNode tags = card.withArray("tags");
            java.util.Set<String> existing = new java.util.HashSet<>();
            tags.forEach(item -> existing.add(item.asText()));
            policy.defaultTags().stream().filter(tag -> !existing.contains(tag)).forEach(tags::add);
        }
    }

    /** 导出公开包；必须已审批。 */
    @Transactional
    public PublicExportResult export(Long id, String target, boolean acknowledgeWarnings) {
        return doExport(id, target, acknowledgeWarnings, null);
    }

    private PublicExportResult doExport(Long id, String target, boolean acknowledgeWarnings,
                                       String provenanceJson) {
        PublicationPlatform platform = PublicationPlatform.fromCode(target);
        if (platform == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "导出目标必须为 huggingface 或 modelscope");
        }
        ModelArtifact artifact = find(id);
        requireStatus(artifact, EXPORTABLE, "公开卡审批通过后才能导出");
        ObjectNode card = card(artifact);
        PublicPreflightResult preflight = PublicModelCardSupport.preflight(artifact, card);
        requirePreflight(preflight, acknowledgeWarnings);
        PublicExportContent content = PublicModelCardExporter.build(artifact, card, platform);
        ArtifactPublication publication = new ArtifactPublication();
        publication.setArtifactId(id);
        publication.setTarget(platform.code());
        publication.setStatus(PublicationStatus.EXPORTED.wire());
        publication.setPublicCardJson(card.toString());
        publication.setPreflightJson(json(preflight));
        publication.setSnapshotJson(snapshot(platform, content, provenanceJson));
        publication.setActor(actor());
        publicationRepository.save(publication);
        artifact.setPublicationStatus(PublicationStatus.EXPORTED.wire());
        artifact.setPublicationTarget(platform.code());
        artifact.setPublicationUpdatedAt(OffsetDateTime.now());
        artifactRepository.update(artifact);
        audit(artifact, "PUBLIC_EXPORT", "{\"target\":\"" + platform.code()
                + "\",\"publicationId\":\"" + publication.getId() + "\"}");
        return new PublicExportResult(platform.code(), content.readme(), content.metadataJson(),
                publication.getId(), preflight);
    }

    /** 标记已发布（外部平台发布动作完成后）。 */
    @Transactional
    public PublicModelCardView publish(Long id) {
        ModelArtifact artifact = find(id);
        requireStatus(artifact, Set.of(PublicationStatus.EXPORTED), "仅已导出公开卡可标记发布");
        artifact.setPublicationStatus(PublicationStatus.PUBLISHED.wire());
        artifact.setPublicationPublishedAt(OffsetDateTime.now());
        artifact.setPublicationUpdatedAt(OffsetDateTime.now());
        artifactRepository.update(artifact);
        audit(artifact, "PUBLIC_PUBLISH", "{}");
        return view(artifact);
    }

    /** 版本列表（倒序）。 */
    public List<PublicCardVersionView> versions(Long id) {
        find(id);
        return versionRepository.list(id, 50).stream()
                .map(v -> new PublicCardVersionView(v.getVersionNo(), v.getStatus(), v.getActor(),
                        v.getCreatedAt(), v.getPublicCardJson()))
                .toList();
    }

    /** 字段级 diff；未指定版本时比较最近两个版本。 */
    public List<PublicCardDiffItem> diff(Long id, Integer fromVersion, Integer toVersion) {
        find(id);
        List<ArtifactPublicCardVersion> versions = versionRepository.list(id, 50);
        if (versions.size() < 2) return List.of();
        ArtifactPublicCardVersion to = resolveVersion(versions, toVersion, 0);
        ArtifactPublicCardVersion from = resolveVersion(versions, fromVersion, 1);
        return compare(from.getPublicCardJson(), to.getPublicCardJson());
    }

    /** 回滚到指定版本；回滚后状态为 draft。 */
    @Transactional
    public PublicModelCardView rollback(Long id, int versionNo) {
        ModelArtifact artifact = find(id);
        requireStatus(artifact, EDITABLE, "当前状态不可回滚");
        ArtifactPublicCardVersion version = versionRepository.findByVersion(id, versionNo)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "公开卡版本不存在"));
        ObjectNode card = PublicModelCardSupport.parse(version.getPublicCardJson());
        artifact.setPublicModelCardJson(card.toString());
        artifact.setPublicationStatus(PublicationStatus.DRAFT.wire());
        clearReview(artifact);
        artifact.setPublicationUpdatedAt(OffsetDateTime.now());
        int next = nextVersion(artifact);
        artifactRepository.update(artifact);
        saveVersion(artifact, card, next);
        audit(artifact, "PUBLIC_ROLLBACK", "{\"fromVersion\":" + versionNo
                + ",\"toVersion\":" + next + "}");
        return view(artifact);
    }

    /** 可用平台模板。 */
    public List<PublicationPlatform> platforms() {
        return List.of(PublicationPlatform.values());
    }

    private void review(ModelArtifact artifact, PublicationStatus status, String note) {
        artifact.setPublicationStatus(status.wire());
        artifact.setPublicationReviewedBy(actor());
        artifact.setPublicationReviewedAt(OffsetDateTime.now());
        artifact.setPublicationReviewNote(note == null ? null : note.trim());
        artifact.setPublicationUpdatedAt(OffsetDateTime.now());
        artifactRepository.update(artifact);
    }

    private void requireEditable(ModelArtifact artifact) {
        if (artifact.getPublicationStatus() == null) return;
        PublicationStatus status = PublicationStatus.fromWire(artifact.getPublicationStatus());
        if (status == PublicationStatus.PENDING_APPROVAL) {
            throw new BizException(ErrorCode.INVALID_PARAM, "审批中的公开卡不可编辑");
        }
        if (status == PublicationStatus.PUBLISHED) {
            throw new BizException(ErrorCode.INVALID_PARAM, "已发布的公开卡不可直接编辑");
        }
        if (!EDITABLE.contains(status)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "当前状态不可编辑");
        }
    }

    private void requireStatus(ModelArtifact artifact, Set<PublicationStatus> allowed, String message) {
        PublicationStatus status = PublicationStatus.fromWire(artifact.getPublicationStatus());
        if (!allowed.contains(status)) {
            throw new BizException(ErrorCode.INVALID_PARAM, message);
        }
    }

    private void requirePreflight(PublicPreflightResult preflight, boolean acknowledgeWarnings) {
        if (!preflight.ready()) {
            throw new BizException(ErrorCode.ARTIFACT_RELEASE_GATE_FAILED,
                    "公开预检未通过：" + failureMessages(preflight));
        }
        if (preflight.warnCount() > 0 && !acknowledgeWarnings) {
            throw new BizException(ErrorCode.ARTIFACT_RELEASE_GATE_FAILED,
                    "公开预检存在警告项，请确认后再继续");
        }
    }

    private void clearReview(ModelArtifact artifact) {
        artifact.setPublicationSubmittedBy(null);
        artifact.setPublicationSubmittedAt(null);
        artifact.setPublicationReviewedBy(null);
        artifact.setPublicationReviewedAt(null);
        artifact.setPublicationReviewNote(null);
    }

    private int nextVersion(ModelArtifact artifact) {
        int next = (artifact.getPublicationVersion() == null ? 0 : artifact.getPublicationVersion()) + 1;
        artifact.setPublicationVersion(next);
        return next;
    }

    private void saveVersion(ModelArtifact artifact, ObjectNode card, int version) {
        ArtifactPublicCardVersion snapshot = new ArtifactPublicCardVersion();
        snapshot.setArtifactId(artifact.getId());
        snapshot.setVersionNo(version);
        snapshot.setPublicCardJson(card.toString());
        snapshot.setStatus(artifact.getPublicationStatus());
        snapshot.setActor(actor());
        versionRepository.save(snapshot);
    }

    private ArtifactPublicCardVersion resolveVersion(List<ArtifactPublicCardVersion> versions,
                                                     Integer versionNo, int fallbackIndex) {
        if (versionNo != null) {
            return versions.stream().filter(v -> versionNo.equals(v.getVersionNo())).findFirst()
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "公开卡版本不存在"));
        }
        return versions.get(fallbackIndex);
    }

    private List<PublicCardDiffItem> compare(String fromJson, String toJson) {
        JsonNode from = parseNode(fromJson);
        JsonNode to = parseNode(toJson);
        Set<String> fields = new java.util.LinkedHashSet<>();
        from.fieldNames().forEachRemaining(fields::add);
        to.fieldNames().forEachRemaining(fields::add);
        List<PublicCardDiffItem> items = new ArrayList<>();
        for (String field : fields) {
            String before = value(from.path(field));
            String after = value(to.path(field));
            if (!before.equals(after)) items.add(new PublicCardDiffItem(field, before, after));
        }
        return items;
    }

    private String value(JsonNode node) {
        if (node.isMissingNode() || node.isNull()) return "";
        return node.isContainerNode() ? node.toString() : node.asText();
    }

    private JsonNode parseNode(String json) {
        try {
            return objectMapper.readTree(json == null ? "{}" : json);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private PublicModelCardView view(ModelArtifact artifact) {
        return new PublicModelCardView(artifact.getPublicModelCardJson(), status(artifact),
                artifact.getPublicationTarget(), artifact.getPublicationSubmittedBy(),
                artifact.getPublicationSubmittedAt(), artifact.getPublicationReviewedBy(),
                artifact.getPublicationReviewedAt(), artifact.getPublicationReviewNote(),
                artifact.getPublicationVersion() == null ? 0 : artifact.getPublicationVersion(),
                artifact.getPublicationPublishedAt());
    }

    private ModelArtifact find(Long id) {
        return artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
    }

    private ObjectNode card(ModelArtifact artifact) {
        return PublicModelCardSupport.parse(artifact.getPublicModelCardJson());
    }

    private String status(ModelArtifact artifact) {
        return artifact.getPublicationStatus() == null ? PublicationStatus.DRAFT.wire()
                : artifact.getPublicationStatus();
    }

    private String failureMessages(PublicPreflightResult result) {
        List<String> failures = result.checks().stream()
                .filter(check -> "FAIL".equals(check.status()))
                .map(PublicPreflightCheck::message)
                .toList();
        return String.join("；", failures);
    }

    private String snapshot(PublicationPlatform platform, PublicExportContent content,
                            String provenanceJson) {
        ObjectNode snapshot = objectMapper.createObjectNode();
        snapshot.put("target", platform.code());
        snapshot.put("readme", content.readme());
        snapshot.put("metadataJson", content.metadataJson());
        if (provenanceJson != null && !provenanceJson.isBlank()) {
            try {
                snapshot.set("provenance", objectMapper.readTree(provenanceJson));
            } catch (Exception ignored) {
                // 来源快照解析失败不阻断导出
            }
        }
        return snapshot.toString();
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("公开导出序列化失败", ex);
        }
    }

    private String actor() {
        String actor = AuditUser.current();
        return actor == null || actor.isBlank() ? "system" : actor;
    }

    private void audit(ModelArtifact artifact, String action, String detailJson) {
        try {
            ArtifactAudit audit = new ArtifactAudit();
            audit.setArtifactId(artifact.getId());
            audit.setAction(action);
            audit.setFromStage(artifact.getStage() == null ? null : artifact.getStage().wire());
            audit.setToStage(artifact.getStage() == null ? null : artifact.getStage().wire());
            audit.setFromStatus(artifact.getStatus() == null ? null : artifact.getStatus().wire());
            audit.setToStatus(artifact.getStatus() == null ? null : artifact.getStatus().wire());
            audit.setActor(actor());
            audit.setDetailJson(detailJson);
            auditRepository.save(audit);
        } catch (RuntimeException ignored) {
            // 审计 best-effort，不阻断主流程
        }
    }
}
