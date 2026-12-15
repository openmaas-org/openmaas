/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.speech.adapter.web.dto.SpeechServiceView;
import com.maas.speech.app.support.AsrLanguageRegistry;
import com.maas.speech.app.support.SpeechCatalogI18n;
import com.maas.speech.app.support.TtsVoiceRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 内部服务目录：供 serving-service 聚合 model-services；不暴露引擎细节。 */
@RestController
@RequestMapping("/internal/speech")
public class SpeechCatalogController {

    private final TtsVoiceRegistry voiceRegistry;
    private final AsrLanguageRegistry asrRegistry;
    private final SpeechCatalogI18n i18n;

    /** 注入语音注册表与 i18n。 */
    public SpeechCatalogController(TtsVoiceRegistry voiceRegistry,
                                   AsrLanguageRegistry asrRegistry,
                                   SpeechCatalogI18n i18n) {
        this.voiceRegistry = voiceRegistry;
        this.asrRegistry = asrRegistry;
        this.i18n = i18n;
    }

    /** 返回当前 App Plane 的语音服务。 */
    @GetMapping("/services")
    public Result<List<SpeechServiceView>> services(Locale locale) {
        List<SpeechServiceView> services = new ArrayList<>();
        for (AsrLanguageRegistry.Service service : asrRegistry.visibleServices()) {
            String name = i18n.asrName(service.language(), locale, service.displayName());
            String desc = i18n.asrDesc(service.language(), service.engine(), locale, service.description());
            services.add(new SpeechServiceView(service.serviceId(), service.modelRevision(),
                    name, desc, "asr", service.status(),
                    List.of(), null, service.maxAudioSeconds(), service.language(),
                    service.group(), service.order(), true));
        }
        for (TtsVoiceRegistry.Service service : voiceRegistry.services()) {
            String engine = service.voices().stream().map(TtsVoiceRegistry.Voice::engine)
                    .findFirst().orElse("");
            String name = i18n.ttsName(service.language(), locale, service.displayName());
            String desc = i18n.ttsDesc(service.language(), engine, locale, service.description());
            services.add(new SpeechServiceView(service.serviceId(), service.revisionId(),
                    name, desc, "tts", service.status(),
                    service.voices().stream().map(TtsVoiceRegistry.Voice::voiceId).toList(),
                    service.maxChars(), service.maxAudioSeconds(), service.language(),
                    service.group(), service.order(), service.voices().stream()
                            .allMatch(TtsVoiceRegistry.Voice::commercialUse)));
        }
        return Result.ok(services);
    }
}
