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
import com.maas.assistant.app.support.ContextPrompt;
import com.maas.assistant.app.support.KnowledgePrompt;
import com.maas.assistant.app.support.SensitiveMasker;
import com.maas.assistant.domain.entity.ContextSnapshot;
import com.maas.assistant.domain.entity.Conversation;
import com.maas.assistant.domain.entity.Message;
import com.maas.assistant.domain.repository.ContextSnapshotRepository;
import com.maas.assistant.domain.repository.ConversationRepository;
import com.maas.assistant.domain.repository.KbRepository;
import com.maas.assistant.domain.repository.MessageRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 对话服务：落库用户消息 → 组装上下文 → 调用大模型（流式）→ 落库助手消息。
 *
 * <p>分层：app。事件经 {@link ChatStreamSink} 输出，不依赖 web 类型。</p>
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final ContextSnapshotRepository contextSnapshotRepository;
    private final ModelConfigService modelConfigService;
    private final LlmClient llmClient;
    private final KbService kbService;
    private final ObjectMapper objectMapper;
    private final int maxContextMessages;
    /** 知识库注入条数上限。 */
    private static final int MAX_KB_HITS = 3;

    public ChatService(ConversationRepository conversationRepository,
                       MessageRepository messageRepository,
                       ContextSnapshotRepository contextSnapshotRepository,
                       ModelConfigService modelConfigService,
                       LlmClient llmClient,
                       KbService kbService,
                       ObjectMapper objectMapper,
                       @Value("${maas.assistant.max-context-messages:20}") int maxContextMessages) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.contextSnapshotRepository = contextSnapshotRepository;
        this.modelConfigService = modelConfigService;
        this.llmClient = llmClient;
        this.kbService = kbService;
        this.objectMapper = objectMapper;
        this.maxContextMessages = maxContextMessages;
    }

    /**
     * 流式对话。
     *
     * @param conversationId 会话 ID
     * @param content        用户输入
     * @param page           当前页面标识（P1），可空
     * @param contextJson    页面上下文 JSON（P1），可空
     * @param locale         界面语言（知识库检索），可空
     * @param module         当前模块（知识库过滤），可空
     * @param sink           事件输出
     * @throws BizException 会话不存在 40400
     */
    public void stream(Long conversationId, String content, String page, String contextJson,
                       String locale, String module, ChatStreamSink sink) {
        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "会话不存在"));
        Message userMessage = messageRepository.save(Message.user(conversationId, content));
        conversation.recordMessage(content);
        conversationRepository.update(conversation);
        sink.meta(userMessage.getId(), conversationId);
        if (contextJson != null && !contextJson.isBlank()) {
            saveContext(conversationId, page, contextJson);
        }

        LlmOptions options = modelConfigService.resolveOptions(conversation.getModel());
        if (options == null || options.apiKey() == null || options.apiKey().isBlank()) {
            messageRepository.save(failed(conversationId, "未配置大模型（API Key/baseUrl）"));
            sink.error("MODEL_NOT_CONFIGURED", "未配置大模型（API Key/baseUrl）");
            return;
        }
        List<LlmMessage> history = messageRepository.listRecent(conversationId, maxContextMessages)
                .stream()
                .map(m -> new LlmMessage(m.getRole(), SensitiveMasker.mask(m.getContent())))
                .toList();
        List<KbRepository.Hit> hits = retrieveKnowledge(locale, module, content);
        List<ChatStreamSink.Reference> references = hits.stream()
                .map(h -> new ChatStreamSink.Reference(h.slug(), h.title())).toList();
        List<LlmMessage> context = withSystemPrompt(history, page, contextJson,
                KnowledgePrompt.build(hits));
        StringBuilder answer = new StringBuilder();
        try {
            LlmResult result = llmClient.stream(context, options,
                    delta -> {
                        answer.append(delta);
                        sink.delta(delta);
                    });
            Message assistant = assistant(conversationId, answer.toString(), options.model(), result);
            assistant.setReferencesJson(toReferencesJson(references));
            messageRepository.save(assistant);
            conversation.recordMessage(answer.toString());
            conversationRepository.update(conversation);
            sink.done(assistant.getId(), result.promptTokens(), result.completionTokens(),
                    result.latencyMs(), references);
        } catch (LlmClient.LlmException ex) {
            log.warn("[ASSISTANT] llm failed conversation={}: {}", conversationId, ex.getMessage());
            messageRepository.save(failed(conversationId, ex.getMessage()));
            sink.error("LLM_ERROR", ex.getMessage());
        }
    }

    /** 保存上下文快照（P1）。 */
    private void saveContext(Long conversationId, String page, String contextJson) {
        ContextSnapshot snapshot = new ContextSnapshot();
        snapshot.setConversationId(conversationId);
        snapshot.setPage(page);
        snapshot.setContextJson(ContextPrompt.build(page, contextJson) == null ? null : contextJson);
        contextSnapshotRepository.save(snapshot);
    }

    /** 有上下文或知识命中时前置 system 提示。 */
    private static List<LlmMessage> withSystemPrompt(List<LlmMessage> history, String page,
                                                     String contextJson, String knowledge) {
        String base = ContextPrompt.build(page, contextJson);
        String prompt = base == null ? knowledge : (knowledge == null ? base : base + "\n" + knowledge);
        if (prompt == null) {
            return history;
        }
        List<LlmMessage> messages = new java.util.ArrayList<>();
        messages.add(new LlmMessage("system", prompt));
        messages.addAll(history);
        return messages;
    }

    /** 检索知识库：先按模块+用户输入，未命中则回退模块 Top-N。 */
    private List<KbRepository.Hit> retrieveKnowledge(String locale, String module, String content) {
        String loc = locale == null || locale.isBlank() ? "zh-CN" : locale;
        List<KbRepository.Hit> hits = kbService.search(loc, module, content, MAX_KB_HITS);
        if (hits.isEmpty() && module != null && !module.isBlank()) {
            hits = kbService.search(loc, module, null, MAX_KB_HITS);
        }
        return hits;
    }

    /** 参考来源序列化为 JSON 文本。 */
    private String toReferencesJson(List<ChatStreamSink.Reference> references) {
        if (references.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(references);
        } catch (Exception ex) {
            return null;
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
