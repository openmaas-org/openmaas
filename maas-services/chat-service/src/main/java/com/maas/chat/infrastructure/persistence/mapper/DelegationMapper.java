/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.chat.infrastructure.persistence.po.DelegationPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

/** 真人会话 AI 托管 Mapper。 */
@Mapper
public interface DelegationMapper extends BaseMapper<DelegationPO> {

    /** 领取一次代答轮次。 */
    @Update("""
            UPDATE chat_delegation
            SET used_turns = used_turns + 1,
                updated_at = now(),
                version = version + 1
            WHERE id = #{id}
              AND status = 'ACTIVE'
              AND expires_at > #{now}
              AND used_turns < max_turns
            """)
    int claimTurn(@Param("id") Long id, @Param("now") OffsetDateTime now);

    /** 查询到期但未结算的托管。 */
    @Select("""
            SELECT * FROM chat_delegation
            WHERE status = 'ACTIVE' AND expires_at <= now()
            ORDER BY expires_at ASC
            LIMIT 50
            """)
    List<DelegationPO> findExpired();
}
