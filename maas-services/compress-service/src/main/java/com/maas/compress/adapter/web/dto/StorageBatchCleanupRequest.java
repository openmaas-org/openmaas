package com.maas.compress.adapter.web.dto;

import com.maas.compress.app.dto.StorageGovernanceModels.Selection;

import java.util.List;

/** 批量清理提交请求。 */
public record StorageBatchCleanupRequest(List<Selection> candidates, String reason) {
}
