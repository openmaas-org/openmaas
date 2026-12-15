/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.speech.app.service.SpeechJobService;
import com.maas.speech.domain.entity.SpeechJob;
import io.minio.StatObjectResponse;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.InputStream;

/** TTS 音频鉴权下载；不返回 bucket/key 或永久 URL。 */
@RestController
@RequestMapping("/api/v1/speech")
public class SpeechArtifactController {

    private final SpeechJobService service;
    private final MinioTemplate minio;

    public SpeechArtifactController(SpeechJobService service, MinioTemplate minio) {
        this.service = service;
        this.minio = minio;
    }

    /** 下载 TTS WAV；按租户/用户/过期时间校验。 */
    @GetMapping("/artifacts/{artifactId}")
    public ResponseEntity<InputStreamResource> download(@PathVariable Long artifactId) {
        SpeechJob job = service.artifact(artifactId);
        try {
            StatObjectResponse stat = minio.stat(job.getOutputBucket(), job.getOutputObjectKey());
            InputStream in = minio.getObject(job.getOutputBucket(), job.getOutputObjectKey());
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("audio/wav"))
                    .contentLength(stat.size())
                    .cacheControl(CacheControl.noStore())
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"speech-" + job.getId() + ".wav\"")
                    .header("X-Content-Type-Options", "nosniff")
                    .body(new InputStreamResource(in));
        } catch (Exception ex) {
            throw new BizException(ErrorCode.MODEL_SERVICE_ARTIFACT_EXPIRED, "语音产物不可用");
        }
    }
}
