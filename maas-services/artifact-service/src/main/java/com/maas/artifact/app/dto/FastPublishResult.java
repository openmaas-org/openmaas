package com.maas.artifact.app.dto;

/** 快速发布结果；可能直接导出，也可能进入待审批。 */
public record FastPublishResult(String status, boolean needsApproval, String message,
                                PublicExportResult export) {
}
