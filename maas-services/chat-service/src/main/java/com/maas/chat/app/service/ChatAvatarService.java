/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.chat.adapter.web.dto.AvatarView;
import com.maas.chat.infrastructure.persistence.mapper.ParticipantMapper;
import com.maas.chat.infrastructure.persistence.po.ParticipantPO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.AppOutputPath;
import com.maas.common.minio.MinioTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;

/** 用户头像存储、URL 解析与读取。 */
@Service
public class ChatAvatarService {

    private static final long MAX_BYTES = 2L * 1024 * 1024;
    private static final String LOCAL_PREFIX = "/api/v1/chat/participants/";

    private final ParticipantMapper participantMapper;
    private final ChatParticipantService participantService;
    private final ChatImageProcessor imageProcessor;
    private final MinioTemplate minio;
    private final String bucket;

    public ChatAvatarService(ParticipantMapper participantMapper,
                             ChatParticipantService participantService,
                             ChatImageProcessor imageProcessor,
                             MinioTemplate minio,
                             @Value("${maas.chat.attachment-bucket:maas-app}") String bucket) {
        this.participantMapper = participantMapper;
        this.participantService = participantService;
        this.imageProcessor = imageProcessor;
        this.minio = minio;
        this.bucket = bucket;
    }

    /** 上传并替换当前用户头像。 */
    public AvatarView upload(long tenantId, long userId, byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) {
            throw new BizException(ErrorCode.INVALID_PARAM, "头像不能为空且不能超过 2MB");
        }
        ParticipantPO human = participantService.ensureHuman(tenantId, userId);
        ChatImageProcessor.Processed processed = imageProcessor.process(bytes, contentType);
        String ext = "image/png".equals(processed.fullContentType()) ? "png" : "jpg";
        String key = AppOutputPath.output(AppOutputPath.App.CHAT, tenantId,
                Instant.now(), human.getId(), IdWorker.getId(), ext);
        minio.ensureBucket(bucket);
        minio.putObject(bucket, key, new ByteArrayInputStream(processed.fullBytes()),
                processed.fullBytes().length, processed.fullContentType());
        human.setAvatarUrl(key);
        participantMapper.updateById(human);
        return new AvatarView(url(human));
    }

    /** 设置外部头像 URL；空值表示恢复首字母头像。 */
    public AvatarView updateUrl(long tenantId, long userId, String avatarUrl) {
        ParticipantPO human = participantService.ensureHuman(tenantId, userId);
        String value = avatarUrl == null ? "" : avatarUrl.trim();
        if (!value.isEmpty() && !value.startsWith("https://") && !value.startsWith("http://")) {
            throw new BizException(ErrorCode.INVALID_PARAM, "头像 URL 必须是 http(s)");
        }
        if (value.isEmpty()) {
            human.setAvatarUrl(null);
            participantMapper.update(null, new LambdaUpdateWrapper<ParticipantPO>()
                    .eq(ParticipantPO::getId, human.getId())
                    .eq(ParticipantPO::getTenantId, tenantId)
                    .set(ParticipantPO::getAvatarUrl, null));
        } else {
            human.setAvatarUrl(value);
            participantMapper.updateById(human);
        }
        return new AvatarView(url(human));
    }

    /** 解析参与者头像 URL；本地对象走鉴权代理，外部 URL 直接返回。 */
    public String url(ParticipantPO participant) {
        if (participant == null || participant.getAvatarUrl() == null
                || participant.getAvatarUrl().isBlank()) {
            return null;
        }
        String value = participant.getAvatarUrl();
        if (value.startsWith("http://") || value.startsWith("https://")
                || value.startsWith("/")) {
            return value;
        }
        return LOCAL_PREFIX + participant.getId() + "/avatar";
    }

    /** 读取当前租户内参与者头像对象。 */
    public InputStream open(long tenantId, long participantId) {
        ParticipantPO participant = participantMapper.selectOne(new QueryWrapper<ParticipantPO>()
                .eq("tenant_id", tenantId)
                .eq("id", participantId)
                .eq("deleted", 0));
        if (participant == null || participant.getAvatarUrl() == null
                || participant.getAvatarUrl().isBlank()
                || participant.getAvatarUrl().startsWith("http")
                || participant.getAvatarUrl().startsWith("/")) {
            throw new BizException(ErrorCode.NOT_FOUND, "头像不存在");
        }
        return minio.getObject(bucket, participant.getAvatarUrl());
    }

    /** 读取头像 content type。 */
    public String contentType(long tenantId, long participantId) {
        ParticipantPO participant = participantMapper.selectOne(new QueryWrapper<ParticipantPO>()
                .eq("tenant_id", tenantId)
                .eq("id", participantId)
                .eq("deleted", 0));
        if (participant == null || participant.getAvatarUrl() == null) {
            return null;
        }
        String value = participant.getAvatarUrl();
        return value.endsWith(".png") ? "image/png" : "image/jpeg";
    }
}
