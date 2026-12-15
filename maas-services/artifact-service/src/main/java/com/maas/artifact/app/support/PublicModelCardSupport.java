package com.maas.artifact.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.artifact.app.dto.PublicPreflightCheck;
import com.maas.artifact.app.dto.PublicPreflightResult;
import com.maas.artifact.app.dto.PublicationLaneView;
import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.vo.ArtifactStage;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 公开 Model Card 解析、草稿与预检。
 *
 * <p>分层：app/support。只做确定性校验与投影，不调用外部服务或 LLM。</p>
 */
public final class PublicModelCardSupport {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_TEXT = 8000;
    private static final Set<String> INTERNAL_LICENSES = Set.of("internal-only", "proprietary");
    private static final Set<String> PUBLIC_LICENSES = Set.of(
            "apache-2.0", "mit", "bsd-3-clause", "cc-by-4.0",
            "llama community license", "qwen license");
    private static final Set<String> TEXT_FIELDS = Set.of(
            "publicName", "publicVersion", "baseModel", "baseModelLicense", "taskType",
            "pipelineTag", "intendedUse", "outOfScope", "trainingDataSummary", "limitations",
            "ethicalConsiderations", "evaluationSummary", "citation", "publicContact");
    private static final List<Pattern> SENSITIVE_PATTERNS = List.of(
            Pattern.compile("(?i)(tenant_id|x-tenant|租户|internal-only|公司内部)"),
            Pattern.compile("(?i)\\b(localhost|127\\.0\\.0\\.1|10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}"
                    + "|192\\.168\\.\\d{1,3}\\.\\d{1,3}|172\\.(?:1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3})\\b"),
            Pattern.compile("(?i)(s3://|minio|nacos|redis://|postgres(?:ql)?://|maas-)"),
            Pattern.compile("(?i)(password|passwd|secret|access[_-]?key|api[_-]?key|token)\\s*[:=]"),
            Pattern.compile("(?<!\\d)\\d{15,20}(?!\\d)"),
            Pattern.compile("(?i)@(internal|corp|local|maas|example)\\.[a-z]{2,}"));
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private PublicModelCardSupport() {
    }

    /** 解析公开卡对象；非法 JSON 抛 IllegalArgumentException。 */
    public static ObjectNode parse(String json) {
        if (json == null || json.isBlank()) {
            return MAPPER.createObjectNode();
        }
        try {
            JsonNode node = MAPPER.readTree(json);
            if (!node.isObject()) {
                throw new IllegalArgumentException("公开 Model Card 必须是 JSON 对象");
            }
            ObjectNode card = (ObjectNode) node;
            card.put("schemaVersion", 1);
            return card;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("公开 Model Card 不是合法 JSON", ex);
        }
    }

    /** 从内部卡与制品元数据生成公开草稿。 */
    public static ObjectNode draft(ModelArtifact artifact) {
        ObjectNode card = MAPPER.createObjectNode();
        ObjectNode internal = parseInternal(artifact.getModelCardJson());
        card.put("schemaVersion", 1);
        card.put("publicName", artifact.getName() == null ? "" : artifact.getName());
        card.put("publicVersion", "v1.0.0");
        String internalLicense = text(internal, "license");
        card.put("license", isPublicLicense(internalLicense) ? internalLicense : "");
        card.put("baseModel", artifact.getBaseModelId() == null ? "" : String.valueOf(artifact.getBaseModelId()));
        card.put("baseModelLicense", "");
        card.set("languages", MAPPER.createArrayNode());
        card.put("taskType", "");
        card.put("pipelineTag", "");
        ArrayNode tags = MAPPER.createArrayNode();
        if (artifact.getArtifactType() != null) tags.add(artifact.getArtifactType().wire());
        if (artifact.getSourceType() != null) tags.add(artifact.getSourceType());
        card.set("tags", tags);
        card.put("intendedUse", text(internal, "intendedUse"));
        card.put("outOfScope", text(internal, "outOfScope"));
        card.put("trainingDataSummary", text(internal, "trainingData"));
        card.put("limitations", text(internal, "limitations"));
        card.put("ethicalConsiderations", text(internal, "ethicalConsiderations"));
        card.put("evaluationSummary", evalSummary(artifact.getEvalSummaryJson()));
        card.put("citation", "");
        card.put("publicContact", "");
        card.put("commercialUse", false);
        card.put("accessType", "open");
        return card;
    }

