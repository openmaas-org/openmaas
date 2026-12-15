/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/** 角色语言策略解析与输出校验。 */
public final class ChatLanguagePolicy {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ChatLanguagePolicy() {
    }

    /** 解析语言策略；无效配置返回 null。 */
    public static Policy parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode node = MAPPER.readTree(json);
            List<String> phrases = new ArrayList<>();
            node.path("allowedPhrases").forEach(item -> phrases.add(item.asText()));
            return new Policy(node.path("primary").asText(""),
                    node.path("secondary").asText(""),
                    node.path("primaryRatio").asDouble(0.92),
                    node.path("maxSecondaryChars").asInt(12),
                    phrases,
                    node.path("rule").asText(""));
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 判断回复是否违反主语言策略。 */
    public static boolean violates(String text, Policy policy) {
        if (text == null || text.isBlank() || policy == null) {
            return false;
        }
        String remaining = text;
        for (String phrase : policy.allowedPhrases()) {
            remaining = remaining.replace(phrase, "");
        }
        int cjk = 0;
        boolean kana = false;
        for (int i = 0; i < remaining.length(); i++) {
            if (isCjk(remaining.charAt(i))) {
                cjk++;
            }
            if (ChatLanguageDetector.isKana(remaining.charAt(i))) {
                kana = true;
            }
        }
        if (policy.primary().startsWith("ja")) {
            if (kana) {
                return false;
            }
            if (cjk > 0) {
                return true;
            }
            int letters = remaining.replaceAll("[^A-Za-z]", "").length();
            return ChatLanguageDetector.mostlyEnglish(remaining)
                    && letters > Math.max(12, policy.maxSecondaryChars());
        }
        if (cjk > 0) {
            return true;
        }
        if (!policy.primary().startsWith("fr") && !policy.primary().startsWith("ru")
                && !policy.primary().startsWith("pt")
                && !policy.primary().startsWith("ar")
                && !policy.primary().startsWith("de")
                && !policy.primary().startsWith("es")
                && !policy.primary().startsWith("ko")
                && !policy.primary().startsWith("it")
                && !policy.primary().startsWith("nl")
                && !policy.primary().startsWith("pl")
                && !policy.primary().startsWith("tr")
                && !policy.primary().startsWith("vi")
                && !policy.primary().startsWith("cs")
                && !policy.primary().startsWith("sv")
                && !policy.primary().startsWith("da")
                && !policy.primary().startsWith("nb")
                && !policy.primary().startsWith("fa")
                && !policy.primary().startsWith("uk")
                && !policy.primary().startsWith("el")
                && !policy.primary().startsWith("bg")
                && !policy.primary().startsWith("cy")
                && !policy.primary().startsWith("et")
                && !policy.primary().startsWith("eu")
                && !policy.primary().startsWith("kk")
                && !policy.primary().startsWith("lv")
                && !policy.primary().startsWith("bn")
                && !policy.primary().startsWith("ca")
                && !policy.primary().startsWith("fi")
                && !policy.primary().startsWith("hu")
                && !policy.primary().startsWith("ro")
                && !policy.primary().startsWith("sk")
                && !policy.primary().startsWith("sl")
                && !policy.primary().startsWith("sq")
                && !policy.primary().startsWith("ur")
                && !policy.primary().startsWith("ne")
                && !policy.primary().startsWith("mr")
                && !policy.primary().startsWith("te")
                && !policy.primary().startsWith("he")
                && !policy.primary().startsWith("hi")
                && !policy.primary().startsWith("th")
                && !policy.primary().startsWith("ku")
                && !policy.primary().startsWith("lb")
                && !policy.primary().startsWith("sr")) {
            return false;
        }
        int letters = remaining.replaceAll("[^A-Za-zÀ-ÿ]", "").length();
        return ChatLanguageDetector.mostlyEnglish(remaining)
                && letters > Math.max(12, policy.maxSecondaryChars());
    }

    /** 提供给模型的硬性语言规则。 */
    public static String prompt(Policy policy) {
        if (policy == null) {
            return "";
        }
        boolean chineseAllowed = policy.secondary().startsWith("zh")
                || (policy.primary().startsWith("ja") && !policy.allowedPhrases().isEmpty());
        String allowed = policy.allowedPhrases().isEmpty()
                ? "You may use at most one short natural " + policy.secondary()
                + " sentence, never a full reply in it."
                : "At most one short Chinese phrase, only from: "
                + String.join(" / ", policy.allowedPhrases())
                + ". You may also use at most one short English sentence.";
        return "\\n\\nLanguage policy (must obey): "
                + "primary language is " + policy.primary() + "; reply mainly in "
                + policy.primary() + ". The user is Chinese and the app handles translation. "
                + allowed + (chineseAllowed ? "" : " Never use Chinese.")
                + " Do not repeat the reply in another language. " + policy.rule();
    }

    /** 修复违规回复的提示。 */
    public static String repairPrompt(Policy policy, String original) {
        boolean chineseAllowed = policy.secondary().startsWith("zh")
                || (policy.primary().startsWith("ja") && !policy.allowedPhrases().isEmpty());
        String removeChinese = chineseAllowed
                ? "" : "remove Chinese completely and ";
        return "Rewrite the following reply in " + policy.primary()
                + " only. Keep the meaning and personality; " + removeChinese
                + "remove " + policy.secondary() + " text except at most one short phrase. "
                + "Do not explain.\\n\\n" + original;
    }

    private static boolean isCjk(char ch) {
        return ChatLanguageDetector.isCjk(ch);
    }

    /** 语言策略。 */
    public record Policy(String primary, String secondary, double primaryRatio,
                         int maxSecondaryChars, List<String> allowedPhrases, String rule) {
    }
}
