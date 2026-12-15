/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.maas.chat.adapter.web.dto.ImageCreateRequest;
import com.maas.chat.adapter.web.dto.ImageTaskResponse;
import com.maas.chat.app.port.ChatEvent;
import com.maas.chat.app.port.ChatLlmClient;
import com.maas.chat.app.port.ChatLlmException;
import com.maas.chat.app.port.ChatLlmMessage;
import com.maas.chat.app.port.ChatLlmOptions;
import com.maas.chat.app.port.ChatLlmResult;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.ImageTaskMapper;
import com.maas.chat.infrastructure.persistence.mapper.MessageMapper;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import com.maas.chat.infrastructure.persistence.po.ImageTaskPO;
import com.maas.chat.infrastructure.persistence.po.MessagePO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 文生图卡片：建议 prompt、异步任务、进度与附件。 */
@Service
public class ChatImageService {

    private static final Logger log = LoggerFactory.getLogger(ChatImageService.class);

    private final ChatConversationService conversationService;
    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final ImageTaskMapper imageTaskMapper;
    private final ChatAttachmentService attachmentService;
    private final ChatEventService eventService;
    private final ChatCapabilitiesService capabilitiesService;
    private final ImageGenClient imageClient;
    private final ChatLlmClient llmClient;
    private final ChatModelProfileService modelProfileService;
    private final TransactionTemplate transactionTemplate;
    private final ThreadPoolTaskExecutor executor;
    private final ConcurrentHashMap<Long, Boolean> active = new ConcurrentHashMap<>();

    private final String modelId;
    private final Long baseModelId;
    private final Long variantId;
    private final int width;
    private final int height;
    private final int steps;
    private final int maxAgeMinutes;

    public ChatImageService(ChatConversationService conversationService,
                            ConversationMapper conversationMapper,
                            MessageMapper messageMapper,
                            ImageTaskMapper imageTaskMapper,
                            ChatAttachmentService attachmentService,
                            ChatEventService eventService,
                            ChatCapabilitiesService capabilitiesService,
                            ImageGenClient imageClient,
                            ChatLlmClient llmClient,
                            ChatModelProfileService modelProfileService,
                            TransactionTemplate transactionTemplate,
                            @Qualifier("chatMediaExecutor") ThreadPoolTaskExecutor executor,
                            @Value("${maas.chat.imagegen.model-id:Qwen/Qwen-Image-2.1-Turbo}") String modelId,
                            @Value("${maas.chat.imagegen.base-model-id:2113639447282003969}") Long baseModelId,
                            @Value("${maas.chat.imagegen.variant-id:2113644944907251713}") Long variantId,
                            @Value("${maas.chat.imagegen.width:512}") int width,
                            @Value("${maas.chat.imagegen.height:512}") int height,
                            @Value("${maas.chat.imagegen.steps:30}") int steps,
                            @Value("${maas.chat.imagegen.max-age-minutes:120}") int maxAgeMinutes) {
        this.conversationService = conversationService;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.imageTaskMapper = imageTaskMapper;
        this.attachmentService = attachmentService;
        this.eventService = eventService;
        this.capabilitiesService = capabilitiesService;
        this.imageClient = imageClient;
        this.llmClient = llmClient;
        this.modelProfileService = modelProfileService;
        this.transactionTemplate = transactionTemplate;
        this.executor = executor;
        this.modelId = modelId;
        this.baseModelId = baseModelId;
        this.variantId = variantId;
        this.width = width;
        this.height = height;
        this.steps = steps;
        this.maxAgeMinutes = Math.max(5, maxAgeMinutes);
    }

