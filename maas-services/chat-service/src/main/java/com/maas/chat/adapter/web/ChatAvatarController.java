/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.AvatarUrlRequest;
import com.maas.chat.adapter.web.dto.AvatarView;
import com.maas.chat.app.service.ChatAvatarService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;

/** 用户头像接口。 */
@Tag(name = "对话-头像")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatAvatarController {

    private final ChatAvatarService avatarService;

    public ChatAvatarController(ChatAvatarService avatarService) {
        this.avatarService = avatarService;
    }

    /** 上传当前用户头像。 */
    @Operation(summary = "上传我的头像")
    @PostMapping(value = "/profile/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<AvatarView> upload(@RequestPart("file") MultipartFile file) {
        try {
            return Result.ok(avatarService.upload(TenantContext.getTenantId(),
                    CurrentUser.requireUserId(), file.getBytes(), file.getContentType()));
        } catch (IOException ex) {
            return Result.fail(com.maas.common.core.error.ErrorCode.INTERNAL_ERROR, "读取头像失败");
        }
    }

    /** 设置外部头像 URL。 */
    @Operation(summary = "设置我的头像 URL")
    @PutMapping("/profile/avatar-url")
    public Result<AvatarView> updateUrl(@Valid @RequestBody AvatarUrlRequest request) {
        return Result.ok(avatarService.updateUrl(TenantContext.getTenantId(),
                CurrentUser.requireUserId(), request.avatarUrl()));
    }

    /** 读取参与者头像。 */
    @Operation(summary = "读取参与者头像")
    @GetMapping("/participants/{participantId}/avatar")
    public ResponseEntity<InputStreamResource> avatar(@PathVariable long participantId) {
        long tenantId = TenantContext.getTenantId();
        InputStream stream = avatarService.open(tenantId, participantId);
        String type = avatarService.contentType(tenantId, participantId);
        return ResponseEntity.ok()
                .contentType(type == null ? MediaType.IMAGE_JPEG : MediaType.parseMediaType(type))
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePrivate())
                .body(new InputStreamResource(stream));
    }
}
