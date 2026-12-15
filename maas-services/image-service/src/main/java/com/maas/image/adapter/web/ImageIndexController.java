/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.web;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.domain.repository.ImageIndexRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 镜像产物索引检索（M2-b：images/{role}/{tag}/）。 */
@Tag(name = "镜像产物索引")
@RestController
@RequestMapping("/api/v1/images/index")
public class ImageIndexController {

    private final ImageIndexRepository indexRepository;

    public ImageIndexController(ImageIndexRepository indexRepository) {
        this.indexRepository = indexRepository;
    }

    /** 检索产物索引（role/tag/disposition/keyword）。 */
    @Operation(summary = "检索镜像产物索引")
    @RequirePermission(module = "image", action = "read")
    @GetMapping
    public Result<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String role,
                                                        @RequestParam(required = false) String tag,
                                                        @RequestParam(required = false) String disposition,
                                                        @RequestParam(required = false) String keyword,
                                                        @RequestParam(defaultValue = "1") long page,
                                                        @RequestParam(defaultValue = "20") long size) {
        int limit = (int) Math.max(1, Math.min(200, size));
        int offset = (int) Math.max(0, (page - 1) * size);
        List<Map<String, Object>> rows = indexRepository.list(role, tag, disposition, keyword, limit, offset);
        long total = indexRepository.count(role, tag, disposition, keyword);
        return Result.ok(PageResult.of(page, size, total, rows));
    }
}
