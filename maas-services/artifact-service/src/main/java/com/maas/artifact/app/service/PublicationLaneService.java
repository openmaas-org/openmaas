package com.maas.artifact.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.artifact.app.dto.PublicationLaneView;
import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.repository.ModelArtifactRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 公开发布通道判定：按整条压缩血缘判断公开基座衍生的非训练型压缩。
 *
 * <p>分层：app/service。判定只读，不修改制品。</p>
 */
@Service
public class PublicationLaneService {

    private static final Set<String> FAST_METHODS = Set.of("gptq", "awq", "gguf", "prune");
    private static final Set<String> PUBLIC_SOURCES = Set.of("hf", "huggingface", "modelscope");
    private static final Set<String> PUBLIC_LICENSES = Set.of(
            "apache", "apache-2.0", "mit", "bsd", "bsd-3-clause", "cc-by", "cc-by-4.0",
            "cc-by-nc-4.0", "cc-by-nc-sa-4.0", "llama", "qwen", "gemma", "deepseek");
    private final ModelArtifactRepository artifactRepository;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final PublicationPolicyService policyService;

    public PublicationLaneService(ModelArtifactRepository artifactRepository, JdbcTemplate jdbc,
                                  ObjectMapper objectMapper,
                                  PublicationPolicyService policyService) {
        this.artifactRepository = artifactRepository;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.policyService = policyService;
    }

    /** 判定制品发布通道。 */
    public PublicationLaneView detect(Long artifactId) {
        Lineage lineage = resolve(artifactId, 0, new HashSet<>());
        PublicationPolicyService.Policy policy = policyService.current();
        List<String> reasons = new ArrayList<>(lineage.issues());
        List<String> warnings = new ArrayList<>();
        if (!policy.fastEnabled()) {
            reasons.add("租户策略未启用快速发布通道");
        }
        if (lineage.training()) {
            reasons.add("压缩链包含非压缩来源制品");
        }
        for (String method : lineage.methods()) {
            if (!FAST_METHODS.contains(method.toLowerCase(Locale.ROOT))) {
                reasons.add("压缩链包含非快速方法：" + method);
            }
        }
        if (!lineage.calibrationPublic() && lineage.issues().stream()
                .noneMatch(issue -> issue.startsWith("校准集"))) {
            reasons.add("压缩链包含非公开校准集");
        }
        BaseModelRow base = lineage.base();
        if (base == null) {
            reasons.add("压缩链未找到基座模型元数据");
        } else {
            if (!PUBLIC_SOURCES.contains(base.source().toLowerCase(Locale.ROOT))
                    || base.repoId() == null || base.repoId().isBlank()) {
                reasons.add("基座模型不是公开来源");
            }
            if (base.isInternalLicense()) {
                reasons.add("基座许可证为内部/专有许可，不能公开快速发布");
            } else if (!base.hasPublicLicense()) {
                warnings.add("基座 " + base.repoId()
                        + " 缺少可识别的公开许可证，请人工确认并填写");
            }
            if (base.repoId() != null && base.repoId().toLowerCase(Locale.ROOT)
                    .startsWith("hf-internal-testing/")) {
                warnings.add("基座是测试构造模型，发布前请确认其来源和许可");
            }
        }
        boolean eligible = reasons.isEmpty();
        return new PublicationLaneView(eligible ? "fast" : "standard", eligible, reasons, warnings,
                base == null ? "" : base.repoId(),
                base == null ? "" : publicLicense(base.effectiveLicense()),
                base == null ? "" : base.effectiveLicense(),
                base != null && base.commercialOk(),
                lineage.currentMethod(), lineage.currentPrecision(),
                base == null || base.taskType().isBlank() ? "text-generation" : base.taskType(),
                lineage.names(), tags(base, lineage.methods()),
                lineage.calibrationPublic(), lineage.calibrationSummary());
    }

