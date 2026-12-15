package com.maas.image.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.app.service.BaseImageCatalogService;
import com.maas.image.domain.vo.BaseImageCatalogItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 基础镜像目录接口。 */
@Tag(name = "基础镜像目录")
@RestController
@RequestMapping("/api/v1/images/catalog")
public class ImageCatalogController {

    private final BaseImageCatalogService service;

    public ImageCatalogController(BaseImageCatalogService service) {
        this.service = service;
    }

    @Operation(summary = "基础镜像目录")
    @RequirePermission(module = "image", action = "read")
    @GetMapping
    public Result<List<BaseImageCatalogItem>> list() {
        return Result.ok(service.list());
    }
}
