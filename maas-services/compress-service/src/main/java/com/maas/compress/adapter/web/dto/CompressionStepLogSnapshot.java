package com.maas.compress.adapter.web.dto;

import java.util.List;

/** 步骤日志快照。 */
public record CompressionStepLogSnapshot(String type, List<CompressionStepLogResponse> data) {
}