    private Lineage resolve(Long artifactId, int depth, Set<Long> visited) {
        if (depth > 8 || !visited.add(artifactId)) {
            return new Lineage(null, List.of(), List.of(), List.of(), true,
                    List.of("压缩血缘过深或存在循环引用"), null, null);
        }
        ModelArtifact artifact = artifactRepository.findById(artifactId).orElse(null);
        if (artifact == null) {
            return new Lineage(null, List.of(), List.of(), List.of(), false,
                    List.of("压缩链中存在不存在的制品 " + artifactId), null, null);
        }
        List<String> issues = new ArrayList<>();
        List<String> methods = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<DatasetRow> datasets = new ArrayList<>();
        boolean training = !"compression".equalsIgnoreCase(artifact.getSourceType());
        if (training) issues.add("压缩链包含非压缩来源制品：" + artifact.getName());
        CompressionRow compression = compression(artifact);
        if (compression != null) {
            if (compression.method() != null) methods.add(compression.method().toLowerCase(Locale.ROOT));
            if (compression.calibrationDatasetId() != null) {
                DatasetRow dataset = dataset(compression.calibrationDatasetId());
                if (dataset == null || !dataset.isPublic()) {
                    issues.add("校准集不是公开数据：" + artifact.getName());
                }
                if (dataset != null) datasets.add(dataset);
            }
            if (compression.sourceArtifactId() != null) {
                Lineage source = resolve(compression.sourceArtifactId(), depth + 1, visited);
                training |= source.training();
                issues.addAll(source.issues());
                methods.addAll(source.methods());
                names.addAll(source.names());
                datasets.addAll(source.datasets());
                BaseModelRow base = source.base();
                if (base != null) {
                    names.add(artifact.getName());
                    return new Lineage(base, methods, datasets, names, training, issues,
                            compression.targetQuant(), firstMethod(compression, methods));
                }
            }
        }
        BaseModelRow base = baseModel(artifact.getBaseModelId());
        names.add(artifact.getName());
        if (base == null && artifact.getParentArtifactId() != null) {
            Lineage parent = resolve(artifact.getParentArtifactId(), depth + 1, visited);
            training |= parent.training();
            issues.addAll(parent.issues());
            methods.addAll(parent.methods());
            datasets.addAll(parent.datasets());
            List<String> lineageNames = new ArrayList<>(parent.names());
            lineageNames.add(artifact.getName());
            return new Lineage(parent.base(), methods, datasets, lineageNames, training, issues,
                    compression == null ? null : compression.targetQuant(),
                    firstMethod(compression, methods));
        }
        return new Lineage(base, methods, datasets, names, training, issues,
                compression == null ? null : compression.targetQuant(),
                firstMethod(compression, methods));
    }

    private String firstMethod(CompressionRow current, List<String> methods) {
        return current != null && current.method() != null ? current.method() : methods.stream().findFirst().orElse(null);
    }

