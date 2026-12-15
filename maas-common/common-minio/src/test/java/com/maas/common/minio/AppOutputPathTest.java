/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** AppOutputPath 单测。 */
class AppOutputPathTest {

    private static final Instant DAY = Instant.parse("2026-10-23T12:00:00Z");

    @Test
    void buildsOutputKeyWithUtcDatePartition() {
        assertEquals("outputs/speech-tts/tenant-7/2026/10/23/9001/9101.wav",
                AppOutputPath.output(AppOutputPath.App.SPEECH_TTS, 7, DAY, 9001, 9101, "wav"));
        assertEquals("outputs/imagegen/tenant-0/2026/10/23/2112/2112.png",
                AppOutputPath.output(AppOutputPath.App.IMAGEGEN, 0, DAY, 2112, 2112, "PNG"));
    }

    @Test
    void buildsStagingKey() {
        assertEquals("staging/speech-asr/tenant-0/2026/10/23/9002/input.wav",
                AppOutputPath.staging(AppOutputPath.App.SPEECH_ASR, 0, DAY, 9002, "wav"));
    }

    @Test
    void keepsDateStableAcrossMidnightRetry() {
        Instant beforeMidnight = Instant.parse("2026-10-23T23:59:59Z");
        Instant afterMidnight = Instant.parse("2026-10-24T00:00:01Z");
        String first = AppOutputPath.output(AppOutputPath.App.SPEECH_TTS, 0, beforeMidnight, 1, 2, "wav");
        String retry = AppOutputPath.output(AppOutputPath.App.SPEECH_TTS, 0, beforeMidnight, 1, 2, "wav");
        assertEquals(first, retry);
        assertEquals("outputs/speech-tts/tenant-0/2026/10/23/1/2.wav", first);
        assertEquals("outputs/speech-tts/tenant-0/2026/10/24/1/2.wav",
                AppOutputPath.output(AppOutputPath.App.SPEECH_TTS, 0, afterMidnight, 1, 2, "wav"));
    }

    @Test
    void buildsPrefixAndSnapshot() {
        assertEquals("outputs/imagegen/tenant-0/2026/10/23/2112",
                AppOutputPath.outputPrefix(AppOutputPath.App.IMAGEGEN, 0, DAY, 2112));
        assertEquals("outputs/imagegen/tenant-0/2026/10/23/2112/snapshots/step-0006.png",
                AppOutputPath.snapshot(AppOutputPath.App.IMAGEGEN, 0, DAY, 2112, 6));
    }

    @Test
    void rejectsInvalidInputs() {
        assertThrows(IllegalArgumentException.class,
                () -> AppOutputPath.output(null, 0, DAY, 1, 2, "wav"));
        assertThrows(IllegalArgumentException.class,
                () -> AppOutputPath.output(AppOutputPath.App.SPEECH_TTS, -1, DAY, 1, 2, "wav"));
        assertThrows(IllegalArgumentException.class,
                () -> AppOutputPath.output(AppOutputPath.App.SPEECH_TTS, 0, null, 1, 2, "wav"));
        assertThrows(IllegalArgumentException.class,
                () -> AppOutputPath.output(AppOutputPath.App.SPEECH_TTS, 0, DAY, 0, 2, "wav"));
        assertThrows(IllegalArgumentException.class,
                () -> AppOutputPath.output(AppOutputPath.App.SPEECH_TTS, 0, DAY, 1, 0, "wav"));
        assertThrows(IllegalArgumentException.class,
                () -> AppOutputPath.output(AppOutputPath.App.SPEECH_TTS, 0, DAY, 1, 2, "../wav"));
        assertThrows(IllegalArgumentException.class,
                () -> AppOutputPath.output(AppOutputPath.App.SPEECH_TTS, 0, DAY, 1, 2, "exe"));
        assertThrows(IllegalArgumentException.class,
                () -> AppOutputPath.staging(AppOutputPath.App.SPEECH_ASR, 0, DAY, 1, "png"));
    }
}
