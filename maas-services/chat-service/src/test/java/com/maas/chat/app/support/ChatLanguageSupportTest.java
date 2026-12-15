/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** 法语游客语言识别与策略单元测试。 */
class ChatLanguageSupportTest {

    @Test
    void detectsFrenchAndEnglish() {
        assertEquals("fr-FR", ChatLanguageDetector.detect(
                "Bonjour, je m'appelle Sophie. J'aime beaucoup la cuisine chinoise.", "fr-FR"));
        assertEquals("en-US", ChatLanguageDetector.detect(
                "Hello, I would love to visit China and try the food.", "fr-FR"));
        assertEquals("zh-CN", ChatLanguageDetector.detect("你好，欢迎来中国。", "en-US"));
    }

    @Test
    void shortAmbiguousTextFallsBackToRoleLanguage() {
        assertEquals("fr-FR", ChatLanguageDetector.detect("Merci !", "fr-FR"));
        assertEquals("en-US", ChatLanguageDetector.detect("Okay!", "en-US"));
    }

    @Test
    void detectsJapaneseBeforeCjk() {
        assertEquals("ja", ChatLanguageDetector.detect(
                "こんにちは。東京から来ました由美です。中国の歴史に興味があります。", "zh-CN"));
        assertEquals("ja", ChatLanguageDetector.detect("ありがとうございます", "ja"));
    }

