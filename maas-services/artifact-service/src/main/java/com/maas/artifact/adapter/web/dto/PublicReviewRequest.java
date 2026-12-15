package com.maas.artifact.adapter.web.dto;

/** 公开卡提交/审批请求。 */
public record PublicReviewRequest(boolean acknowledgeWarnings, String note) {
}
