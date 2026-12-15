/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.support;

import java.util.Locale;
import java.util.Set;

/** 轻量语言识别：中文、英语、法语、俄语、葡萄牙语、阿拉伯语、德语、西班牙语及新增角色语言；用于消息语言和翻译方向。 */
public final class ChatLanguageDetector {

    private static final Set<String> FRENCH = Set.of(
            "le", "la", "les", "un", "une", "des", "du", "de", "et", "est", "je", "j",
            "tu", "vous", "nous", "il", "elle", "on", "ce", "cette", "ces", "dans",
            "pour", "avec", "pas", "que", "qui", "quoi", "comment", "pourquoi", "bonjour",
            "salut", "merci", "oui", "non", "très", "bien", "aussi", "mais", "mon", "ma",
            "mes", "votre", "notre", "sont", "être", "avoir", "fait", "faire", "aime",
            "aimez", "visiter", "voyage", "chinois", "chinoise", "france", "paris");

    private static final Set<String> PORTUGUESE = Set.of(
            "o", "os", "as", "um", "uma", "de", "do", "da", "dos", "das", "em",
            "no", "na", "nos", "nas", "para", "por", "com", "sem", "que", "se",
            "é", "são", "está", "estou", "eu", "tu", "você", "vocês", "nós",
            "eles", "elas", "meu", "minha", "seu", "sua", "muito", "bem", "mais",
            "mas", "não", "sim", "obrigado", "obrigada", "olá", "oi", "tudo",
            "negócios", "empresa", "cidade", "viagem", "feira", "robôs", "robótica",
            "inteligência", "artificial", "china", "chinês", "chinesa", "brasil", "rio",
            "cantão", "tecnologia", "comércio", "importar", "exportar");

    private static final Set<String> SPANISH = Set.of(
            "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del",
            "en", "para", "por", "con", "sin", "que", "es", "son", "está", "estoy",
            "soy", "me", "mi", "mucho", "muy", "pero", "como", "qué", "dónde",
            "cuándo", "hola", "gracias", "sí", "no", "baile", "danza", "flamenco",
            "música", "cultura", "viaje", "china", "españa", "barcelona", "también",
            "gusta", "quiero", "bailar", "arte", "escenario", "guitarra");

    private static final Set<String> GERMAN = Set.of(
            "der", "die", "das", "den", "dem", "des", "ein", "eine", "einen", "einem",
            "einer", "und", "ist", "sind", "ich", "du", "sie", "wir", "ihr", "nicht",
            "mit", "für", "auf", "von", "zu", "sehr", "auch", "aber", "wie", "was",
            "wo", "wer", "warum", "gern", "habe", "hat", "bin", "deutsch", "deutschland",
            "berlin", "china", "chinesisch", "technik", "auto", "autos", "elektroauto",
            "elektroautos", "batterie", "batterien", "maschinenbau", "ingenieur", "messe",
            "fahrzeug", "fahrzeuge", "energie", "neu", "neue", "neuen", "stadt", "reise");

    private static final Set<String> NEW_LATIN_FALLBACKS = Set.of(
            "it", "nl", "pl", "tr", "vi", "cs", "sv", "da", "nb", "cy", "et", "eu", "lv",
            "ca", "fi", "hu", "ro", "sk", "sl", "sq", "lb");

    private static final Set<String> ENGLISH = Set.of(
            "the", "a", "an", "and", "is", "are", "am", "i", "you", "he", "she", "it",
            "we", "they", "this", "that", "these", "those", "in", "for", "with", "not",
            "what", "why", "how", "hello", "hi", "thanks", "thank", "yes", "no", "very",
            "well", "also", "but", "my", "your", "our", "their", "have", "has", "do",
            "does", "did", "like", "love", "visit", "travel", "chinese", "china", "france");

    private ChatLanguageDetector() {
    }

