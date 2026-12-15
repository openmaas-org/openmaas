/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.service;

import com.maas.assistant.app.port.LlmClient;
import com.maas.assistant.app.port.LlmMessage;
import com.maas.assistant.app.port.LlmOptions;
import com.maas.assistant.app.support.KnowledgePrompt;
import com.maas.assistant.app.support.SpecPrompt;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 镜像规约智伴：自然语言生成 / 错误修复 / 解释（受控，结果由前端再经服务端校验）。
 *
 * <p>分层：app。复用 assistant 的模型配置与知识库检索。</p>
 */
@Service
public class SpecAssistService {

    private static final int MAX_KB_HITS = 4;

    private final ModelConfigService modelConfigService;
    private final LlmClient llmClient;
    private final KbService kbService;

    public SpecAssistService(ModelConfigService modelConfigService, LlmClient llmClient, KbService kbService) {
        this.modelConfigService = modelConfigService;
        this.llmClient = llmClient;
        this.kbService = kbService;
    }

    /**
     * 规约辅助。
     *
     * @param action      generate|fix|explain
     * @param requirement 自然语言需求（generate）
     * @param spec        当前规约（fix/explain）
     * @param errors      校验错误（fix）
     * @param locale      语言
     * @return 文本结果与知识引用
     */
    public Result assist(String action, String requirement, String spec, List<String> errors, String locale) {
        String act = action == null || action.isBlank() ? "generate" : action;
        LlmOptions base = modelConfigService.resolveOptions(null);
        if (base == null || base.apiKey() == null || base.apiKey().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "未配置大模型（API Key/baseUrl）");
        }
        // 规约 JSON 需要足够输出空间，避免被截断
        LlmOptions options = new LlmOptions(base.baseUrl(), base.apiKey(), base.model(),
                base.temperature(), Math.max(base.maxTokens() == null ? 0 : base.maxTokens(), 4096));
        String query = requirement != null && !requirement.isBlank() ? requirement
                : (spec == null ? "ImageSpec" : spec.substring(0, Math.min(200, spec.length())));
        var hits = kbService.search(locale, "image", query, MAX_KB_HITS);
        String knowledge = KnowledgePrompt.build(hits);
        List<LlmMessage> messages = new java.util.ArrayList<>();
        messages.add(new LlmMessage("system", SpecPrompt.system(act)));
        if (knowledge != null) {
            messages.add(new LlmMessage("system", knowledge));
        }
        messages.add(new LlmMessage("user", SpecPrompt.user(act, requirement, spec, errors)));

        StringBuilder out = new StringBuilder();
        try {
            llmClient.stream(messages, options, out::append);
        } catch (LlmClient.LlmException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "大模型调用失败: " + ex.getMessage());
        }
        List<Reference> refs = hits.stream().map(h -> new Reference(h.slug(), h.title())).toList();
        return new Result(act, clean(out.toString()), refs);
    }

    /** 去除 Markdown 代码块围栏。 */
    private String clean(String text) {
        String t = text == null ? "" : text.trim();
        if (t.startsWith("```")) {
            int first = t.indexOf('\n');
            int last = t.lastIndexOf("```");
            if (first > 0 && last > first) {
                t = t.substring(first + 1, last).trim();
            }
        }
        return t;
    }

    /**
     * 结果。
     *
     * @param action     动作
     * @param text       文本
     * @param references 知识引用
     */
    public record Result(String action, String text, List<Reference> references) {
    }

    /**
     * 知识引用。
     *
     * @param slug  标识
     * @param title 标题
     */
    public record Reference(String slug, String title) {
    }
}
