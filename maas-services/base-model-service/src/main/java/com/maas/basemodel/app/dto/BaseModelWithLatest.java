/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.dto;

import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.entity.ModelPullTask;

/**
 * 基模 + 最近拉取任务组合视图（app 层）。
 *
 * @param model      基模
 * @param latestTask 最近一次拉取任务，可空
 */
public record BaseModelWithLatest(BaseModel model, ModelPullTask latestTask) {
}
