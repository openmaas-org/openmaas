package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 提交构建请求（specId 或 specJson 二选一；force=true 跳过幂等复用，强制重建）。 */
@Schema(description = "提交构建请求")
public record BuildCreateRequest(Long specId, String specJson, String nodeId, String source, String actor,
                                 Boolean force) {
}