    /**
     * 基于对话生成图片 prompt 草稿。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param conversationId 会话 ID
     * @param hint     用户补充
     * @return prompt
     */
    public String suggestPrompt(long tenantId, long userId, long conversationId, String hint) {
        conversationService.require(tenantId, userId, conversationId);
        List<ChatLlmMessage> messages = new ArrayList<>();
        messages.add(new ChatLlmMessage("system",
                "你是图像提示词助手。根据对话生成一条适合文生图的中文提示词，"
                        + "包含主体、风格、构图、光线；只输出提示词本身，不要解释。"));
        for (MessagePO message : recent(tenantId, conversationId, 8)) {
            if (Boolean.TRUE.equals(message.getSuccess())
                    && "completed".equals(message.getStatus())
                    && message.getContent() != null && !message.getContent().isBlank()) {
                messages.add(new ChatLlmMessage(message.getRole(), message.getContent()));
            }
        }
        if (hint != null && !hint.isBlank()) {
            messages.add(new ChatLlmMessage("user", "补充要求：" + hint.trim()));
        } else {
            messages.add(new ChatLlmMessage("user", "请生成一张与当前对话相关的配图提示词。"));
        }
        StringBuilder prompt = new StringBuilder();
        try {
            ChatLlmOptions options = modelProfileService.resolveTenantDefault(tenantId);
            ChatLlmResult ignored = llmClient.stream(messages, options, prompt::append);
            String value = prompt.toString().trim().replaceAll("^[\"'“”]+|[\"'“”]+$", "");
            return value.isBlank() ? "根据当前对话生成一张简洁、专业的配图" : value;
        } catch (ChatLlmException ex) {
            throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, ex.getMessage());
        }
    }

    /**
     * 创建图片卡片并异步生成。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param conversationId 会话 ID
     * @param request  请求
     * @return 202 响应
     */
    public ImageTaskResponse create(long tenantId, long userId, long conversationId,
                                    ImageCreateRequest request) {
        ConversationPO conversation = conversationService.require(tenantId, userId, conversationId);
        if (!"available".equals(capabilitiesService.snapshot().imagegen().status())
                && !"degraded".equals(capabilitiesService.snapshot().imagegen().status())) {
            throw new BizException(ErrorCode.MODEL_SERVICE_UNAVAILABLE, "文生图当前不可用");
        }
        ImageTaskResponse response = transactionTemplate.execute(status -> {
            boolean human = "HUMAN".equals(conversation.getKind());
            long sender = human
                    ? (conversation.getOwnerUserId().equals(userId)
                    ? conversation.getHumanParticipantId() : conversation.getPeerParticipantId())
                    : conversation.getBotParticipantId();
            MessagePO message = new MessagePO();
            message.setTenantId(tenantId);
            message.setConversationId(conversationId);
            message.setSeq(conversationMapper.nextMessageSeq(conversationId, tenantId));
            message.setSenderParticipantId(sender);
            message.setRole(human ? "user" : "assistant");
            message.setContent(request.prompt().trim());
            message.setStatus("streaming");
            message.setSuccess(true);
            message.setDeliveryStatus("sent");
            message.setGeneratedBy("AI");
            message.setDeleted(0);
            message.setVersion(0);
            messageMapper.insert(message);

            ImageTaskPO task = new ImageTaskPO();
            task.setTenantId(tenantId);
            task.setConversationId(conversationId);
            task.setMessageId(message.getId());
            task.setCreatedByUserId(userId);
            task.setPrompt(request.prompt().trim());
            task.setNegativePrompt(request.negativePrompt());
            task.setModelId(modelId);
            task.setBaseModelId(baseModelId);
            task.setVariantId(variantId);
            task.setWidth(width);
            task.setHeight(height);
            task.setSteps(steps);
            task.setStatus("queued");
            task.setProgress(0);
            imageTaskMapper.insert(task);
            return new ImageTaskResponse(task.getId(), message.getId());
        });
        if (response == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "图片任务创建失败");
        }
        try {
            executor.execute(() -> run(tenantId, userId, conversationId, response.taskId(),
                    response.messageId(), request.prompt().trim(), request.negativePrompt()));
        } catch (RuntimeException ex) {
            log.error("[CHAT IMAGE] dispatch failed task={}", response.taskId(), ex);
            fail(tenantId, conversationId, response.taskId(), response.messageId(),
                    "IMAGE_DISPATCH_FAILED", "图片任务派发失败");
        }
        return response;
    }

    /**
     * 取消图片任务。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param conversationId 会话 ID
     * @param taskId   任务 ID
     */
    public void cancel(long tenantId, long userId, long conversationId, long taskId) {
        conversationService.require(tenantId, userId, conversationId);
        ImageTaskPO task = requireTask(tenantId, conversationId, taskId);
        if (terminal(task.getStatus())) {
            return;
        }
        if (task.getProviderTaskId() != null) {
            try {
                imageClient.cancel(tenantId, userId, task.getProviderTaskId());
            } catch (Exception ex) {
                log.warn("[CHAT IMAGE] provider cancel failed task={}: {}", taskId, ex.getMessage());
            }
        }
        task.setStatus("cancelled");
        task.setFinishedAt(OffsetDateTime.now());
        imageTaskMapper.updateById(task);
        updateMessageStatus(task.getMessageId(), "failed", "已取消");
        Map<String, Object> data = new HashMap<>();
        data.put("kind", "image");
        data.put("mediaJobId", taskId);
        eventService.append(tenantId, conversationId, null, "media.cancelled",
                "image", task.getMessageId(), data);
    }

    private void run(long tenantId, long userId, long conversationId, long taskId,
                     long messageId, String prompt, String negativePrompt) {
        if (active.putIfAbsent(taskId, Boolean.TRUE) != null) {
            return;
        }
        TenantContext.set(tenantId);
        try {
            ImageTaskPO before = imageTaskMapper.selectById(taskId);
            if (before == null || terminal(before.getStatus()) || before.getProviderTaskId() != null) {
                return;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("modelId", modelId);
            if (baseModelId != null) body.put("baseModelId", baseModelId);
            if (variantId != null) body.put("variantId", variantId);
            body.put("prompt", prompt);
            if (negativePrompt != null && !negativePrompt.isBlank()) {
                body.put("negativePrompt", negativePrompt);
            }
            body.put("width", width);
            body.put("height", height);
            body.put("steps", steps);
            body.put("snapshotEnabled", false);
            long providerTaskId = imageClient.create(tenantId, userId, body,
                    "chat-image-" + taskId);
            ImageTaskPO task = imageTaskMapper.selectById(taskId);
            if (task == null || "cancelled".equals(task.getStatus())) {
                imageClient.cancel(tenantId, userId, providerTaskId);
                return;
            }
            task.setProviderTaskId(providerTaskId);
            task.setStatus("running");
            task.setProgress(0);
            task.setUpdatedAt(OffsetDateTime.now());
            imageTaskMapper.updateById(task);
            progress(tenantId, conversationId, taskId, messageId, 0, "queued");
            pollOnce(tenantId, userId, conversationId, taskId, messageId);
        } catch (ImageGenClient.ImageGenException ex) {
            fail(tenantId, conversationId, taskId, messageId, "IMAGE_SUBMIT_FAILED", ex.getMessage());
        } catch (Exception ex) {
            log.error("[CHAT IMAGE] failed task={}", taskId, ex);
            fail(tenantId, conversationId, taskId, messageId, "IMAGE_INTERNAL_ERROR", "图片生成失败");
        } finally {
            active.remove(taskId);
            TenantContext.clear();
        }
    }

    /**
     * 定时对账：服务重启后继续查询 provider，避免任务永久停在 running。
     */
    @Scheduled(fixedDelayString = "${maas.chat.imagegen.reconcile-interval-ms:5000}")
    public void reconcilePending() {
        List<ImageTaskPO> rows = imageTaskMapper.selectList(new QueryWrapper<ImageTaskPO>()
                .in("status", "queued", "running")
                .orderByAsc("created_at")
                .last("LIMIT 20"));
        for (ImageTaskPO task : rows) {
            if (active.containsKey(task.getId())) {
                continue;
            }
            long userId = operatorUserId(task);
            if (task.getProviderTaskId() == null) {
                if (task.getCreatedAt() != null
                        && task.getCreatedAt().isBefore(OffsetDateTime.now().minusSeconds(30))) {
                    submit(() -> run(task.getTenantId(), userId,
                            task.getConversationId(), task.getId(), task.getMessageId(),
                            task.getPrompt(), task.getNegativePrompt()));
                } else if (expired(task)) {
                    fail(task.getTenantId(), task.getConversationId(), task.getId(),
                            task.getMessageId(), "IMAGE_TIMEOUT", "图片任务排队超时");
                }
                continue;
            }
            submit(() -> checkTask(task.getTenantId(), userId, task.getConversationId(),
                    task.getId(), task.getMessageId()));
        }
    }

    private void submit(Runnable task) {
        try {
            executor.execute(task);
        } catch (RuntimeException ex) {
            log.warn("[CHAT IMAGE] reconcile submit rejected: {}", ex.getMessage());
        }
    }

    private void checkTask(long tenantId, long userId, long conversationId, long taskId,
                           long messageId) {
        if (active.putIfAbsent(taskId, Boolean.TRUE) != null) {
            return;
        }
        TenantContext.set(tenantId);
        try {
            pollOnce(tenantId, userId, conversationId, taskId, messageId);
        } finally {
            active.remove(taskId);
            TenantContext.clear();
        }
    }

    private void pollOnce(long tenantId, long userId, long conversationId, long taskId,
                          long messageId) {
        ImageTaskPO current = imageTaskMapper.selectById(taskId);
        if (current == null || terminal(current.getStatus())) {
            return;
        }
        if (current.getProviderTaskId() == null) {
            return;
        }
        try {
            JsonNode data = imageClient.get(tenantId, userId, current.getProviderTaskId());
            String status = data.path("status").asText("");
            int progress = data.path("progress").asInt(current.getProgress());
            String phase = data.path("phase").asText(null);
            if (progress != current.getProgress()
                    || (phase != null && !phase.equals(current.getPhase()))) {
                current.setProgress(progress);
                current.setPhase(phase);
                current.setUpdatedAt(OffsetDateTime.now());
                imageTaskMapper.updateById(current);
                progress(tenantId, conversationId, taskId, messageId, progress, phase);
            }
            if ("succeeded".equals(status)) {
                succeed(tenantId, conversationId, taskId, messageId, data);
                return;
            }
            if ("failed".equals(status) || "cancelled".equals(status)) {
                String code = data.path("errorCode").asText("IMAGE_FAILED");
                String message = data.path("errorMessage").asText("图片生成失败");
                fail(tenantId, conversationId, taskId, messageId, code, message);
                return;
            }
            if (expired(current)) {
                fail(tenantId, conversationId, taskId, messageId, "IMAGE_TIMEOUT", "图片生成超时");
            }
        } catch (Exception ex) {
            log.warn("[CHAT IMAGE] reconcile failed task={}: {}", taskId, ex.getMessage());
        }
    }

    private long operatorUserId(ImageTaskPO task) {
        if (task.getCreatedByUserId() != null) {
            return task.getCreatedByUserId();
        }
        ConversationPO conversation = conversationMapper.selectById(task.getConversationId());
        return conversation == null ? 0 : conversation.getOwnerUserId();
    }

    private boolean expired(ImageTaskPO task) {
        return task.getCreatedAt() != null
                && task.getCreatedAt().isBefore(OffsetDateTime.now().minusMinutes(maxAgeMinutes));
    }

    private void succeed(long tenantId, long conversationId, long taskId, long messageId,
                         JsonNode data) {
        ImageTaskPO current = imageTaskMapper.selectById(taskId);
        if (current == null || "cancelled".equals(current.getStatus())
                || "succeeded".equals(current.getStatus())) {
            return;
        }
        String bucket = data.path("outputBucket").asText("");
        String key = data.path("outputKey").asText("");
        if (bucket.isBlank() || key.isBlank()) {
            fail(tenantId, conversationId, taskId, messageId, "IMAGE_OUTPUT_MISSING", "图片产物缺失");
            return;
        }
        byte[] bytes = attachmentService.readObject(bucket, key);
        AttachmentPO existing = attachmentService.findImageByMessage(tenantId, messageId);
        AttachmentPO attachment = existing == null
                ? attachmentService.storeImage(tenantId, conversationId, messageId, taskId,
                bytes, "image/png") : existing;
        transactionTemplate.executeWithoutResult(status -> {
            ImageTaskPO task = imageTaskMapper.selectById(taskId);
            if (task != null) {
                task.setStatus("succeeded");
                task.setProgress(100);
                task.setAttachmentId(attachment.getId());
                task.setFinishedAt(OffsetDateTime.now());
                task.setUpdatedAt(OffsetDateTime.now());
                imageTaskMapper.updateById(task);
            }
            updateMessageStatus(messageId, "completed", null);
            Map<String, Object> event = new HashMap<>();
            event.put("kind", "image");
            event.put("mediaJobId", taskId);
            event.put("attachmentId", attachment.getId());
            event.put("format", "png");
            event.put("bytes", bytes.length);
            event.put("width", width);
            event.put("height", height);
            eventService.append(tenantId, conversationId, null, "media.completed",
                    "image", messageId, event);
        });
    }

    private void fail(long tenantId, long conversationId, long taskId, long messageId,
                      String code, String message) {
        transactionTemplate.executeWithoutResult(status -> {
            ImageTaskPO task = imageTaskMapper.selectById(taskId);
            if (task != null && ("cancelled".equals(task.getStatus())
                    || "succeeded".equals(task.getStatus())
                    || "failed".equals(task.getStatus()))) {
                return;
            }
            if (task != null) {
                task.setStatus("failed");
                task.setErrorCode(code);
                task.setErrorMessage(truncate(message));
                task.setFinishedAt(OffsetDateTime.now());
                task.setUpdatedAt(OffsetDateTime.now());
                imageTaskMapper.updateById(task);
            }
            updateMessageStatus(messageId, "failed", message);
            Map<String, Object> data = new HashMap<>();
            data.put("kind", "image");
            data.put("mediaJobId", taskId);
            data.put("code", code);
            data.put("message", message);
            data.put("retryable", true);
            eventService.append(tenantId, conversationId, null, "media.failed",
                    "image", messageId, data);
        });
    }

    private void progress(long tenantId, long conversationId, long taskId, long messageId,
                          int progress, String phase) {
        Map<String, Object> data = new HashMap<>();
        data.put("kind", "image");
        data.put("status", progress <= 0 ? "queued" : "running");
        data.put("progress", progress);
        if (phase != null) data.put("phase", phase);
        eventService.publishEphemeral(new ChatEvent(null, null, "media.progress",
                conversationId, null, messageId, "image", OffsetDateTime.now(), data));
    }

    private ImageTaskPO requireTask(long tenantId, long conversationId, long taskId) {
        ImageTaskPO task = imageTaskMapper.selectOne(new QueryWrapper<ImageTaskPO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", conversationId)
                .eq("id", taskId));
        if (task == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "图片任务不存在");
        }
        return task;
    }

    private List<MessagePO> recent(long tenantId, long conversationId, int limit) {
        List<MessagePO> rows = new ArrayList<>(messageMapper.selectList(
                new QueryWrapper<MessagePO>()
                        .eq("tenant_id", tenantId)
                        .eq("conversation_id", conversationId)
                        .eq("deleted", 0)
                        .orderByDesc("seq")
                        .last("LIMIT " + limit)));
        Collections.reverse(rows);
        return rows;
    }

    private void updateMessageStatus(long messageId, String status, String error) {
        MessagePO message = messageMapper.selectById(messageId);
        if (message != null) {
            message.setStatus(status);
            message.setSuccess(!"failed".equals(status));
            message.setErrorMessage(error == null ? null : truncate(error));
            messageMapper.updateById(message);
        }
    }

    private boolean terminal(String status) {
        return "succeeded".equals(status) || "failed".equals(status) || "cancelled".equals(status);
    }

    private String truncate(String value) {
        if (value == null) return null;
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
