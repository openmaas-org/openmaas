/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.port;

import com.maas.training.domain.entity.TrainingJob;

/** 训练任务生命周期操作端口（operator 入口，ADR-0009 P6）。分层：app/port。 */
public interface JobLifecyclePort {

    /** 暂停（RUNNING→PAUSED）。 */
    TrainingJob pause(Long id);

    /** 取消（非终态→CANCELLED）。 */
    TrainingJob cancel(Long id);

    /** 续跑（PAUSED→QUEUED）。 */
    TrainingJob resume(Long id);

    /** 重试（FAILED→QUEUED）。 */
    TrainingJob retry(Long id);

    /** 放弃（FAILED→ABANDONED）。 */
    TrainingJob abandon(Long id);

    /** 复活（ABANDONED→QUEUED）。 */
    TrainingJob revive(Long id);
}
