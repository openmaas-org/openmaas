package com.maas.artifact.adapter.web.dto;

/** 快速发布响应。 */
public record PublicFastPublishResponse(String status, boolean needsApproval,
                                        String message, PublicExportResponse export) {
}