    /** 公开基座衍生的非训练型压缩：快速生成公开卡。 */
    public static ObjectNode draftFast(ModelArtifact artifact, PublicationLaneView lane) {
        ObjectNode card = MAPPER.createObjectNode();
        ObjectNode internal = parseInternal(artifact.getModelCardJson());
        String repo = lane.baseModel() == null ? "" : lane.baseModel();
        String shortName = repo.contains("/") ? repo.substring(repo.lastIndexOf('/') + 1) : repo;
        card.put("schemaVersion", 1);
        card.put("publicName", shortName + "-" + nullSafe(lane.method()) + "-" + nullSafe(lane.precision()));
        card.put("publicVersion", "v1.0.0");
        card.put("license", lane.baseModelLicense());
        card.put("baseModel", repo);
        card.put("baseModelLicense", lane.baseModelLicense());
        card.set("languages", MAPPER.createArrayNode());
        card.put("taskType", lane.taskType());
        card.put("pipelineTag", lane.taskType());
        ArrayNode tags = MAPPER.createArrayNode();
        lane.tags().forEach(tags::add);
        card.set("tags", tags);
        card.put("intendedUse", fallback(text(internal, "intendedUse"),
                "基于公开基座模型 " + repo + " 的压缩版本，用于与基座模型相同的任务场景；具体业务用途由使用方评估。"));
        card.put("outOfScope", fallback(text(internal, "outOfScope"),
                "不用于高风险自动决策、医疗诊断、法律意见或安全关键系统；不得替代人工复核。"));
        card.put("trainingDataSummary", "基于公开基座模型 " + repo
                + " 压缩，未进行新的领域训练；校准数据：" + lane.calibrationSummary() + "。");
        card.put("limitations", fallback(text(internal, "limitations"),
                "继承基座模型限制；" + nullSafe(lane.method()) + " " + nullSafe(lane.precision())
                        + " 压缩可能引入精度损失，需在目标业务集复测。"));
        card.put("ethicalConsiderations", fallback(text(internal, "ethicalConsiderations"),
                "输出仅作辅助建议，必须人工复核；量化/剪枝不改变原模型许可与责任边界。"));
        card.put("evaluationSummary", evalSummary(artifact.getEvalSummaryJson()));
        card.put("citation", "");
        card.put("publicContact", "");
        card.put("commercialUse", lane.commercialUse());
        card.put("accessType", "open");
        return card;
    }

    private static String nullSafe(String value) {
        return value == null || value.isBlank() ? "compressed" : value;
    }

    private static String fallback(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    /** 公开预检：ready 表示无 FAIL；WARN 需导出时确认。 */
    public static PublicPreflightResult preflight(ModelArtifact artifact, ObjectNode card) {
        List<PublicPreflightCheck> checks = new ArrayList<>();
        if (artifact.getStage() != ArtifactStage.PROD) {
            add(checks, "stage", "FAIL", "仅 PROD 制品可公开发布");
        } else {
            add(checks, "stage", "PASS", "制品已处于 PROD");
        }
        require(checks, card, "publicName", "公开模型名称");
        if (text(card, "publicVersion").isBlank()) {
            add(checks, "publicVersion", "WARN", "建议填写公开版本号");
        }
        checkLicense(checks, text(card, "license"), "license", "公开许可证", true);
        String baseModel = text(card, "baseModel");
        if (baseModel.isBlank()) {
            add(checks, "baseModel", "FAIL", "缺少公开基座模型仓库 ID");
        } else if (baseModel.matches("\\d{10,}")) {
            add(checks, "baseModel", "WARN", "基座模型仍为内部 ID，请替换为公开仓库 ID");
        } else {
            add(checks, "baseModel", "PASS", "公开基座模型已填写");
        }
        checkLicense(checks, text(card, "baseModelLicense"), "baseModelLicense", "基座模型许可证", false);
        List<String> languages = strings(card, "languages");
        if (languages.isEmpty()) {
            add(checks, "languages", "WARN", "建议填写至少一种语言");
        } else {
            add(checks, "languages", "PASS", "语言已填写");
        }
        warnIfBlank(checks, card, "taskType", "任务类型");
        warnIfBlank(checks, card, "pipelineTag", "pipeline tag");
        warnIfBlank(checks, card, "intendedUse", "预期用途");
        warnIfBlank(checks, card, "outOfScope", "不适用范围");
        warnIfBlank(checks, card, "trainingDataSummary", "训练数据摘要");
        warnIfBlank(checks, card, "limitations", "限制与风险");
        warnIfBlank(checks, card, "evaluationSummary", "评测摘要");
        String contact = text(card, "publicContact");
        if (contact.isBlank()) {
            add(checks, "publicContact", "WARN", "建议填写公开联系人");
        } else if (!EMAIL.matcher(contact).matches()) {
            add(checks, "publicContact", "WARN", "公开联系人不是有效邮箱");
        } else {
            add(checks, "publicContact", "PASS", "公开联系人已填写");
        }
        String accessType = text(card, "accessType");
        if (!"open".equals(accessType) && !"gated".equals(accessType)) {
            add(checks, "accessType", "WARN", "访问类型未填写，按 open 处理");
        }
        if (strings(card, "tags").isEmpty()) {
            add(checks, "tags", "WARN", "建议补充公开标签");
        }
        int before = checks.size();
        for (String issue : sensitiveIssues(card)) {
            add(checks, "sensitive", "FAIL", issue);
        }
        if (checks.size() == before) {
            add(checks, "sensitive", "PASS", "未发现明显敏感信息");
        }
        int fail = (int) checks.stream().filter(c -> "FAIL".equals(c.status())).count();
        int warn = (int) checks.stream().filter(c -> "WARN".equals(c.status())).count();
        return new PublicPreflightResult(fail == 0, fail, warn, checks);
    }

    /** 读取文本字段。 */
    public static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() ? value.asText().trim() : "";
    }

