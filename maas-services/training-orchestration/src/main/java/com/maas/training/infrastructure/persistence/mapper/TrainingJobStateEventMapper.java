/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.training.infrastructure.persistence.po.TrainingJobStateEventPO;
import org.apache.ibatis.annotations.Mapper;

/** 训练任务状态事件 Mapper。分层：infrastructure。 */
@Mapper
public interface TrainingJobStateEventMapper extends BaseMapper<TrainingJobStateEventPO> {
}
