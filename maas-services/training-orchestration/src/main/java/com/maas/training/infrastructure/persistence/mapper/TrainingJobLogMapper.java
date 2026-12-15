/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.training.infrastructure.persistence.po.TrainingJobLogPO;
import org.apache.ibatis.annotations.Mapper;

/** 训练作业日志 Mapper。分层：infrastructure。 */
@Mapper
public interface TrainingJobLogMapper extends BaseMapper<TrainingJobLogPO> {
}
