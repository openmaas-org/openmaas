/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.serving.infrastructure.persistence.po.InferenceEndpointLogPO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;

/**
 * 推理端点日志 Mapper。
 *
 * <p>分层：infrastructure。保留策略由时间与每端点行数双重约束。</p>
 */
@Mapper
public interface InferenceEndpointLogMapper extends BaseMapper<InferenceEndpointLogPO> {

    /**
     * 删除早于截止时间的日志。
     *
     * @param cutoff 截止时间
     * @return 删除行数
     */
    @Delete("DELETE FROM inference_endpoint_log WHERE ts < #{cutoff}")
    int deleteOlderThan(@Param("cutoff") OffsetDateTime cutoff);

    /**
     * 删除每端点超出上限的旧日志。
     *
     * @param maxRows 每端点最大保留行数
     * @return 删除行数
     */
    @Delete("""
            DELETE FROM inference_endpoint_log l
            USING (
                SELECT id FROM (
                    SELECT id, row_number() OVER (PARTITION BY endpoint_id ORDER BY id DESC) AS rn
                    FROM inference_endpoint_log
                ) ranked WHERE ranked.rn > #{maxRows}
            ) stale
            WHERE l.id = stale.id
            """)
    int deleteBeyondPerEndpoint(@Param("maxRows") int maxRows);
}
