/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.port;

import com.maas.dataset.domain.vo.DatasetTransformAssignment;

/** 数据集派生处理指令端口（出站）。 */
public interface DatasetTransformCommandPort {

    /** 是否有在线派生处理器。 */
    boolean isTransformerOnline(long tenantId);

    /** 下发派生任务。 */
    void assignTransformTask(DatasetTransformAssignment assignment);

    /** 取消任务。 */
    void cancelTask(String taskId, String reason);
}
