/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.chat.infrastructure.persistence.mapper.AttachmentMapper;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.AppOutputPath;
import com.maas.common.minio.MinioTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

/** 对话附件存储与鉴权读取。 */
@Service
public class ChatAttachmentService {

    private final AttachmentMapper attachmentMapper;
    private final ConversationMapper conversationMapper;
    private final MinioTemplate minio;
    private final ChatImageProcessor imageProcessor;
    private final String bucket;

    public ChatAttachmentService(AttachmentMapper attachmentMapper,
                                 ConversationMapper conversationMapper,
                                 MinioTemplate minio,
                                 ChatImageProcessor imageProcessor,
                                 @Value("${maas.chat.attachment-bucket:maas-app}") String bucket) {
        this.attachmentMapper = attachmentMapper;
        this.conversationMapper = conversationMapper;
        this.minio = minio;
        this.imageProcessor = imageProcessor;
        this.bucket = bucket;
    }

    /**
     * 保存原始语音。
     *
     * @param tenantId       租户 ID
     * @param conversationId 会话 ID
     * @param bytes          音频
     * @param contentType    内容类型
     * @param extension      扩展名（webm/wav/...）
     * @return 附件
     */
    public AttachmentPO storeOriginal(long tenantId, long conversationId, byte[] bytes,
                                      String contentType, String extension) {
        long attachmentId = IdWorker.getId();
        Instant now = Instant.now();
        String key = AppOutputPath.output(AppOutputPath.App.CHAT, tenantId, now,
                attachmentId, attachmentId, extension);
        minio.ensureBucket(bucket);
        minio.putObject(bucket, key, new java.io.ByteArrayInputStream(bytes), bytes.length, contentType);
        AttachmentPO attachment = base(tenantId, conversationId, attachmentId, "AUDIO_ORIGINAL", 0,
                key, contentType, bytes);
        attachmentMapper.insert(attachment);
        return attachment;
    }

    /**
     * 保存 TTS 分段音频。
     *
     * @param tenantId       租户 ID
     * @param conversationId 会话 ID
     * @param messageId      助手消息 ID
     * @param speechJobId    语音任务 ID
     * @param bytes          WAV
     * @param segmentIndex   分段序号
     * @return 附件
     */
    public AttachmentPO storeTts(long tenantId, long conversationId, long messageId,
                                 long speechJobId, byte[] bytes, int segmentIndex) {
        long attachmentId = IdWorker.getId();
        Instant now = Instant.now();
        String key = AppOutputPath.output(AppOutputPath.App.CHAT, tenantId, now,
                speechJobId, attachmentId, "wav");
        minio.ensureBucket(bucket);
        minio.putObject(bucket, key, new java.io.ByteArrayInputStream(bytes), bytes.length, "audio/wav");
        AttachmentPO attachment = base(tenantId, conversationId, attachmentId, "TTS_AUDIO",
                segmentIndex, key, "audio/wav", bytes);
        attachment.setMessageId(messageId);
        attachmentMapper.insert(attachment);
        return attachment;
    }

    /**
     * 保存图片产物。
     *
     * @param tenantId       租户 ID
     * @param conversationId 会话 ID
     * @param messageId      图片卡片消息 ID
     * @param providerTaskId imagegen 任务 ID
     * @param bytes          PNG
     * @param contentType    内容类型
     * @return 附件
     */
    public AttachmentPO storeImage(long tenantId, long conversationId, long messageId,
                                   long providerTaskId, byte[] bytes, String contentType) {
        return storeProcessedImage(tenantId, conversationId, messageId, providerTaskId, bytes,
                contentType, "png");
    }

    /**
     * 查询消息已有图片附件，供任务恢复幂等使用。
     *
     * @param tenantId 租户 ID
     * @param messageId 消息 ID
     * @return 图片附件，不存在返回 null
     */
    public AttachmentPO findImageByMessage(long tenantId, long messageId) {
        return attachmentMapper.selectOne(new QueryWrapper<AttachmentPO>()
                .eq("tenant_id", tenantId)
                .eq("message_id", messageId)
                .eq("kind", "IMAGE")
                .last("LIMIT 1"));
    }