    private BaseModelRow baseModel(Long id) {
        if (id == null) return null;
        List<BaseModelRow> rows = jdbc.query("""
                SELECT source,source_repo_id,license_type,license_commercial_ok,tags,task_type
                FROM base_model.base_model WHERE id=?
                """, (rs, i) -> new BaseModelRow(
                rs.getString("source") == null ? "" : rs.getString("source"),
                rs.getString("source_repo_id"), rs.getString("license_type") == null ? "" : rs.getString("license_type"),
                rs.getBoolean("license_commercial_ok"), rs.getString("tags"),
                rs.getString("task_type") == null ? "" : rs.getString("task_type")), id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private CompressionRow compression(ModelArtifact artifact) {
        List<CompressionRow> rows;
        if (artifact.getSourceJobId() != null) {
            rows = jdbc.query("""
                    SELECT method,target_quant,calibration_dataset_id,source_artifact_id,source_model_id
                    FROM compress.compression_job WHERE id=?
                    """, (rs, i) -> new CompressionRow(rs.getString("method"),
                    rs.getString("target_quant"), rs.getObject("calibration_dataset_id", Long.class),
                    rs.getObject("source_artifact_id", Long.class),
                    rs.getObject("source_model_id", Long.class)), artifact.getSourceJobId());
        } else {
            rows = jdbc.query("""
                    SELECT method,target_quant,calibration_dataset_id,source_artifact_id,source_model_id
                    FROM compress.compression_job WHERE output_artifact_id=?
                    ORDER BY created_at DESC LIMIT 1
                    """, (rs, i) -> new CompressionRow(rs.getString("method"),
                    rs.getString("target_quant"), rs.getObject("calibration_dataset_id", Long.class),
                    rs.getObject("source_artifact_id", Long.class),
                    rs.getObject("source_model_id", Long.class)), artifact.getId());
        }
        return rows.isEmpty() ? null : rows.get(0);
    }

    private DatasetRow dataset(Long id) {
        if (id == null) return null;
        List<DatasetRow> rows = jdbc.query("""
                SELECT origin,source_repo_id,license_json FROM dataset.dataset WHERE id=? AND deleted=0
                """, (rs, i) -> new DatasetRow(rs.getString("origin"),
                rs.getString("source_repo_id"), rs.getString("license_json")), id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<String> tags(BaseModelRow base, List<String> methods) {
        List<String> tags = new ArrayList<>();
        if (base != null) tags.addAll(parseTags(base.tags()));
        tags.addAll(methods);
        tags.add("compressed");
        return tags.stream().distinct().limit(20).toList();
    }

    private List<String> parseTags(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            JsonNode node = objectMapper.readTree(raw);
            List<String> values = new ArrayList<>();
            if (node.isArray()) node.forEach(item -> values.add(item.asText()));
            return values.stream().filter(v -> !v.isBlank()).toList();
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String publicLicense(String license) {
        return switch (license.toLowerCase(Locale.ROOT)) {
            case "apache", "apache-2.0" -> "Apache-2.0";
            case "mit" -> "MIT";
            case "bsd", "bsd-3-clause" -> "BSD-3-Clause";
            case "cc-by", "cc-by-4.0" -> "CC-BY-4.0";
            case "cc-by-nc-4.0" -> "CC-BY-NC-4.0";
            case "cc-by-nc-sa-4.0" -> "CC-BY-NC-SA-4.0";
            case "llama" -> "Llama Community License";
            case "qwen" -> "Qwen License";
            case "gemma" -> "Gemma Terms of Use";
            case "deepseek" -> "DeepSeek License";
            default -> license;
        };
    }

    private record BaseModelRow(String source, String repoId, String licenseType,
                                boolean commercialOk, String tags, String taskType) {
        String effectiveLicense() {
            if (PUBLIC_LICENSES.contains(licenseType.toLowerCase(Locale.ROOT))) return licenseType;
            if (tags == null || tags.isBlank()) return licenseType;
            for (String tag : tags.replace("[", "").replace("]", "").replace("\"", "").split(",")) {
                String value = tag.trim().toLowerCase(Locale.ROOT);
                if (value.startsWith("license:")) {
                    String license = value.substring("license:".length()).trim();
                    if (PUBLIC_LICENSES.contains(license)) return license;
                }
            }
            return licenseType;
        }

        boolean hasPublicLicense() {
            return PUBLIC_LICENSES.contains(effectiveLicense().toLowerCase(Locale.ROOT));
        }

        boolean isInternalLicense() {
            String license = effectiveLicense().toLowerCase(Locale.ROOT);
            return "internal-only".equals(license) || "proprietary".equals(license);
        }
    }

    private record CompressionRow(String method, String targetQuant, Long calibrationDatasetId,
                                  Long sourceArtifactId, Long sourceModelId) {
    }

    private record DatasetRow(String origin, String repoId, String licenseJson) {
        boolean isPublic() {
            return ("huggingface".equalsIgnoreCase(origin) || "modelscope".equalsIgnoreCase(origin))
                    && repoId != null && !repoId.isBlank();
        }

        String summary() {
            return (origin == null ? "unknown" : origin) + " / " + (repoId == null ? "—" : repoId);
        }
    }

    private record Lineage(BaseModelRow base, List<String> methods, List<DatasetRow> datasets,
                           List<String> names, boolean training, List<String> issues,
                           String currentPrecision, String currentMethod) {
        boolean calibrationPublic() {
            return datasets.stream().allMatch(DatasetRow::isPublic)
                    && issues.stream().noneMatch(issue -> issue.startsWith("校准集"));
        }

        String calibrationSummary() {
            if (datasets.isEmpty()) return "未记录校准集";
            return datasets.stream().map(DatasetRow::summary).distinct().reduce((a, b) -> a + "；" + b).orElse("未记录校准集");
        }
    }
}
