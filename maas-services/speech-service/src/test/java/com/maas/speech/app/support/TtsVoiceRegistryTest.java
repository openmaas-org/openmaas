/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** TTS 音色注册表测试。 */
class TtsVoiceRegistryTest {

    private final TtsVoiceRegistry registry = new TtsVoiceRegistry(new ObjectMapper());

    /** Pack A 音色必须可用且语言来自注册表。 */
    @Test
    void shouldResolvePackAVoices() {
        TtsVoiceRegistry.ResolvedVoice italian = registry.require("it_IT-serena-medium");
        assertThat(italian.service().language()).isEqualTo("it");
        assertThat(italian.service().serviceId()).isEqualTo("speech:tts-it");
        assertThat(italian.voice().engine()).isEqualTo("piper");
        assertThat(italian.service().group()).isEqualTo("european");
        assertThat(italian.service().order()).isEqualTo(5);

        TtsVoiceRegistry.ResolvedVoice norwegian = registry.require("no_NO-talesyntese-medium");
        assertThat(norwegian.service().language()).isEqualTo("nb");
        assertThat(norwegian.service().serviceId()).isEqualTo("speech:tts-nb");
        assertThat(norwegian.service().group()).isEqualTo("european");

        TtsVoiceRegistry.ResolvedVoice persian = registry.require("fa_IR-amir-medium");
        assertThat(persian.service().language()).isEqualTo("fa");
        assertThat(persian.service().group()).isEqualTo("middle_east");
        assertThat(persian.voice().license()).isEqualTo("CC0");
        assertThat(persian.voice().commercialUse()).isTrue();

        TtsVoiceRegistry.ResolvedVoice sanskrit = registry.require("hi_IN-priyamvada-medium");
        assertThat(sanskrit.service().language()).isEqualTo("hi");
        assertThat(sanskrit.voice().commercialUse()).isFalse();
    }

    /** 注册表覆盖原有、Pack A/B/C 与 Pack C2 的 46 种 TTS 语言。 */
    @Test
    void shouldExposeAllTtsServices() {
        assertThat(registry.services()).hasSize(46);
        assertThat(registry.defaultVoice("speech:tts-zh")).isEqualTo("zf_001");
        assertThat(registry.defaultVoice("speech:tts-fr")).isEqualTo("fr_FR-siwis-medium");
        assertThat(registry.find("ms_MY-unknown")).isEmpty();
    }
}
