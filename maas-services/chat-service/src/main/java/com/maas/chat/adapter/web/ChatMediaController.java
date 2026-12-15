/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.app.service.ChatAttachmentService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.common.core.tenant.TenantContext;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.InputStream;

/** 附件鉴权下载。 */
@RestController
@RequestMapping("/api/v1/chat")
public class ChatMediaController {

    private final ChatAttachmentService attachmentService;

    public ChatMediaController(ChatAttachmentService attachmentService) {
        this.attachmentService = attachmentService;
    }

    /**
     * 下载/播放附件。
     *
     * @param id        附件 ID
     * @param thumbnail 是否读取缩略图
     * @return 音频/图片流
     */
    @GetMapping("/media/{id}")
    public ResponseEntity<InputStreamResource> media(@PathVariable long id,
                                                     @RequestParam(defaultValue = "false")
                                                     boolean thumbnail) {
        long tenantId = TenantContext.getTenantId();
        AttachmentPO attachment = attachmentService.requireOwned(
                tenantId, CurrentUser.requireUserId(), id);
        boolean useThumb = thumbnail && attachment.getThumbnailKey() != null
                && !attachment.getThumbnailKey().isBlank();
        InputStream stream = useThumb
                ? attachmentService.open(attachment.getThumbnailBucket(), attachment.getThumbnailKey())
                : attachmentService.open(attachment);
        String contentType = useThumb ? attachment.getThumbnailContentType()
                : attachment.getContentType();
        MediaType type = contentType == null
                ? MediaType.APPLICATION_OCTET_STREAM
                : MediaType.parseMediaType(contentType);
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(type)
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=60");
        Long bytes = useThumb ? attachment.getThumbnailBytes() : attachment.getBytes();
        if (bytes != null) {
            builder.contentLength(bytes);
        }
        return builder.body(new InputStreamResource(stream));
    }
}
