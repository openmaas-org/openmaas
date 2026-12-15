package com.maas.image.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.adapter.web.dto.BuilderStatusResponse;
import com.maas.image.app.service.BuilderPresenceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 构建器在线查询。 */
@Tag(name = "镜像构建器")
@RestController
@RequestMapping("/api/v1/images/builders")
public class ImageBuilderController {

    private final BuilderPresenceService presenceService;

    public ImageBuilderController(BuilderPresenceService presenceService) {
        this.presenceService = presenceService;
    }

    @Operation(summary = "构建器在线列表")
    @RequirePermission(module = "image", action = "read")
    @GetMapping
    public Result<List<BuilderStatusResponse>> list() {
        return Result.ok(presenceService.list().stream()
                .map(s -> new BuilderStatusResponse(s.nodeId(), s.mode(), s.online(), s.lastSeen()))
                .toList());
    }
}
