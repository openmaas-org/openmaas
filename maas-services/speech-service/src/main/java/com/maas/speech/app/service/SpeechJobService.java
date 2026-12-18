/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.minio.AppOutputPath;
import com.maas.common.minio.MinioTemplate;
import com.maas.common.web.security.UserContext;
import com.maas.speech.domain.entity.SpeechJob;
import com.maas.speech.domain.repository.SpeechJobRepository;
import com.maas.speech.domain.vo.SpeechJobStatus;
import com.maas.speech.domain.vo.SpeechMode;
import com.maas.speech.app.support.AsrLanguageRegistry;
import com.maas.speech.app.support.SpeechSecretCipher;
import com.maas.speech.app.support.TtsVoiceRegistry;
import com.maas.speech.infrastructure.rpc.SpeechAsrWorkerClient;
import com.maas.speech.infrastructure.rpc.SpeechAuditClient;
import com.maas.speech.infrastructure.rpc.SpeechTtsWorkerClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 语音任务应用服务：提交、查询、取消与输入清理。 */
@Service
public class SpeechJobService {

    private static final Logger log = LoggerFactory.getLogger(SpeechJobService.class);
    private static final Set<String> ASR_EXTENSIONS = Set.of("wav", "mp3", "m4a", "flac", "ogg", "webm");
    private final SpeechJobRepository repository;
    private final TtsVoiceRegistry voiceRegistry;
    private final AsrLanguageRegistry asrRegistry;
    private final MinioTemplate minio;
    private final SpeechAsrWorkerClient asrWorker;
    private final SpeechTtsWorkerClient ttsWorker;
    private final SpeechQuotaService quota;
    private final SpeechLeaseService lease;
    private final SpeechAuditClient audit;
    private final SpeechSecretCipher secretCipher;
    private final String inputBucket;
    private final String outputBucket;
    private final long maxInputBytes;
    private final Duration resultTtl;
    private final Duration chatResultTtl;
    private final int leaseSeconds;
    private final int asrLeaseSeconds;
    private final int ttsLeaseSeconds;
    private final String workerId;

    public SpeechJobService(SpeechJobRepository repository, TtsVoiceRegistry voiceRegistry,
                            AsrLanguageRegistry asrRegistry, MinioTemplate minio,
                            SpeechAsrWorkerClient asrWorker, SpeechTtsWorkerClient ttsWorker,
                            SpeechQuotaService quota, SpeechLeaseService lease,
                            SpeechAuditClient audit, SpeechSecretCipher secretCipher,
                            @Value("${maas.speech.input-bucket:maas-app}") String inputBucket,
                            @Value("${maas.speech.output-bucket:maas-app}") String outputBucket,
                            @Value("${maas.speech.max-input-bytes:52428800}") long maxInputBytes,
                            @Value("${maas.speech.result-ttl-hours:720}") long resultTtlHours,
                            @Value("${maas.speech.chat-result-ttl-hours:24}") long chatResultTtlHours,
                            @Value("${maas.speech.queue.lease-seconds:120}") int leaseSeconds,
                            @Value("${maas.speech.lease.asr-seconds:300}") int asrLeaseSeconds,
                            @Value("${maas.speech.lease.tts-seconds:600}") int ttsLeaseSeconds,
                            @Value("${HOSTNAME:speech-service}") String hostname) {
        this.repository = repository;
        this.voiceRegistry = voiceRegistry;
        this.asrRegistry = asrRegistry;
        this.minio = minio;
        this.asrWorker = asrWorker;
        this.ttsWorker = ttsWorker;
        this.quota = quota;
        this.lease = lease;
        this.audit = audit;
        this.secretCipher = secretCipher;
        this.inputBucket = inputBucket;
        this.outputBucket = outputBucket;
        this.maxInputBytes = maxInputBytes;
        this.resultTtl = Duration.ofHours(Math.max(1, resultTtlHours));
        this.chatResultTtl = Duration.ofHours(Math.max(1, chatResultTtlHours));
        this.leaseSeconds = Math.max(30, leaseSeconds);
        this.asrLeaseSeconds = Math.max(60, asrLeaseSeconds);
        this.ttsLeaseSeconds = Math.max(60, ttsLeaseSeconds);
        this.workerId = hostname + "-tts";
    }

