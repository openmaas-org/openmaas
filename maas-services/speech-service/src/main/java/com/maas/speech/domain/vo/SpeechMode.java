/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.domain.vo;

/** 语音任务模式。 */
public enum SpeechMode {
    /** 文件转写。 */
    ASR("asr"),
    /** 文本合成。 */
    TTS("tts");

    private final String wire;

    SpeechMode(String wire) {
        this.wire = wire;
    }

    /** 返回持久化/接口值。 */
    public String wire() {
        return wire;
    }

    /** 从持久化值还原。 */
    public static SpeechMode fromWire(String value) {
        for (SpeechMode mode : values()) {
            if (mode.wire.equals(value)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("unknown speech mode: " + value);
    }
}
