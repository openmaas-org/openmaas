/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.service;

import com.maas.assistant.app.port.ChatStreamSink;
import com.maas.assistant.app.port.LlmClient;
import com.maas.assistant.app.port.LlmMessage;
import com.maas.assistant.app.port.LlmOptions;
import com.maas.assistant.app.port.LlmResult;
import com.maas.assistant.app.support.KnowledgePrompt;
import com.maas.assistant.app.support.SensitiveMasker;
import com.maas.assistant.app.support.SpecPrompt;
import com.maas.assistant.domain.entity.Conversation;
import com.maas.assistant.domain.entity.Message;
import com.maas.assistant.domain.repository.ConversationRepository;
import com.maas.assistant.domain.repository.KbRepository;
import com.maas.assistant.domain.repository.MessageRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 镜像规约对话式编辑：多轮会话（保持上下文）+ 流式输出修改后的完整 ImageSpec。
 *
 * <p>分层：app。上下文携带当前规约，结果由前端 diff 预览后再应用。</p>
 */
@Service
public class SpecChatService {

    private static final Logger log = LoggerFactory.getLogger(SpecChatService.class);
    private static final int MAX_KB_HITS = 3;

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final ModelConfigService modelConfigService;
    private final LlmClient llmClient;
    private final KbService kbService;
    private final int maxContextMessages;

    public SpecChatService(ConversationRepository conversationRepository,
                           MessageRepository messageRepository,
                           ModelConfigService modelConfigService,
                           LlmClient llmClient,
                           KbService kbService,
                           @Value("${maas.assistant.max-context-messages:20}") int maxContextMessages) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.modelConfigService = modelConfigService;
        this.llmClient = llmClient;
        this.kbService = kbService;
        this.maxContextMessages = maxContextMessages;
    }

    /**
     * 流式规约对话。
     *
     * @param conversationId 会话 ID
     * @param content        用户修改要求
     * @param spec           当前规约文本
     * @param locale         语言
     * @param sink           事件输出
     */
    public void stream(Long conversationId, String content, String spec, String locale, ChatStreamSink sink) {
        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "会话不存在"));
        Message userMessage = messageRepository.save(Message.user(conversationId, content));
        conversation.recordMessage(content);
        conversationRepository.update(conversation);
        sink.meta(userMessage.getId(), conversationId);

        LlmOptions base = modelConfigService.resolveOptions(conversation.getModel());
        if (base == null || base.apiKey() == null || base.apiKey().isBlank()) {
            messageRepository.save(failed(conversationId, "未配置大模型（API Key/baseUrl）"));
            sink.error("MODEL_NOT_CONFIGURED", "未配置大模型（API Key/baseUrl）");
            return;
        }
        LlmOptions options = new LlmOptions(base.baseUrl(), base.apiKey(), base.model(),
                base.temperature(), Math.max(base.maxTokens() == null ? 0 : base.maxTokens(), 4096));

        List<LlmMessage> history = messageRepository.listRecent(conversationId, maxContextMessages).stream()
                .map(m -> new LlmMessage(m.getRole(), SensitiveMasker.mask(m.getContent())))
                .toList();
        var hits = kbService.search(locale, "image", content, MAX_KB_HITS);
        String knowledge = KnowledgePrompt.build(hits);

        List<LlmMessage> messages = new ArrayList<>();
        messages.add(new LlmMessage("system", SpecPrompt.system("fix")));
        if (knowledge != null) {
            messages.add(new LlmMessage("system", knowledge));
        }
        messages.addAll(history);
        messages.add(new LlmMessage("user",
                "当前规约：\n```\n" + (spec == null ? "" : spec) + "\n```\n修改要求：" + content));

        StringBuilder answer = new StringBuilder();
        try {
            LlmResult result = llmClient.stream(messages, options, delta -> {
                answer.append(delta);
                sink.delta(delta);
            });
            Message assistant = assistant(conversationId, answer.toString(), options.model(), result);
            messageRepository.save(assistant);
            conversation.recordMessage(answer.toString());
            conversationRepository.update(conversation);
            List<ChatStreamSink.Reference> refs = hits.stream()
                    .map(h -> new ChatStreamSink.Reference(h.slug(), h.title())).toList();
            sink.done(assistant.getId(), result.promptTokens(), result.completionTokens(),
                    result.latencyMs(), refs);
        } catch (LlmClient.LlmException ex) {
            log.warn("[SPEC CHAT] llm failed conversation={}: {}", conversationId, ex.getMessage());
            messageRepository.save(failed(conversationId, ex.getMessage()));
            sink.error("LLM_ERROR", ex.getMessage());
        }
    }

    private Message assistant(Long conversationId, String content, String model, LlmResult result) {
        Message message = new Message();
        message.setConversationId(conversationId);
        message.setRole(Message.ROLE_ASSISTANT);
        message.setContent(content);
        message.setModel(model);
        message.setPromptTokens(result.promptTokens());
        message.setCompletionTokens(result.completionTokens());
        message.setLatencyMs(result.latencyMs());
        message.setSuccess(true);
        return message;
    }

    private Message failed(Long conversationId, String error) {
        Message message = new Message();
        message.setConversationId(conversationId);
        message.setRole(Message.ROLE_ASSISTANT);
        message.setContent("");
        message.setSuccess(false);
        message.setErrorMessage(error == null ? "调用失败" : error.substring(0, Math.min(500, error.length())));
        return message;
    }
}
