/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.port;

import com.maas.serving.domain.entity.ImageGenTask;

/**
 * 图像生成任务指令端口（app → runtime adapter）。
 *
 * <p>分层：domain port。</p>
 */
public interface ImageGenCommandPort {

    /** 下发 TASK_ASSIGN。 */
    void assign(ImageGenTask task);

    /** 下发 TASK_CANCEL。 */
    void cancel(ImageGenTask task, String reason);

    /**
     * 请求指定 worker 卸载常驻模型并释放显存。
     *
     * @param nodeId worker 节点 ID
     * @param reason 释放原因
     * @return 是否已下发（worker 不在线/非当前租户时 false）
     */
    boolean unload(String nodeId, String reason);
}
