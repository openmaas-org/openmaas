package com.maas.artifact.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.artifact.adapter.web.dto.ModelCardDraftResponse;
import com.maas.artifact.app.support.ModelCardSupport;
import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.repository.ModelArtifactRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;

import java.util.List;

/** 从制品元数据生成确定性 Model Card 草稿，不调用 LLM、不自动落库。 */
@Service
public class ModelCardDraftService {

    private final ModelArtifactRepository repository;
    private final ObjectMapper objectMapper;

    public ModelCardDraftService(ModelArtifactRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** 生成草稿；已有字段保留，缺失字段给出占位事实/提示。 */
    public ModelCardDraftResponse draft(Long id) {
        ModelArtifact artifact = repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        ObjectNode card = existing(artifact.getModelCardJson());
        card.put("schemaVersion", 1);
        if (text(card, "trainingData")) {
            StringBuilder source = new StringBuilder();
            source.append("基模 ID: ").append(value(artifact.getBaseModelId()));
            source.append("；来源: ").append(value(artifact.getSourceType()));
            if (artifact.getSourceJobId() != null) {
                source.append("；来源任务: ").append(artifact.getSourceJobId());
            }
            source.append("；格式: ").append(value(artifact.getFormat()));
            source.append("；精度: ").append(value(artifact.getPrecision()));
            if (artifact.getChecksum() != null) {
                source.append("；校验和: ").append(artifact.getChecksum());
            }
            card.put("trainingData", source.toString());
        }
        if (text(card, "limitations")) {
            card.put("limitations", "该制品为" + value(artifact.getArtifactType())
                    + " 制品，精度 " + value(artifact.getPrecision())
                    + " 可能引入质量损失；上线前需在目标业务集复测。");
        }
        String json = card.toString();
        List<String> blockers = ModelCardSupport.modelCardBlockers(json);
        return new ModelCardDraftResponse(json, blockers);
    }

    private ObjectNode existing(String json) {
        if (json != null && !json.isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(json);
                if (node.isObject()) return (ObjectNode) node;
            } catch (Exception ignored) {
                // ignore invalid existing card; draft from metadata
            }
        }
        return objectMapper.createObjectNode();
    }

    private boolean text(JsonNode node, String field) {
        return !node.path(field).isTextual() || node.path(field).asText().isBlank();
    }

    private String value(Object value) {
        return value == null ? "—" : String.valueOf(value);
    }
}
