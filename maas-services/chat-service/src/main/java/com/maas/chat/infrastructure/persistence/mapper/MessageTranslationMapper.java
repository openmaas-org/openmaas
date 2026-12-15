/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.chat.infrastructure.persistence.po.MessageTranslationPO;
import org.apache.ibatis.annotations.Mapper;

/** 消息译文 Mapper。 */
@Mapper
public interface MessageTranslationMapper extends BaseMapper<MessageTranslationPO> {
}