    /**
     * 识别文本语言；无法判断时返回回退语言。
     *
     * @param text     文本
     * @param fallback 回退语言
     * @return BCP-47 风格语言码
     */
    public static String detect(String text, String fallback) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            return normalize(fallback);
        }
        if (value.codePoints().anyMatch(ChatLanguageDetector::isKana)) {
            return "ja";
        }
        if (value.codePoints().anyMatch(ChatLanguageDetector::isBengali)) {
            return "bn";
        }
        if (value.codePoints().anyMatch(ChatLanguageDetector::isTelugu)) {
            return "te";
        }
        if (value.codePoints().anyMatch(ChatLanguageDetector::isHebrew)) {
            return "he";
        }
        if (value.codePoints().anyMatch(ChatLanguageDetector::isThai)) {
            return "th";
        }
        if (value.codePoints().anyMatch(ChatLanguageDetector::isDevanagari)) {
            String devanagariFallback = normalize(fallback);
            if (devanagariFallback.startsWith("ne") || devanagariFallback.startsWith("mr")) {
                return devanagariFallback;
            }
            return "hi";
        }
        if (value.codePoints().anyMatch(ChatLanguageDetector::isCjk)) {
            return "zh-CN";
        }
        String normalizedFallback = normalize(fallback);
        if (value.codePoints().anyMatch(ChatLanguageDetector::isGreek)) {
            return "el";
        }
        if (value.codePoints().anyMatch(ChatLanguageDetector::isArabic)) {
            if (normalizedFallback.startsWith("ku")) {
                return "ku";
            }
            if (normalizedFallback.startsWith("fa")
                    || value.codePoints().anyMatch(ChatLanguageDetector::isPersian)) {
                return "fa";
            }
            return "ar";
        }
        if (value.codePoints().anyMatch(ChatLanguageDetector::isHangul)) {
            return "ko";
        }
        if (value.codePoints().anyMatch(ChatLanguageDetector::isCyrillic)) {
            if (normalizedFallback.startsWith("kk")) {
                return "kk";
            }
            if (normalizedFallback.startsWith("sr")) {
                return "sr";
            }
            if (normalizedFallback.startsWith("uk")
                    || value.codePoints().anyMatch(ChatLanguageDetector::isUkrainian)) {
                return "uk";
            }
            if (normalizedFallback.startsWith("bg")) {
                return "bg";
            }
            if (normalizedFallback.startsWith("kk")) {
                return "kk";
            }
            return "ru-RU";
        }
        int french = 0;
        int english = 0;
        int portuguese = 0;
        int german = 0;
        int spanish = 0;
        for (char ch : value.toCharArray()) {
            if (isFrenchAccent(ch)) {
                french += 2;
            }
            if (isPortugueseAccent(ch)) {
                portuguese += 2;
            }
            if (isGermanAccent(ch)) {
                german += 3;
            }
            if (isSpanishAccent(ch)) {
                spanish += 2;
            }
        }
        for (String word : value.toLowerCase(Locale.ROOT).split("[^a-zà-ÿ']+")) {
            String token = word.replace("'", "");
            if (FRENCH.contains(token)) {
                french += 1;
            }
            if (ENGLISH.contains(token)) {
                english += 1;
            }
            if (PORTUGUESE.contains(token)) {
                portuguese += 1;
            }
            if (GERMAN.contains(token)) {
                german += 1;
            }
            if (SPANISH.contains(token)) {
                spanish += 1;
            }
        }
        if (NEW_LATIN_FALLBACKS.contains(normalizedFallback)) {
            boolean clearlyEnglish = english >= 3 && english > french + 2
                    && english > spanish + 2 && english > german + 2
                    && english > portuguese + 2;
            return clearlyEnglish ? "en-US" : normalizedFallback;
        }
        if (spanish > french + 1 && spanish > english + 1
                && spanish > portuguese + 1 && spanish > german + 1) {
            return "es";
        }
        if (german > french + 1 && german > english + 1 && german > portuguese + 1
                && german > spanish + 1) {
            return "de";
        }
        if (portuguese > french + 1 && portuguese > english + 1
                && portuguese > german + 1 && portuguese > spanish + 1) {
            return "pt-BR";
        }
        if (french > english + 1 && french > portuguese + 1 && french > german + 1
                && french > spanish + 1) {
            return "fr-FR";
        }
        if (english > french + 1 && english > portuguese + 1 && english > german + 1
                && english > spanish + 1) {
            return "en-US";
        }
        if (normalizedFallback.startsWith("pt")) {
            return portuguese >= french && portuguese >= english ? "pt-BR"
                    : portuguese > 0 ? "pt-BR" : normalizedFallback;
        }
        if (normalizedFallback.startsWith("fr")) {
            return french >= english ? "fr-FR" : "en-US";
        }
        if (normalizedFallback.startsWith("en")) {
            return english > french ? "en-US" : (french > 0 ? "fr-FR" : "en-US");
        }
        if (normalizedFallback.startsWith("ru")) {
            return "ru-RU";
        }
        return normalizedFallback;
    }

    /**
     * 判断文本是否明显为英语，用于法语主语言策略校验。
     *
     * @param text 文本
     * @return 是否明显英语
     */
    public static boolean mostlyEnglish(String text) {
        return "en-US".equals(detect(text, "fr-FR"));
    }

    /** 判断孟加拉文字。 */
    public static boolean isBengali(int codePoint) {
        return codePoint >= 0x0980 && codePoint <= 0x09FF;
    }

    /** 判断天城文（印地语/尼泊尔语/马拉地语）。 */
    public static boolean isDevanagari(int codePoint) {
        return codePoint >= 0x0900 && codePoint <= 0x097F;
    }

    /** 判断泰卢固文。 */
    public static boolean isTelugu(int codePoint) {
        return codePoint >= 0x0C00 && codePoint <= 0x0C7F;
    }

    /** 判断希伯来字母。 */
    public static boolean isHebrew(int codePoint) {
        return codePoint >= 0x0590 && codePoint <= 0x05FF;
    }

    /** 判断泰文字母。 */
    public static boolean isThai(int codePoint) {
        return codePoint >= 0x0E00 && codePoint <= 0x0E7F;
    }

    /** 判断字符是否为希腊字母。 */
    public static boolean isGreek(int codePoint) {
        return (codePoint >= 0x0370 && codePoint <= 0x03FF)
                || (codePoint >= 0x1F00 && codePoint <= 0x1FFF);
    }

    /** 判断字符是否为波斯语特有字母。 */
    public static boolean isPersian(int codePoint) {
        return "پچژگکیۀ".indexOf(codePoint) >= 0;
    }

    /** 判断字符是否为乌克兰语特有字母。 */
    public static boolean isUkrainian(int codePoint) {
        return "іїєґІЇЄҐ".indexOf(codePoint) >= 0;
    }

    /** 判断字符是否为中日韩统一表意文字。 */
    public static boolean isCjk(int codePoint) {
        return (codePoint >= 0x4E00 && codePoint <= 0x9FFF)
                || (codePoint >= 0x3400 && codePoint <= 0x4DBF)
                || (codePoint >= 0xF900 && codePoint <= 0xFAFF);
    }

    /** 判断字符是否为日文假名。 */
    public static boolean isKana(int codePoint) {
        return (codePoint >= 0x3040 && codePoint <= 0x309F)
                || (codePoint >= 0x30A0 && codePoint <= 0x30FF)
                || (codePoint >= 0xFF66 && codePoint <= 0xFF9D);
    }

    /** 判断字符是否为韩文 Hangul。 */
    public static boolean isHangul(int codePoint) {
        return (codePoint >= 0xAC00 && codePoint <= 0xD7AF)
                || (codePoint >= 0x1100 && codePoint <= 0x11FF)
                || (codePoint >= 0x3130 && codePoint <= 0x318F);
    }

    /** 判断字符是否为阿拉伯字母。 */
    public static boolean isArabic(int codePoint) {
        return (codePoint >= 0x0600 && codePoint <= 0x06FF)
                || (codePoint >= 0x0750 && codePoint <= 0x077F)
                || (codePoint >= 0x08A0 && codePoint <= 0x08FF)
                || (codePoint >= 0xFB50 && codePoint <= 0xFDFF)
                || (codePoint >= 0xFE70 && codePoint <= 0xFEFF);
    }

    /** 判断字符是否为西里尔字母。 */
    public static boolean isCyrillic(int codePoint) {
        return (codePoint >= 0x0400 && codePoint <= 0x04FF)
                || (codePoint >= 0x0500 && codePoint <= 0x052F);
    }

    private static boolean isFrenchAccent(char ch) {
        return "àâäçéèêëîïôöùûüÿœæ".indexOf(Character.toLowerCase(ch)) >= 0;
    }

    private static boolean isPortugueseAccent(char ch) {
        return "ãõáâàçéêíóôõúü".indexOf(Character.toLowerCase(ch)) >= 0;
    }

    private static boolean isGermanAccent(char ch) {
        return "äöüß".indexOf(Character.toLowerCase(ch)) >= 0;
    }

    private static boolean isSpanishAccent(char ch) {
        return "ñáéíóúü¿¡".indexOf(Character.toLowerCase(ch)) >= 0;
    }

    private static String normalize(String language) {
        if (language == null || language.isBlank()) {
            return "zh-CN";
        }
        String value = language.trim();
        if (value.startsWith("ar")) {
            return "ar";
        }
        if (value.startsWith("ko")) {
            return "ko";
        }
        if (value.startsWith("ja")) {
            return "ja";
        }
        if (value.startsWith("pt")) {
            return "pt-BR";
        }
        if (value.startsWith("fr")) {
            return "fr-FR";
        }
        if (value.startsWith("en")) {
            return "en-US";
        }
        if (value.startsWith("zh")) {
            return "zh-CN";
        }
        return value;
    }
}
