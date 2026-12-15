/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 上游镜像签名校验（可选策略：off/warn/block）。
 *
 * <p>默认 off；配置 `maas.image.verify.cosign-path` 后启用 cosign 校验。</p>
 */
@Component
public class SignatureVerifier {

    private static final Logger log = LoggerFactory.getLogger(SignatureVerifier.class);

    private final String mode;
    private final String cosignPath;

    public SignatureVerifier(@Value("${maas.image.verify.mode:off}") String mode,
                             @Value("${maas.image.verify.cosign-path:}") String cosignPath) {
        this.mode = mode == null ? "off" : mode.toLowerCase();
        this.cosignPath = cosignPath;
    }

    /**
     * 校验上游镜像签名。
     *
     * @param sourceRef 上游引用
     */
    public void verifySource(String sourceRef) {
        if ("off".equals(mode)) {
            return;
        }
        if (cosignPath == null || cosignPath.isBlank()) {
            log.warn("[IMAGE VERIFY] mode={} but cosign-path 未配置，跳过: {}", mode, sourceRef);
            return;
        }
        boolean ok = runCosign(sourceRef);
        if (!ok) {
            if ("block".equals(mode)) {
                throw new BizException(ErrorCode.INVALID_PARAM, "镜像签名校验失败（阻断）: " + sourceRef);
            }
            log.warn("[IMAGE VERIFY] 签名校验失败（告警）: {}", sourceRef);
        }
    }

    private boolean runCosign(String sourceRef) {
        try {
            Process proc = new ProcessBuilder(cosignPath, "verify", sourceRef)
                    .redirectErrorStream(true).start();
            boolean finished = proc.waitFor(120, java.util.concurrent.TimeUnit.SECONDS);
            return finished && proc.exitValue() == 0;
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE VERIFY] cosign 执行失败: {}", ex.getMessage());
            return false;
        }
    }
}