    /**
     * 保存用户私有 TTS 音频（仅朗读发起人可见）。
     *
     * @param tenantId       租户 ID
     * @param conversationId 会话 ID
     * @param messageId      消息 ID
     * @param ownerUserId    所属用户 ID
     * @param voiceId        音色
     * @param speed          语速
     * @param textSha256     原文本哈希
     * @param speechJobId    语音任务 ID
     * @param bytes          WAV
     * @param segmentIndex   分段序号
     * @return 附件
     */
    public AttachmentPO storeUserTts(long tenantId, long conversationId, long messageId,
                                     long ownerUserId, String voiceId, BigDecimal speed,
                                     String textSha256, long speechJobId, byte[] bytes,
                                     int segmentIndex) {
        AttachmentPO attachment = storeTts(tenantId, conversationId, messageId, speechJobId,
                bytes, segmentIndex);
        attachment.setOwnerUserId(ownerUserId);
        attachment.setTtsVoiceId(voiceId);
        attachment.setTtsSpeed(speed);
        attachment.setTtsTextSha256(textSha256);
        attachmentMapper.updateById(attachment);
        return attachment;
    }

    /**
     * 查询用户私有 TTS 缓存。
     *
     * @param tenantId   租户 ID
     * @param messageId  消息 ID
     * @param ownerUserId 用户 ID
     * @param voiceId    音色
     * @param speed      语速
     * @param textSha256 文本哈希
     * @return 升序附件
     */
    public List<AttachmentPO> findUserTts(long tenantId, long messageId, long ownerUserId,
                                          String voiceId, BigDecimal speed, String textSha256) {
        return attachmentMapper.selectList(new QueryWrapper<AttachmentPO>()
                .eq("tenant_id", tenantId)
                .eq("message_id", messageId)
                .eq("owner_user_id", ownerUserId)
                .eq("kind", "TTS_AUDIO")
                .eq("tts_voice_id", voiceId)
                .eq("tts_speed", speed)
                .eq("tts_text_sha256", textSha256)
                .orderByAsc("segment_index")
                .orderByAsc("created_at"));
    }

    /**
     * 保存真人上传图片（去 EXIF + 缩略图）。
     *
     * @param tenantId       租户 ID
     * @param conversationId 会话 ID
     * @param messageId      消息 ID
     * @param bytes          原图
     * @param contentType    内容类型
     * @return 附件
     */
    public AttachmentPO storeLocalImage(long tenantId, long conversationId, long messageId,
                                        byte[] bytes, String contentType) {
        return storeProcessedImage(tenantId, conversationId, messageId, messageId, bytes,
                contentType, contentType != null && contentType.contains("png") ? "png" : "jpg");
    }

    private AttachmentPO storeProcessedImage(long tenantId, long conversationId, long messageId,
                                             long jobId, byte[] bytes, String contentType,
                                             String extension) {
        ChatImageProcessor.Processed processed = imageProcessor.process(bytes, contentType);
        long attachmentId = IdWorker.getId();
        Instant now = Instant.now();
        String key = AppOutputPath.output(AppOutputPath.App.CHAT, tenantId, now, jobId,
                attachmentId, extension);
        String thumbKey = AppOutputPath.output(AppOutputPath.App.CHAT, tenantId, now, jobId,
                attachmentId + 1, "jpg");
        minio.ensureBucket(bucket);
        minio.putObject(bucket, key, new java.io.ByteArrayInputStream(processed.fullBytes()),
                processed.fullBytes().length, processed.fullContentType());
        minio.putObject(bucket, thumbKey,
                new java.io.ByteArrayInputStream(processed.thumbnailBytes()),
                processed.thumbnailBytes().length, processed.thumbnailContentType());
        AttachmentPO attachment = base(tenantId, conversationId, attachmentId, "IMAGE", 0,
                key, processed.fullContentType(), processed.fullBytes());
        attachment.setMessageId(messageId);
        attachment.setThumbnailBucket(bucket);
        attachment.setThumbnailKey(thumbKey);
        attachment.setThumbnailContentType(processed.thumbnailContentType());
        attachment.setThumbnailBytes((long) processed.thumbnailBytes().length);
        attachmentMapper.insert(attachment);
        return attachment;
    }