    @Test
    void japanesePolicyAllowsKanjiAndChineseWhitelist() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "ja", "en-US", 0.85, 12,
                java.util.List.of("你好", "谢谢", "再见", "好吃", "我喜欢"), "");
        assertFalse(ChatLanguagePolicy.violates(
                "こんにちは。私は中国の歴史と文化に興味があります。", policy));
        assertFalse(ChatLanguagePolicy.violates("こんにちは。你好！", policy));
        assertTrue(ChatLanguagePolicy.violates("我很喜欢中国历史和文化。", policy));
        assertTrue(ChatLanguagePolicy.violates(
                "I am very interested in Chinese history and culture.", policy));
    }

    @Test
    void detectsKorean() {
        assertEquals("ko", ChatLanguageDetector.detect(
                "안녕하세요! 저는 서울에서 온 미나예요. 중국 문화에 관심이 많아요.", "en-US"));
        assertEquals("ko", ChatLanguageDetector.detect("감사합니다", "ko"));
    }

    @Test
    void koreanPolicyRejectsChineseAndLongEnglish() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "ko", "en-US", 0.85, 50, java.util.List.of(), "");
        assertFalse(ChatLanguagePolicy.violates(
                "저는 중국의 전통 음식과 의상에 관심이 많습니다.", policy));
        assertTrue(ChatLanguagePolicy.violates("我对中国传统文化和美食很感兴趣。", policy));
        assertTrue(ChatLanguagePolicy.violates(
                "I am very interested in traditional Chinese culture and food.",
                policy));
    }

    @Test
    void detectsSpanish() {
        assertEquals("es", ChatLanguageDetector.detect(
                "¡Hola! Soy Luna, bailarina de Barcelona. Me interesa mucho la danza tradicional china.",
                "en-US"));
        assertEquals("es", ChatLanguageDetector.detect("Muchas gracias", "es"));
    }

    @Test
    void spanishPolicyRejectsChineseAndLongEnglish() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "es", "en-US", 0.85, 50, java.util.List.of(), "");
        assertFalse(ChatLanguagePolicy.violates(
                "Me encanta el flamenco y la danza tradicional china.", policy));
        assertTrue(ChatLanguagePolicy.violates("我很喜欢弗拉明戈和中国传统舞蹈。", policy));
        assertTrue(ChatLanguagePolicy.violates(
                "I really love flamenco and traditional Chinese dance performances.",
                policy));
    }

    @Test
    void detectsGerman() {
        assertEquals("de", ChatLanguageDetector.detect(
                "Hallo! Ich bin Hans, Maschinenbauingenieur aus Berlin. Ich interessiere mich für neue Energiefahrzeuge.",
                "en-US"));
        assertEquals("de", ChatLanguageDetector.detect("Sehr geehrte Damen und Herren", "de"));
    }

    @Test
    void germanPolicyRejectsChineseAndLongEnglish() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "de", "en-US", 0.85, 50, java.util.List.of(), "");
        assertFalse(ChatLanguagePolicy.violates(
                "Ich interessiere mich sehr für chinesische Elektroautos und Batterietechnik.", policy));
        assertTrue(ChatLanguagePolicy.violates("我对中国的新能源汽车和电池技术很感兴趣。", policy));
        assertTrue(ChatLanguagePolicy.violates(
                "I am very interested in Chinese electric vehicles and battery technology.",
                policy));
    }

    @Test
    void detectsArabic() {
        assertEquals("ar", ChatLanguageDetector.detect(
                "مرحباً! أنا حسن، خبير في حماية التراث الثقافي من القاهرة.", "en-US"));
        assertEquals("ar", ChatLanguageDetector.detect("شكراً جزيلاً", "ar"));
    }

    @Test
    void arabicPolicyRejectsChineseAndLongEnglish() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "ar", "en-US", 0.85, 50, java.util.List.of(), "");
        assertFalse(ChatLanguagePolicy.violates(
                "أهتم كثيراً بالتاريخ الصيني القديم والتراث الثقافي.", policy));
        assertTrue(ChatLanguagePolicy.violates("我对中国古代历史和文物保护很感兴趣。", policy));
        assertTrue(ChatLanguagePolicy.violates(
                "I am very interested in ancient Chinese history and cultural heritage.",
                policy));
    }

    @Test
    void detectsPortuguese() {
        assertEquals("pt-BR", ChatLanguageDetector.detect(
                "Olá! Eu sou Kaka, do Rio de Janeiro. Estou na China para a Feira de Cantão.",
                "en-US"));
        assertEquals("pt-BR", ChatLanguageDetector.detect("Muito obrigado!", "pt-BR"));
    }

    @Test
    void portuguesePolicyRejectsChineseAndLongEnglish() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "pt-BR", "en-US", 0.85, 50, java.util.List.of(), "");
        assertFalse(ChatLanguagePolicy.violates(
                "Estou impressionado com os robôs e a tecnologia chinesa.", policy));
        assertTrue(ChatLanguagePolicy.violates("我很喜欢广交会和机器人。", policy));
        assertTrue(ChatLanguagePolicy.violates(
                "I am really impressed by the robots and Chinese technology at the fair.",
                policy));
    }

    @Test
    void detectsRussian() {
        assertEquals("ru-RU", ChatLanguageDetector.detect(
                "Привет! Я Попова, пою и много путешествую.", "en-US"));
        assertEquals("ru-RU", ChatLanguageDetector.detect("Спасибо!", "ru-RU"));
    }

    @Test
    void russianPolicyRejectsChineseAndLongEnglish() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "ru-RU", "en-US", 0.85, 50, java.util.List.of(), "");
        assertFalse(ChatLanguagePolicy.violates(
                "Я уже была в Пекине и Шанхае, мне очень понравилось.", policy));
        assertTrue(ChatLanguagePolicy.violates("我很喜欢北京，也想去上海。", policy));
        assertTrue(ChatLanguagePolicy.violates(
                "I really enjoyed Beijing and I would love to visit Shanghai next time.",
                policy));
    }

    @Test
    void frenchPolicyRejectsChineseAndLongEnglish() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "fr-FR", "en-US", 0.85, 50, java.util.List.of(), "");
        assertFalse(ChatLanguagePolicy.violates(
                "J'ai adoré Pékin, et j'aimerais découvrir Chengdu.", policy));
        assertTrue(ChatLanguagePolicy.violates("我很喜欢北京，也想去成都。", policy));
        assertTrue(ChatLanguagePolicy.violates(
                "I really enjoyed Beijing and I would love to discover Chengdu next time.",
                policy));
    }

    @Test
    void englishPolicyKeepsExistingChineseWhitelistBehavior() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "en-US", "zh-CN", 0.92, 12,
                java.util.List.of("你好", "谢谢", "好吃"), "");
        assertFalse(ChatLanguagePolicy.violates("Hello! 你好，what a lovely day.", policy));
        assertTrue(ChatLanguagePolicy.violates("我喜欢这个地方。", policy));
    }

    @Test
    void detectsNewRoleLanguagesAndScripts() {
        assertEquals("it", ChatLanguageDetector.detect(
                "Ciao! Sono Giulia e lavoro sulla conservazione delle opere più antiche.", "it"));
        assertEquals("sv", ChatLanguageDetector.detect(
                "Hej! Jag forskar om hållbara transporter och cykling i staden.", "sv"));
        assertEquals("fa", ChatLanguageDetector.detect(
                "سلام! من پژوهشگر فرهنگ و فرش ایرانی هستم.", "fa"));
        assertEquals("uk", ChatLanguageDetector.detect(
                "Добрий день! Я хормейстерка зі Львова.", "uk"));
        assertEquals("bg", ChatLanguageDetector.detect(
                "Здравейте! Аз съм ботаник от Пловдив.", "bg"));
        assertEquals("el", ChatLanguageDetector.detect(
                "Γεια σας! Είμαι μουσειοπαιδαγωγός από την Αθήνα.", "el"));
        assertEquals("en-US", ChatLanguageDetector.detect(
                "Hello, I would like to talk about design and coffee.", "it"));
    }

    @Test
    void newLanguagePolicyBlocksEnglishAndChinese() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "it", "en-US", 0.85, 50, java.util.List.of(), "");
        assertFalse(ChatLanguagePolicy.violates(
                "Ciao, parliamo di arte e di musei.", policy));
        assertTrue(ChatLanguagePolicy.violates(
                "Hello, I would like to talk about art, museums, design, coffee and travel for a long time.", policy));
        assertTrue(ChatLanguagePolicy.violates("我很喜欢中国的博物馆。", policy));
    }

    @Test
    void detectsC2RoleLanguages() {
        assertEquals("cy", ChatLanguageDetector.detect(
                "Helo, rwyf wedi dod i Tsieina i rannu profiadau cyhoeddi.", "cy"));
        assertEquals("et", ChatLanguageDetector.detect(
                "Tere, ma uurisin digitaalseid avalikke teenuseid.", "et"));
        assertEquals("eu", ChatLanguageDetector.detect(
                "Kaixo, sukaldaritza eta hizkuntza ikertzen ditut.", "eu"));
        assertEquals("kk", ChatLanguageDetector.detect(
                "Сәлеметсіз бе, мен дала экологиясын зерттеймін.", "kk"));
        assertEquals("lv", ChatLanguageDetector.detect(
                "Sveiki, esmu koka arhitektūras dizaineris.", "lv"));
    }

    @Test
    void c2LanguagePolicyBlocksEnglishAndChinese() {
        ChatLanguagePolicy.Policy policy = new ChatLanguagePolicy.Policy(
                "cy", "en-US", 0.85, 50, java.util.List.of(), "");
        assertFalse(ChatLanguagePolicy.violates(
                "Helo, rwyf wrth fy modd yn darllen llenyddiaeth.", policy));
        assertTrue(ChatLanguagePolicy.violates(
                "Hello, I would like to talk about literature, language, food and travel for a long time.", policy));
        assertTrue(ChatLanguagePolicy.violates("我很喜欢阅读文学作品。", policy));
    }

}
