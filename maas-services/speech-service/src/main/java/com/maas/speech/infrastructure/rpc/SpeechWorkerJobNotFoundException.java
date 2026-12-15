/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.infrastructure.rpc;

/** worker 已不持有该任务（重启/过期），控制面应立即失败而不是反复轮询。 */
public class SpeechWorkerJobNotFoundException extends RuntimeException {

    public SpeechWorkerJobNotFoundException(String message) {
        super(message);
    }
}
