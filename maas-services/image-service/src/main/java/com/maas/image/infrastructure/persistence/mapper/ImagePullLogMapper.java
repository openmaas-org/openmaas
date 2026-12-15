/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.ImagePullLogPO;
import java.time.OffsetDateTime;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 基础镜像拉取日志 Mapper。 */
@Mapper
public interface ImagePullLogMapper extends BaseMapper<ImagePullLogPO> {

    /** 删除早于指定时间的日志。 */
    @Delete("DELETE FROM image_pull_log WHERE created_at < #{before}")
    int deleteOlderThan(@Param("before") OffsetDateTime before);

    /** 仅保留某基础镜像最近 cap 条。 */
    @Delete("DELETE FROM image_pull_log WHERE base_image_id = #{baseImageId} AND id NOT IN "
            + "(SELECT id FROM image_pull_log WHERE base_image_id = #{baseImageId} ORDER BY id DESC LIMIT #{cap})")
    int trimToCap(@Param("baseImageId") Long baseImageId, @Param("cap") int cap);
}
