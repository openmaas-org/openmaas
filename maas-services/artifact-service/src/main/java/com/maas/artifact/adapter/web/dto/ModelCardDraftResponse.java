package com.maas.artifact.adapter.web.dto;

import java.util.List;

/** 确定性 Model Card 草稿。 */
public record ModelCardDraftResponse(String modelCardJson, List<String> missingFields) {
}
