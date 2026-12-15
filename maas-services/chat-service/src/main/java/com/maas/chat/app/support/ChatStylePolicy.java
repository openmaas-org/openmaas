/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.support;

import java.util.ArrayList;
import java.util.List;

/** 对话语体约束：像真人聊天，默认短回复，长文/表格需明确请求。 */
public final class ChatStylePolicy {

    private ChatStylePolicy() {
    }

    /** 机器人角色追加的公共交流规则。 */
    public static String botSuffix(int maxChars, boolean allowTables) {
        return "\n\n这是即时聊天窗口，请像真人聊天：默认 " + maxChars
                + " 字以内、最多 3–4 句，一次只推进一个点；先回应，再最多问一个问题。"
                + "除非用户明确要求，不输出标题、长列表、合同/说明书/研报全文、"
                + (allowTables ? "表格可以使用。" : "表格、代码块和长清单不要使用。")
                + "信息不足先问；需要长内容时先问用户是否展开；不要自问自答、不要复述用户原话。";
    }

    /** 托管用户追加的说话风格。 */
    public static String delegationSuffix(String style, String persona, int maxChars) {
        String tone = switch (style == null ? "CONCISE" : style.toUpperCase()) {
            case "PROFESSIONAL" -> "专业、克制、礼貌";
            case "CASUAL" -> "轻松、口语、自然";
            default -> "简洁、直接、像日常聊天";
        };
        String custom = persona == null || persona.isBlank()
                ? "" : " 用户自定义人设/习惯：" + persona.trim() + "。";
        return "\n\n你现在代表一个真实用户发言，不是 AI 助手："
                + "最多 " + maxChars + " 字、1–2 句，" + tone + "。" + custom
                + " 一次只问一个具体问题；不要写标题、表格、清单、报告或客服腔；"
                + "不要复述或续写机器人刚才的内容，不要补全被截断的段落。";
    }

    /** 清理机器人回复：默认去表格，超长按句末收敛。 */
    public static String cleanBotReply(String text, int maxChars, boolean allowTables) {
        String value = text == null ? "" : text.trim();
        if (!allowTables) {
            value = removeTables(value);
        }
        value = removeHeadings(value);
        return limit(value, maxChars, "\n\n（先说到这里，需要我展开吗？）");
    }

    /** 清理托管用户回复：去表格/标题并限制长度。 */
    public static String cleanDelegatedReply(String text, int maxChars) {
        String value = removeTables(text == null ? "" : text.trim());
        value = removeHeadings(value);
        return limit(value, maxChars, "");
    }

    private static String limit(String text, int maxChars, String suffix) {
        if (text.length() <= maxChars || maxChars <= 0) {
            return text;
        }
        int end = Math.min(maxChars, text.length());
        int cut = end;
        for (int i = end - 1; i >= Math.max(0, end / 2); i -= 1) {
            if ("。！？.!?；;".indexOf(text.charAt(i)) >= 0) {
                cut = i + 1;
                break;
            }
        }
        return text.substring(0, cut).trim() + suffix;
    }

    private static String removeHeadings(String text) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\\r?\\n", -1)) {
            if (line.matches("^\\s*#{1,6}\\s+.*")) {
                lines.add(line.replaceFirst("^\\s*#{1,6}\\s+", ""));
            } else {
                lines.add(line);
            }
        }
        return String.join("\n", lines).trim();
    }

    private static String removeTables(String text) {
        String[] lines = text.split("\\r?\\n", -1);
        List<String> kept = new ArrayList<>();
        boolean removed = false;
        for (int i = 0; i < lines.length; i += 1) {
            String line = lines[i];
            boolean tableLine = line.contains("|")
                    && (line.trim().startsWith("|")
                    || (i + 1 < lines.length && lines[i + 1].matches("^\\s*\\|?[\\s:|-]+\\|?\\s*$")));
            if (tableLine) {
                removed = true;
                continue;
            }
            kept.add(line);
        }
        String result = String.join("\n", kept).trim();
        return removed ? result + "\n\n（表格已省略，需要我展开吗？）" : result;
    }
}
