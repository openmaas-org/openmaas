/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.adapter.web;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.speech.adapter.web.dto.SpeechDetectResponse;
import com.maas.speech.adapter.web.dto.SpeechJobResponse;
import com.maas.speech.app.service.SpeechJobService;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;

/** 语音应用公开 API（App Plane）。 */
@RestController
@RequestMapping("/api/v1/speech")
public class SpeechJobController {

    private final SpeechJobService service;

    public SpeechJobController(SpeechJobService service) {
        this.service = service;
    }

    /** 提交 ASR 文件任务。 */
    @PostMapping(value = "/asr/jobs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<SpeechJobResponse> submitAsr(
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String idempotencyKey,
            @RequestParam(required = false) String source) {
        return Result.ok(SpeechJobWebAssembler.toResponse(
                service.submitAsr(file, language, idempotencyKey, source)));
    }

    /** 仅探测上传音频的语言，不创建转写任务。 */
    @PostMapping(value = "/asr/detect", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<SpeechDetectResponse> detectAsrLanguage(
            @RequestPart("file") MultipartFile file) {
        return Result.ok(service.detectAsrLanguage(file));
    }

    /** 提交 TTS 文本任务。 */
    @PostMapping("/tts/jobs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<SpeechJobResponse> submitTts(@RequestBody TtsSubmitRequest request) {
        return Result.ok(SpeechJobWebAssembler.toResponse(service.submitTts(
                request.text(), request.voiceId(), request.speed(), request.idempotencyKey(),
                request.source())));
    }

    /** 查询任务。 */
    @GetMapping("/jobs/{id}")
    public Result<SpeechJobResponse> get(@PathVariable Long id) {
        var job = service.view(id);
        return Result.ok(SpeechJobWebAssembler.toResponse(job, service.historyText(job)));
    }

    /** 查询当前用户语音中心历史。 */
    @GetMapping("/jobs")
    public Result<PageResult<SpeechJobResponse>> history(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) String mode,
            @RequestParam(required = false) String status) {
        var result = service.history(page, size, mode, status);
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                result.records().stream().map(job -> SpeechJobWebAssembler.toResponse(
                        job, service.historyText(job))).toList()));
    }

    /** 删除单条语音历史。 */
    @DeleteMapping("/jobs/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.deleteHistory(id);
        return Result.ok();
    }

    /** 清空当前用户语音历史。 */
    @DeleteMapping("/jobs")
    public Result<Integer> clear() {
        return Result.ok(service.clearHistory());
    }

    /** 取消任务。 */
    @PostMapping("/jobs/{id}/cancel")
    public Result<SpeechJobResponse> cancel(@PathVariable Long id) {
        return Result.ok(SpeechJobWebAssembler.toResponse(service.cancel(id)));
    }

    /** TTS 提交请求；原文不落库。 */
    public record TtsSubmitRequest(@NotBlank String text, String voiceId, BigDecimal speed,
                                   String idempotencyKey, String source) {
    }
}
