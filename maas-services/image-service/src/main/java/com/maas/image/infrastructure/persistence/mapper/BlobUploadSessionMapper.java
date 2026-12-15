/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.BlobUploadSessionPO;
import org.apache.ibatis.annotations.Mapper;

/** blob 上传会话 Mapper。 */
@Mapper
public interface BlobUploadSessionMapper extends BaseMapper<BlobUploadSessionPO> {
}
