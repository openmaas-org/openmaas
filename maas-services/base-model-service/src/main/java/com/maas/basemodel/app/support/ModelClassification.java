/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.support;

import java.util.List;
import java.util.Locale;

/**
 * 模型模态/任务类型推断（P1b 兜底采集）。
 *
 * <p>分层：app/support。优先使用结构化信号（HF pipeline_tag / model_type / architecture），
 * 其次使用标签与描述文本；无法判断时任务类型返回 null、模态返回 text。</p>
 */
public final class ModelClassification {

    /** 已知 HF pipeline_tag 集合（用于从标签/描述识别任务类型）。 */
    private static final List<String> PIPELINE_TAGS = List.of(
            "text-generation", "text2text-generation", "text-classification", "token-classification",
            "question-answering", "summarization", "translation", "fill-mask", "feature-extraction",
            "sentence-similarity", "zero-shot-classification", "table-question-answering",
            "image-classification", "image-segmentation", "object-detection", "image-to-text",
            "image-to-image", "text-to-image", "depth-estimation", "mask-generation",
            "video-classification", "text-to-video", "image-to-video",
            "automatic-speech-recognition", "audio-classification", "text-to-speech",
            "audio-to-audio", "voice-activity-detection", "text-to-audio",
            "visual-question-answering", "image-text-to-text", "any-to-any", "zero-shot-image-classification");

    private ModelClassification() {
    }

    /** 从标签/描述识别任务类型（pipeline_tag），无法识别返回 null。 */
    public static String taskType(List<String> tags, String description) {
        if (tags != null) {
            for (String t : tags) {
                if (t == null) {
                    continue;
                }
                String low = t.trim().toLowerCase(Locale.ROOT);
                if (PIPELINE_TAGS.contains(low)) {
                    return low;
                }
            }
        }
        String hay = description == null ? "" : description.toLowerCase(Locale.ROOT);
        for (String p : PIPELINE_TAGS) {
            if (hay.contains(p)) {
                return p;
            }
        }
        return null;
    }

    /**
     * 推断模态：multimodal/image/audio/video/text。综合 pipeline_tag、家族、架构与文本。
     *
     * @param taskType   任务类型（可空）
     * @param family     模型家族/架构（可空）
     * @param tags       标签（可空）
     * @param description 描述（可空）
     * @param archHint   扫描得到的架构名（可空）
     * @return 模态（默认 text）
     */
    public static String modality(String taskType, String family, List<String> tags,
                                  String description, String archHint) {
        StringBuilder sb = new StringBuilder();
        for (String s : List.of(nvl(taskType), nvl(family), nvl(archHint), nvl(description))) {
            sb.append(s).append(' ');
        }
        if (tags != null) {
            sb.append(String.join(" ", tags));
        }
        String hay = sb.toString().toLowerCase(Locale.ROOT);
        if (hay.isBlank()) {
            return "text";
        }
        if (hay.contains("image-text") || hay.contains("text-image") || hay.contains("any-to-any")
                || hay.contains("vision-language") || hay.contains("multimodal")
                || hay.contains("clip") || hay.contains("blip") || hay.contains("llava")) {
            return "multimodal";
        }
        boolean img = hay.contains("image") || hay.contains("vision") || hay.contains("segmentation")
                || hay.contains("detection") || hay.contains("depth") || hay.contains("vit")
                || hay.contains("sam") || hay.contains("diffusion");
        boolean audio = hay.contains("audio") || hay.contains("speech") || hay.contains("voice")
                || hay.contains("whisper") || hay.contains("asr") || hay.contains("tts")
                || hay.contains("wav2vec") || hay.contains("hubert");
        if (hay.contains("video")) {
            return "video";
        }
        if (img && audio) {
            return "multimodal";
        }
        if (audio) {
            return "audio";
        }
        if (img) {
            return "image";
        }
        return "text";
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }
}
