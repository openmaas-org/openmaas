package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 规约校验响应。 */
@Schema(description = "规约校验结果")
public record SpecValidationResponse(boolean valid, List<String> errors, List<String> warnings) {
}
