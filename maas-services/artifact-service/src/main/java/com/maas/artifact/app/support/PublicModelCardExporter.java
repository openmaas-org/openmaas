package com.maas.artifact.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.artifact.app.dto.PublicExportContent;
import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.vo.PublicationPlatform;

import java.util.Locale;

/** 生成 Hugging Face / ModelScope README 与平台元数据。 */
public final class PublicModelCardExporter {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PublicModelCardExporter() {
    }

    /** 生成导出内容；target 仅影响元数据，README 保持平台通用。 */
    public static PublicExportContent build(ModelArtifact artifact, ObjectNode card,
                                            PublicationPlatform platform) {
        String readme = readme(artifact, card, platform);
        ObjectNode metadata = MAPPER.createObjectNode();
        metadata.put("target", platform.code());
        metadata.put("platformLabel", platform.label());
        metadata.put("name", PublicModelCardSupport.text(card, "publicName"));
        metadata.put("version", PublicModelCardSupport.text(card, "publicVersion"));
        metadata.put("license", PublicModelCardSupport.text(card, "license"));
        metadata.put("baseModel", PublicModelCardSupport.text(card, "baseModel"));
        metadata.put("pipelineTag", PublicModelCardSupport.text(card, "pipelineTag"));
        metadata.put("taskType", PublicModelCardSupport.text(card, "taskType"));
        metadata.put("accessType", PublicModelCardSupport.text(card, "accessType"));
        metadata.put("commercialUse", PublicModelCardSupport.bool(card, "commercialUse", false));
        ArrayNode languages = metadata.putArray("languages");
        PublicModelCardSupport.strings(card, "languages").forEach(languages::add);
        ArrayNode tags = metadata.putArray("tags");
        PublicModelCardSupport.strings(card, "tags").forEach(tags::add);
        metadata.set("evalSummary", parse(artifact.getEvalSummaryJson()));
        return new PublicExportContent(readme, metadata.toPrettyString());
    }

    private static String readme(ModelArtifact artifact, ObjectNode card,
                                 PublicationPlatform platform) {
        StringBuilder out = new StringBuilder();
        out.append("---\n");
        out.append("license: ").append(yaml(license(card))).append('\n');
        out.append("language:\n");
        for (String language : PublicModelCardSupport.strings(card, "languages")) {
            out.append("  - ").append(yaml(language)).append('\n');
        }
        out.append("tags:\n");
        for (String tag : PublicModelCardSupport.strings(card, "tags")) {
            out.append("  - ").append(yaml(tag)).append('\n');
        }
        out.append("base_model: ").append(yaml(PublicModelCardSupport.text(card, "baseModel"))).append('\n');
        out.append("pipeline_tag: ").append(yaml(PublicModelCardSupport.text(card, "pipelineTag"))).append('\n');
        if (platform.modelIndex()) appendModelIndex(out, artifact, card);
        out.append("---\n\n");
        out.append("# ").append(PublicModelCardSupport.text(card, "publicName")).append("\n\n");
        String version = PublicModelCardSupport.text(card, "publicVersion");
        if (!version.isBlank()) out.append("Version: ").append(version).append("\n\n");
        section(out, "Intended Use", PublicModelCardSupport.text(card, "intendedUse"));
        section(out, "Out-of-Scope Use", PublicModelCardSupport.text(card, "outOfScope"));
        section(out, "Training Data", PublicModelCardSupport.text(card, "trainingDataSummary"));
        section(out, "Evaluation", PublicModelCardSupport.text(card, "evaluationSummary"));
        section(out, "Limitations", PublicModelCardSupport.text(card, "limitations"));
        section(out, "Ethical Considerations", PublicModelCardSupport.text(card, "ethicalConsiderations"));
        String citation = PublicModelCardSupport.text(card, "citation");
        if (!citation.isBlank()) section(out, "Citation", citation);
        String contact = PublicModelCardSupport.text(card, "publicContact");
        if (!contact.isBlank()) section(out, "Contact", contact);
        out.append("## License\n\n").append(license(card)).append("。")
                .append("基座模型许可：").append(PublicModelCardSupport.text(card, "baseModelLicense"))
                .append("；访问类型：").append(PublicModelCardSupport.text(card, "accessType"))
                .append("；允许商用：").append(PublicModelCardSupport.bool(card, "commercialUse", false) ? "是" : "否")
                .append("。\n");
        return out.toString();
    }

    private static void appendModelIndex(StringBuilder out, ModelArtifact artifact, ObjectNode card) {
        JsonNode eval = parse(artifact.getEvalSummaryJson());
        if (!eval.path("score").isNumber()) return;
        out.append("model-index:\n");
        out.append("- name: ").append(yaml(PublicModelCardSupport.text(card, "publicName"))).append('\n');
        out.append("  results:\n");
        out.append("  - task:\n");
        out.append("      type: ").append(yaml(PublicModelCardSupport.text(card, "pipelineTag"))).append('\n');
        out.append("      name: ").append(yaml(PublicModelCardSupport.text(card, "taskType"))).append('\n');
        out.append("    dataset:\n");
        out.append("      type: \"evaluation\"\n");
        out.append("      name: \"evaluation\"\n");
        out.append("    metrics:\n");
        out.append("    - type: \"score\"\n");
        out.append("      value: ").append(eval.path("score").asText()).append('\n');
        out.append("      name: \"score\"\n");
    }

    private static void section(StringBuilder out, String title, String content) {
        if (content == null || content.isBlank()) return;
        out.append("## ").append(title).append("\n\n").append(content).append("\n\n");
    }

    private static String license(ObjectNode card) {
        return PublicModelCardSupport.text(card, "license").toLowerCase(Locale.ROOT);
    }

    private static String yaml(String value) {
        String safe = value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + safe + "\"";
    }

    private static JsonNode parse(String json) {
        if (json == null || json.isBlank()) return MAPPER.createObjectNode();
        try {
            JsonNode node = MAPPER.readTree(json);
            return node == null ? MAPPER.createObjectNode() : node;
        } catch (Exception ignored) {
            return MAPPER.createObjectNode();
        }
    }
}