    /**
     * 将上传附件绑定到用户消息。
     *
     * @param attachmentId 附件 ID
     * @param messageId    消息 ID
     * @param tenantId     租户 ID
     */
    public void attachToMessage(long attachmentId, long messageId, long tenantId) {
        AttachmentPO attachment = attachmentMapper.selectOne(new QueryWrapper<AttachmentPO>()
                .eq("id", attachmentId)
                .eq("tenant_id", tenantId));
        if (attachment != null) {
            attachment.setMessageId(messageId);
            attachmentMapper.updateById(attachment);
        }
    }

    /**
     * 校验附件归属并返回附件。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param id       附件 ID
     * @return 附件
     */
    public AttachmentPO requireOwned(long tenantId, long userId, long id) {
        AttachmentPO attachment = attachmentMapper.selectOne(new QueryWrapper<AttachmentPO>()
                .eq("id", id)
                .eq("tenant_id", tenantId));
        if (attachment == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "附件不存在");
        }
        ConversationPO conversation = conversationMapper.selectOne(new QueryWrapper<ConversationPO>()
                .eq("id", attachment.getConversationId())
                .eq("tenant_id", tenantId)
                .eq("deleted", 0));
        boolean owner = conversation != null && conversation.getOwnerUserId().equals(userId);
        boolean peer = conversation != null && conversation.getPeerUserId() != null
                && conversation.getPeerUserId().equals(userId);
        if ((!owner && !peer) || (attachment.getOwnerUserId() != null
                && !attachment.getOwnerUserId().equals(userId))) {
            throw new BizException(ErrorCode.NOT_FOUND, "附件不存在");
        }
        return attachment;
    }

    /**
     * 打开附件流。
     *
     * @param attachment 附件
     * @return 输入流
     */
    public InputStream open(AttachmentPO attachment) {
        return minio.getObject(attachment.getBucket(), attachment.getObjectKey());
    }

    /**
     * 按桶/键打开对象。
     *
     * @param bucket    桶
     * @param objectKey 对象 key
     * @return 输入流
     */
    public InputStream open(String bucket, String objectKey) {
        return minio.getObject(bucket, objectKey);
    }

    /**
     * 读取对象字节（图片复制用）。
     *
     * @param bucket    桶
     * @param objectKey 对象 key
     * @return 字节
     */
    public byte[] readObject(String bucket, String objectKey) {
        try (InputStream in = minio.getObject(bucket, objectKey)) {
            return in.readAllBytes();
        } catch (Exception ex) {
            throw new IllegalStateException("读取图片失败", ex);
        }
    }

    /**
     * 删除附件（ASR 失败清理）。
     *
     * @param attachment 附件
     */
    public void delete(AttachmentPO attachment) {
        try {
            minio.remove(attachment.getBucket(), attachment.getObjectKey());
        } catch (Exception ignored) {
            // 对象可能未成功上传；继续删元数据
        }
        attachmentMapper.deleteById(attachment.getId());
    }

    private AttachmentPO base(long tenantId, long conversationId, long attachmentId, String kind,
                              int segmentIndex, String key, String contentType, byte[] bytes) {
        AttachmentPO attachment = new AttachmentPO();
        attachment.setId(attachmentId);
        attachment.setTenantId(tenantId);
        attachment.setConversationId(conversationId);
        attachment.setKind(kind);
        attachment.setSegmentIndex(segmentIndex);
        attachment.setBucket(bucket);
        attachment.setObjectKey(key);
        attachment.setContentType(contentType);
        attachment.setBytes((long) bytes.length);
        attachment.setSha256(sha256(bytes));
        return attachment;
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception ex) {
            return null;
        }
    }
}
