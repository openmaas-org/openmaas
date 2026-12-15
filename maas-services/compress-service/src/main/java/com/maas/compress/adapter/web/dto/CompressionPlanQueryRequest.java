package com.maas.compress.adapter.web.dto;

import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/** 方案列表查询。 */
public record CompressionPlanQueryRequest(
        Integer page, Integer size, String keyword, String status, String method,
        String scope, String sort,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo) {
}
