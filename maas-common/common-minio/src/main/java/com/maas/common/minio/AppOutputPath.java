/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;

/**
 * AI 应用产物对象 key 生成器。
 *
 * <p>分层：common-minio。统一路径为
 * {@code {app}/tenant-{tenantId}/{yyyy}/{mm}/{dd}/{jobId}/{artifactId}.{ext}}；
 * 暂存路径为 {@code {app}/tenant-{tenantId}/{yyyy}/{mm}/{dd}/{jobId}/input.{ext}}。
 * 日期取任务 createdAt 的 UTC 日期，保证同一任务重试路径稳定。</p>
 */
public final class AppOutputPath {

    /** 应用面统一桶；outputs/staging 通过前缀隔离。 */
    public static final String APP_BUCKET = "maas-app";
    /** 兼容旧调用的输出桶常量；已与应用桶合并。 */
    public static final String OUTPUT_BUCKET = APP_BUCKET;
    /** 兼容旧调用的暂存桶常量；已与应用桶合并。 */
    public static final String STAGING_BUCKET = APP_BUCKET;
    /** 正式产物前缀。 */
    public static final String OUTPUT_ROOT = "outputs";
    /** 暂存输入前缀。 */
    public static final String STAGING_ROOT = "staging";

    private static final DateTimeFormatter DATE = DateTimeFormatter
            .ofPattern("yyyy/MM/dd")
            .withZone(ZoneOffset.UTC);
    private static final Set<String> EXTENSIONS = Set.of(
            "png", "jpg", "jpeg", "wav", "flac", "mp3", "mp4", "webm", "txt");
    private static final Set<String> STAGING_EXTENSIONS = Set.of(
            "wav", "mp3", "m4a", "flac", "ogg", "webm");

    private AppOutputPath() {
    }

    /** 受控应用标识；新增应用必须在此登记，禁止业务代码传任意字符串。 */
    public enum App {
        /** 图像生成。 */
        IMAGEGEN("imagegen"),
        /** 语音合成。 */
        SPEECH_TTS("speech-tts"),
        /** 语音识别输入/产物。 */
        SPEECH_ASR("speech-asr"),
        /** 对话应用附件（原始语音/TTS 音频/图片）。 */
        CHAT("chat");

        private final String key;

        App(String key) {
            this.key = key;
        }

        /**
         * 返回路径中的稳定应用标识。
         *
         * @return 应用标识
         */
        public String key() {
            return key;
        }
    }

    /**
     * 生成应用产物 key。
     *
     * @param app        应用
     * @param tenantId   租户 ID，必须 >=0
     * @param createdAt  任务提交时间，决定 UTC 日期分片
     * @param jobId      任务 ID，必须 >0
     * @param artifactId 产物 ID，必须 >0
     * @param extension  扩展名，受控白名单
     * @return 对象 key
     * @throws IllegalArgumentException 参数非法
     */
    public static String output(App app, long tenantId, Instant createdAt, long jobId,
                                long artifactId, String extension) {
        requireApp(app);
        requireTenant(tenantId);
        requirePositive(jobId, "jobId");
        requirePositive(artifactId, "artifactId");
        String ext = normalizeExtension(extension, EXTENSIONS);
        return outputPrefix(app, tenantId, createdAt, jobId) + "/" + artifactId + "." + ext;
    }

    /**
     * 生成应用暂存输入 key。
     *
     * @param app       应用
     * @param tenantId  租户 ID，必须 >=0
     * @param createdAt 任务提交时间，决定 UTC 日期分片
     * @param jobId     任务 ID，必须 >0
     * @param extension 输入扩展名，受控白名单
     * @return 对象 key
     * @throws IllegalArgumentException 参数非法
     */
    public static String staging(App app, long tenantId, Instant createdAt, long jobId,
                                 String extension) {
        requireApp(app);
        requireTenant(tenantId);
        requirePositive(jobId, "jobId");
        String ext = normalizeExtension(extension, STAGING_EXTENSIONS);
        return stagingPrefix(app, tenantId, createdAt, jobId) + "/input." + ext;
    }

    /**
     * 生成正式产物任务目录前缀。
     *
     * @param app       应用
     * @param tenantId  租户 ID
     * @param createdAt 任务提交时间
     * @param jobId     任务 ID
     * @return {@code outputs/{app}/tenant-{id}/{yyyy}/{mm}/{dd}/{jobId}}
     */
    public static String outputPrefix(App app, long tenantId, Instant createdAt, long jobId) {
        requireApp(app);
        requireTenant(tenantId);
        requirePositive(jobId, "jobId");
        if (createdAt == null) {
            throw new IllegalArgumentException("createdAt must not be null");
        }
        return OUTPUT_ROOT + "/" + app.key() + "/tenant-" + tenantId + "/"
                + DATE.format(createdAt) + "/" + jobId;
    }

    /**
     * 生成暂存输入任务目录前缀。
     *
     * @param app       应用
     * @param tenantId  租户 ID
     * @param createdAt 任务提交时间
     * @param jobId     任务 ID
     * @return {@code staging/{app}/tenant-{id}/{yyyy}/{mm}/{dd}/{jobId}}
     */
    public static String stagingPrefix(App app, long tenantId, Instant createdAt, long jobId) {
        requireApp(app);
        requireTenant(tenantId);
        requirePositive(jobId, "jobId");
        if (createdAt == null) {
            throw new IllegalArgumentException("createdAt must not be null");
        }
        return STAGING_ROOT + "/" + app.key() + "/tenant-" + tenantId + "/"
                + DATE.format(createdAt) + "/" + jobId;
    }

    /**
     * 生成过程快照 key。
     *
     * @param app       应用
     * @param tenantId  租户 ID
     * @param createdAt 任务提交时间
     * @param jobId     任务 ID
     * @param step      采样步数
     * @return 快照对象 key
     */
    public static String snapshot(App app, long tenantId, Instant createdAt, long jobId, int step) {
        if (step < 1) {
            throw new IllegalArgumentException("step must be >= 1");
        }
        return outputPrefix(app, tenantId, createdAt, jobId)
                + "/snapshots/step-" + String.format("%04d", step) + ".png";
    }

    /** 校验应用非空。 */
    private static void requireApp(App app) {
        if (app == null) {
            throw new IllegalArgumentException("app must not be null");
        }
    }

    /** 校验租户 ID。 */
    private static void requireTenant(long tenantId) {
        if (tenantId < 0) {
            throw new IllegalArgumentException("tenantId must be >= 0");
        }
    }

    /** 校验正数 ID。 */
    private static void requirePositive(long value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be > 0");
        }
    }

    /** 规范化并校验扩展名。 */
    private static String normalizeExtension(String extension, Set<String> allowed) {
        if (extension == null || extension.isBlank()) {
            throw new IllegalArgumentException("extension must not be blank");
        }
        String ext = extension.trim().toLowerCase(Locale.ROOT);
        if (!allowed.contains(ext)) {
            throw new IllegalArgumentException("unsupported extension: " + extension);
        }
        return ext;
    }
}