    /** 提交 ASR 文件任务。 */
    public SpeechJob submitAsr(MultipartFile file, String language, String idempotencyKey,
                               String source) {
        String userId = currentUserId();
        String origin = normalizeSource(source);
        String key = blankToNull(idempotencyKey);
        if (key != null) {
            var existing = repository.findByIdempotency(userId, key);
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        String extension = validate(file);
        String requestedLanguage = language == null || language.isBlank() ? "auto" : language;
        AsrLanguageRegistry.Service asrService = asrRegistry.resolve(requestedLanguage);
        if (asrService == null) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "不支持的 ASR 语言: " + requestedLanguage);
        }
        String lang = asrService.language();
        Instant createdAt = Instant.now();
        long jobId = IdWorker.getId();
        if (!lease.acquire(TenantContext.getTenantId(), userId, jobId, asrLeaseSeconds)) {
            throw new BizException(ErrorCode.SPEECH_BUSY);
        }
        String objectKey = AppOutputPath.staging(AppOutputPath.App.SPEECH_ASR,
                TenantContext.getTenantId(), createdAt, jobId, extension);
        try (InputStream in = file.getInputStream()) {
            minio.ensureBucket(inputBucket);
            minio.putObject(inputBucket, objectKey, in, file.getSize(), file.getContentType());
        } catch (Exception ex) {
            lease.release(TenantContext.getTenantId(), userId, jobId);
            log.error("[SPEECH] upload input failed jobId={} err={}", jobId, ex.getMessage());
            throw new BizException(ErrorCode.INTERNAL_ERROR, "上传音频失败");
        }
        SpeechJob job = SpeechJob.queuedAsr(jobId, TenantContext.getTenantId(), userId,
                asrService.serviceId(), asrService.modelRevision(), origin, asrService.engine(),
                asrService.engineVersion(), asrService.modelRevision(), lang,
                inputBucket, objectKey, extension, file.getSize(),
                key, "req-" + jobId, TraceIdHolder.getOrCreate(), createdAt,
                expiresAt(origin, createdAt));
        try {
            repository.save(job);
        } catch (DuplicateKeyException ex) {
            deleteInput(job);
            lease.release(TenantContext.getTenantId(), userId, jobId);
            return repository.findByIdempotency(userId, key).orElseThrow(() -> ex);
        }
        audit.record(job, "speech.asr.submit", Map.of("format", extension, "bytes", file.getSize()));
        log.info("[SPEECH] submitted jobId={} bytes={} format={} lang={}",
                jobId, file.getSize(), extension, lang);
        return job;
    }

    /** 探测音频语言；只上传临时对象，请求结束即删除，不计入任务。 */
    public com.maas.speech.adapter.web.dto.SpeechDetectResponse detectAsrLanguage(
            MultipartFile file) {
        String extension = validate(file);
        long detectId = IdWorker.getId();
        Instant createdAt = Instant.now();
        String objectKey = AppOutputPath.staging(AppOutputPath.App.SPEECH_ASR,
                TenantContext.getTenantId(), createdAt, detectId, extension);
        try (InputStream in = file.getInputStream()) {
            minio.ensureBucket(inputBucket);
            minio.putObject(inputBucket, objectKey, in, file.getSize(), file.getContentType());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "上传音频失败");
        }
        try {
            // 复用 worker 预签名读取路径；探测结果不落库。
            String inputUrl = minio.presignGetInternal(inputBucket, objectKey, 900);
            SpeechAsrWorkerClient.DetectResult result = asrWorker.detect(inputUrl);
            return new com.maas.speech.adapter.web.dto.SpeechDetectResponse(
                    result.language(), result.probability(), result.audioSeconds());
        } finally {
            try {
                minio.remove(inputBucket, objectKey);
            } catch (Exception ex) {
                log.warn("[SPEECH] delete detect input failed key={} err={}",
                        objectKey, ex.getMessage());
            }
        }
    }

    /** 提交 TTS 任务；原文只发给 worker，不落库。 */
    public SpeechJob submitTts(String text, String voiceId, BigDecimal speed, String idempotencyKey,
                               String source) {
        String userId = currentUserId();
        String origin = normalizeSource(source);
        String key = blankToNull(idempotencyKey);
        if (key != null) {
            var existing = repository.findByIdempotency(userId, key);
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        String normalized = text == null ? "" : text.trim();
        int chars = normalized.codePointCount(0, normalized.length());
        if (chars < 1 || chars > 200) {
            throw new BizException(ErrorCode.INVALID_PARAM, "文本长度必须为 1–200 字");
        }
        String voice = voiceId == null || voiceId.isBlank()
                ? voiceRegistry.defaultVoice("speech:tts-zh") : voiceId.trim();
        TtsVoiceRegistry.ResolvedVoice resolved = voiceRegistry.find(voice)
                .orElseThrow(() -> new BizException(ErrorCode.INVALID_PARAM, "不支持的音色"));
        BigDecimal rate = speed == null ? BigDecimal.ONE : speed;
        if (rate.compareTo(new BigDecimal("0.7")) < 0
                || rate.compareTo(new BigDecimal("1.3")) > 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "语速必须在 0.7–1.3");
        }
        int reserved = Math.max(1, (chars + 2) / 3 + 5);
        Instant createdAt = Instant.now();
        long jobId = IdWorker.getId();
        long artifactId = IdWorker.getId();
        quota.reserve(TenantContext.getTenantId(), userId, reserved);
        if (!lease.acquire(TenantContext.getTenantId(), userId, jobId, ttsLeaseSeconds)) {
            quota.release(TenantContext.getTenantId(), userId, reserved);
            throw new BizException(ErrorCode.SPEECH_BUSY);
        }
        String objectKey = AppOutputPath.output(AppOutputPath.App.SPEECH_TTS,
                TenantContext.getTenantId(), createdAt, jobId, artifactId, "wav");
        TtsVoiceRegistry.Service voiceService = resolved.service();
        TtsVoiceRegistry.Voice voiceInfo = resolved.voice();
        String serviceId = voiceService.serviceId();
        String revisionId = voiceService.revisionId();
        String engineId = voiceInfo.engine();
        String engineVersion = voiceInfo.engineVersion();
        String modelRevision = voiceInfo.modelRevision();
        SpeechJob job = SpeechJob.queuedTts(jobId, TenantContext.getTenantId(), userId,
                serviceId, revisionId, origin, engineId, engineVersion,
                modelRevision, voice, voiceService.language(), rate, secretCipher.encrypt(normalized),
                sha256(normalized), chars, reserved, outputBucket, objectKey, artifactId,
                key, "req-" + jobId,
                TraceIdHolder.getOrCreate(), createdAt, expiresAt(origin, createdAt));
        try {
            repository.save(job);
        } catch (DuplicateKeyException ex) {
            quota.release(TenantContext.getTenantId(), userId, reserved);
            lease.release(TenantContext.getTenantId(), userId, jobId);
            return repository.findByIdempotency(userId, key).orElseThrow(() -> ex);
        }
        if (!repository.lease(jobId, workerId, Instant.now().plusSeconds(ttsLeaseSeconds))) {
            repository.markFailed(jobId, "TTS_DISPATCH_FAILED", "任务调度失败",
                    expiresAt(origin, Instant.now()));
            quota.release(TenantContext.getTenantId(), userId, reserved);
            lease.release(TenantContext.getTenantId(), userId, jobId);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "任务调度失败");
        }
        try {
            minio.ensureBucket(outputBucket);
            String outputUrl = minio.presignPutInternal(outputBucket, objectKey, 900);
            var result = ttsWorker.submit(String.valueOf(jobId), normalized, voice, rate, outputUrl,
                    job.getRequestId(), job.getTraceId());
            repository.attachWorkerJob(jobId, result.jobId(),
                    Instant.now().plusSeconds(ttsLeaseSeconds));
            audit.record(job, "speech.tts.submit",
                    Map.of("chars", chars, "voiceId", voice, "speed", rate));
            log.info("[SPEECH] submitted tts jobId={} chars={} voice={} speed={}",
                    jobId, chars, voice, rate);
            return repository.findByIdSystem(jobId).orElse(job);
        } catch (BizException ex) {
            deleteOutput(job);
            repository.markFailed(jobId, "TTS_UNAVAILABLE", "语音合成服务暂不可用",
                    expiresAt(origin, Instant.now()));
            quota.release(TenantContext.getTenantId(), userId, reserved);
            lease.release(TenantContext.getTenantId(), userId, jobId);
            throw ex;
        } catch (Exception ex) {
            deleteOutput(job);
            repository.markFailed(jobId, "TTS_DISPATCH_FAILED", "语音合成任务提交失败",
                    expiresAt(origin, Instant.now()));
            quota.release(TenantContext.getTenantId(), userId, reserved);
            lease.release(TenantContext.getTenantId(), userId, jobId);
            log.warn("[SPEECH] tts dispatch failed jobId={} err={}", jobId, ex.getMessage());
            throw new BizException(ErrorCode.MODEL_SERVICE_UNAVAILABLE, "语音合成服务暂不可用");
        }
    }

    /**
     * worker job 丢失后重派；最多重试 2 次。
     *
     * @param job 任务
     * @return 是否已重派/重新排队
     */
    public boolean retryLost(SpeechJob job) {
        if (job.getAttempts() >= 2) {
            return false;
        }
        if (job.getMode() == com.maas.speech.domain.vo.SpeechMode.ASR) {
            boolean queued = repository.retryQueued(job.getId(), "WORKER_JOB_LOST",
                    "worker job 丢失，等待重派");
            log.warn("[SPEECH] retry queued jobId={} attempts={}", job.getId(),
                    job.getAttempts() + 1);
            return queued;
        }
        try {
            String text = secretCipher.decrypt(job.getTtsTextCipher());
            String outputUrl = minio.presignPutInternal(job.getOutputBucket(),
                    job.getOutputObjectKey(), 900);
            var result = ttsWorker.submit(String.valueOf(job.getId()), text,
                    job.getVoiceId(), job.getSpeed(), outputUrl,
                    job.getRequestId(), job.getTraceId());
            repository.attachWorkerJobRetry(job.getId(), workerId, result.jobId(),
                    java.time.Instant.now().plusSeconds(ttsLeaseSeconds));
            log.warn("[SPEECH] retry dispatched jobId={} workerJobId={} attempts={}",
                    job.getId(), result.jobId(), job.getAttempts() + 1);
            return true;
        } catch (Exception ex) {
            log.warn("[SPEECH] retry dispatch failed jobId={} err={}",
                    job.getId(), ex.getMessage());
            return false;
        }
    }

    /** 查询 TTS 产物；校验归属、状态和过期时间。 */
    public SpeechJob artifact(Long artifactId) {
        SpeechJob job = repository.findByArtifactId(artifactId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "语音产物不存在"));
        if (!UserContext.isPlatformAdmin() && !currentUserId().equals(job.getUserId())) {
            throw new BizException(ErrorCode.NOT_FOUND, "语音产物不存在");
        }
        if (job.getStatus() != com.maas.speech.domain.vo.SpeechJobStatus.SUCCEEDED
                || job.getOutputObjectKey() == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "语音产物不存在");
        }
        if (job.getExpiresAt() != null && job.getExpiresAt().isBefore(Instant.now())) {
            throw new BizException(ErrorCode.MODEL_SERVICE_ARTIFACT_EXPIRED);
        }
        return job;
    }

    /** 查询任务并校验归属。 */
    public SpeechJob view(Long id) {
        SpeechJob job = requireOwned(id);
        return job;
    }

    /** 查询当前用户语音中心历史。 */
    public PageResult<SpeechJob> history(long page, long size, String mode, String status) {
        String userId = currentUserId();
        String normalizedMode = normalizeMode(mode);
        String normalizedStatus = normalizeStatus(status);
        long current = Math.max(1, page);
        long limit = Math.min(Math.max(1, size), 50);
        long total = repository.countHistory(userId, normalizedMode, normalizedStatus);
        return PageResult.of(current, limit, total,
                repository.findHistory(userId, normalizedMode, normalizedStatus, current, limit));
    }

    /** 解密当前用户可见的 TTS 原文。 */
    public String historyText(SpeechJob job) {
        if (job == null || job.getMode() != SpeechMode.TTS) {
            return null;
        }
        return secretCipher.decrypt(job.getTtsTextCipher());
    }

    /** 删除单条历史及对象。 */
    public void deleteHistory(Long id) {
        SpeechJob job = requireSelf(id);
        if (!"center".equals(job.getSource())) {
            throw new BizException(ErrorCode.NOT_FOUND, "语音任务不存在");
        }
        deleteInput(job);
        deleteOutput(job);
        repository.deleteById(id);
        audit.record(job, "speech.history.delete", Map.of("mode", job.getMode().wire()));
    }

    /** 清空当前用户历史及对象。 */
    public int clearHistory() {
        String userId = currentUserId();
        int deleted = 0;
        while (true) {
            var rows = repository.findOwned(userId, 100);
            if (rows.isEmpty()) {
                break;
            }
            for (SpeechJob job : rows) {
                deleteInput(job);
                deleteOutput(job);
                repository.deleteById(job.getId());
                deleted++;
            }
        }
        if (deleted > 0) {
            audit.recordAction(TenantContext.getTenantId(), userId, "speech.history.clear",
                    Map.of("count", deleted));
        }
        return deleted;
    }

    private Instant expiresAt(String source, Instant now) {
        return now.plus("chat".equals(source) ? chatResultTtl : resultTtl);
    }

    private String normalizeSource(String source) {
        if (source == null || source.isBlank()) {
            return "center";
        }
        String value = source.trim().toLowerCase(Locale.ROOT);
        if (!value.equals("center") && !value.equals("chat")) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的语音来源");
        }
        return value;
    }

    private String normalizeMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return null;
        }
        String value = mode.trim().toLowerCase(Locale.ROOT);
        if (!value.equals("asr") && !value.equals("tts")) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的语音模式");
        }
        return value;
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String value = status.trim().toLowerCase(Locale.ROOT);
        try {
            SpeechJobStatus.fromWire(value);
            return value;
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的语音状态");
        }
    }

    /** 取消任务。 */
    public SpeechJob cancel(Long id) {
        SpeechJob job = requireOwned(id);
        if (job.getStatus().terminal()) {
            return job;
        }
        if (job.getStatus() == com.maas.speech.domain.vo.SpeechJobStatus.RUNNING) {
            cancelWorker(job);
        }
        deleteInput(job);
        deleteOutput(job);
        repository.markCancelled(id, expiresAt(job.getSource(), Instant.now()));
        audit.record(job, "speech.cancel", Map.of("mode", job.getMode().wire()));
        releaseOnTerminal(job);
        return repository.findByIdSystem(id).orElse(job);
    }

    /** 删除输入对象；失败仅记录，由后续 GC 兜底。 */
    public void deleteInput(SpeechJob job) {
        if (job.getInputBucket() == null || job.getInputObjectKey() == null) {
            return;
        }
        try {
            minio.remove(job.getInputBucket(), job.getInputObjectKey());
        } catch (Exception ex) {
            log.warn("[SPEECH] delete input failed jobId={} key={} err={}",
                    job.getId(), job.getInputObjectKey(), ex.getMessage());
        }
    }

    /** 删除 TTS 输出对象；失败仅记录，由 GC 兜底。 */
    public void deleteOutput(SpeechJob job) {
        if (job.getOutputBucket() == null || job.getOutputObjectKey() == null) {
            return;
        }
        try {
            minio.remove(job.getOutputBucket(), job.getOutputObjectKey());
        } catch (Exception ex) {
            log.warn("[SPEECH] delete output failed jobId={} key={} err={}",
                    job.getId(), job.getOutputObjectKey(), ex.getMessage());
        }
    }

    /** 通知 worker 取消；用于 reaper 与主动取消。 */
    public void cancelWorker(SpeechJob job) {
        if (job.getWorkerJobId() == null) {
            return;
        }
        if (job.getMode() == SpeechMode.TTS) {
            ttsWorker.cancel(job.getWorkerJobId());
        } else {
            asrWorker.cancel(job.getWorkerJobId());
        }
    }

    /** 终态结算：TTS 按实际秒数结算，ASR 计入实际时长；释放 lease。 */
    public void settleOnTerminal(SpeechJob job, int actualSeconds) {
        if (job.getMode() == SpeechMode.TTS) {
            quota.settle(job.getTenantId(), job.getUserId(), job.getReservedAudioSeconds(), actualSeconds);
        } else {
            quota.settle(job.getTenantId(), job.getUserId(), 0, actualSeconds);
        }
        lease.release(job.getTenantId(), job.getUserId(), job.getId());
    }

    /** 终态失败/取消：退款预占并释放 lease。 */
    public void releaseOnTerminal(SpeechJob job) {
        if (job.getMode() == SpeechMode.TTS) {
            quota.release(job.getTenantId(), job.getUserId(), job.getReservedAudioSeconds());
        }
        lease.release(job.getTenantId(), job.getUserId(), job.getId());
    }

    /** 校验当前用户是任务本人（历史删除/清空）。 */
    private SpeechJob requireSelf(Long id) {
        SpeechJob job = repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "语音任务不存在"));
        if (!currentUserId().equals(job.getUserId())) {
            throw new BizException(ErrorCode.NOT_FOUND, "语音任务不存在");
        }
        return job;
    }

    /** 校验当前用户可访问任务。 */
    private SpeechJob requireOwned(Long id) {
        SpeechJob job = repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "语音任务不存在"));
        if (!UserContext.isPlatformAdmin() && !currentUserId().equals(job.getUserId())) {
            throw new BizException(ErrorCode.NOT_FOUND, "语音任务不存在");
        }
        return job;
    }

    /** 当前用户 ID；无网关注入时使用 0。 */
    private static String currentUserId() {
        UserContext context = UserContext.get();
        return context == null || context.getUserId() == null || context.getUserId().isBlank()
                ? "0" : context.getUserId();
    }

    /** 校验文件并返回小写扩展名。 */
    private String validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "请上传音频文件");
        }
        if (file.getSize() > maxInputBytes) {
            throw new BizException(ErrorCode.INVALID_PARAM, "音频文件不能超过 50MB");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            throw new BizException(ErrorCode.INVALID_PARAM, "音频文件缺少扩展名");
        }
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!ASR_EXTENSIONS.contains(ext)) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "仅支持 wav/mp3/m4a/flac/ogg/webm");
        }
        return ext;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** 计算文本 sha256；不保存原文。 */
    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("sha256 unavailable", ex);
        }
    }
}
