package com.maas.artifact.adapter.web.dto;

/** 公开卡字段差异响应。 */
public record PublicCardDiffResponse(String field, String before, String after) {
}