    /** 读取字符串数组。 */
    public static List<String> strings(JsonNode node, String field) {
        List<String> values = new ArrayList<>();
        JsonNode value = node.path(field);
        if (value.isArray()) {
            value.forEach(item -> {
                if (item.isTextual() && !item.asText().isBlank()) values.add(item.asText().trim());
            });
        }
        return values;
    }

    /** 读取布尔字段。 */
    public static boolean bool(JsonNode node, String field, boolean fallback) {
        JsonNode value = node.path(field);
        return value.isBoolean() ? value.asBoolean() : fallback;
    }

    private static void require(List<PublicPreflightCheck> checks, JsonNode card,
                                String field, String label) {
        String value = text(card, field);
        if (value.isBlank() || ModelCardSupport.isPlaceholderText(value)) {
            add(checks, field, "FAIL", label + "缺失或为占位内容");
        } else if (value.length() > MAX_TEXT) {
            add(checks, field, "FAIL", label + "过长");
        } else {
            add(checks, field, "PASS", label + "已填写");
        }
    }

    private static void checkLicense(List<PublicPreflightCheck> checks, String value,
                                     String code, String label, boolean missingFails) {
        if (value.isBlank()) {
            add(checks, code, missingFails ? "FAIL" : "WARN",
                    missingFails ? label + "缺失" : "建议补充" + label);
        } else if (isInternalLicense(value)) {
            add(checks, code, "FAIL", label + "不能是内部/专有许可");
        } else if (!isPublicLicense(value)) {
            add(checks, code, "WARN", label + "为自定义值，需人工确认");
        } else {
            add(checks, code, "PASS", label + "已填写");
        }
    }

    private static void warnIfBlank(List<PublicPreflightCheck> checks, JsonNode card,
                                    String field, String label) {
        String value = text(card, field);
        if (value.isBlank() || ModelCardSupport.isPlaceholderText(value)) {
            add(checks, field, "WARN", "建议填写" + label);
        } else if (value.length() > MAX_TEXT) {
            add(checks, field, "WARN", label + "过长");
        } else {
            add(checks, field, "PASS", label + "已填写");
        }
    }

    private static Set<String> sensitiveIssues(JsonNode card) {
        Set<String> issues = new LinkedHashSet<>();
        for (String field : TEXT_FIELDS) {
            String value = text(card, field);
            if (value.isBlank()) continue;
            for (Pattern pattern : SENSITIVE_PATTERNS) {
                if (pattern.matcher(value).find()) {
                    issues.add("字段 " + field + " 疑似包含内部地址/凭据/租户信息");
                }
            }
            Matcher emails = EMAIL.matcher(value);
            while (emails.find()) {
                if (!"publicContact".equals(field)) {
                    issues.add("字段 " + field + " 包含未授权邮箱");
                }
            }
        }
        return issues;
    }

    private static boolean isInternalLicense(String value) {
        return INTERNAL_LICENSES.contains(value.toLowerCase(Locale.ROOT));
    }

    private static boolean isPublicLicense(String value) {
        return PUBLIC_LICENSES.contains(value.toLowerCase(Locale.ROOT));
    }

    private static ObjectNode parseInternal(String json) {
        if (json == null || json.isBlank()) return MAPPER.createObjectNode();
        try {
            JsonNode node = MAPPER.readTree(json);
            return node.isObject() ? (ObjectNode) node : MAPPER.createObjectNode();
        } catch (Exception ignored) {
            return MAPPER.createObjectNode();
        }
    }

    private static String evalSummary(String json) {
        ObjectNode eval = parseInternal(json);
        if (eval.isEmpty()) return "";
        String score = eval.path("score").isNumber() ? eval.path("score").asText() : "";
        boolean passed = eval.path("gatePassed").asBoolean(false);
        return (score.isBlank() ? "已完成评测" : "评测分数 " + score)
                + "；门禁" + (passed ? "通过" : "未通过") + "。";
    }

    private static void add(List<PublicPreflightCheck> checks, String code,
                            String status, String message) {
        checks.add(new PublicPreflightCheck(code, status, message));
    }
}
