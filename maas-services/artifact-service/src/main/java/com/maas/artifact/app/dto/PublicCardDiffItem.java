package com.maas.artifact.app.dto;

/** 公开卡字段级差异。 */
public record PublicCardDiffItem(String field, String before, String after) {
}
