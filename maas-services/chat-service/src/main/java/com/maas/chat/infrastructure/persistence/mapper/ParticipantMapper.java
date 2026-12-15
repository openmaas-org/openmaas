/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.chat.infrastructure.persistence.po.ParticipantPO;
import org.apache.ibatis.annotations.Mapper;

/** 参与者 Mapper。 */
@Mapper
public interface ParticipantMapper extends BaseMapper<ParticipantPO> {
}
