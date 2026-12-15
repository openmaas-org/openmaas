/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.image.domain.vo.ImagePullLog;
import java.time.OffsetDateTime;
import java.util.List;

/** 基础镜像拉取日志仓储。 */
public interface ImagePullLogRepository {

    /** 追加一条日志。 */
    void append(Long baseImageId, Long taskId, int attempt, String level, String message, String source);

    /** 按基础镜像增量查询（afterId 之后，升序）。 */
    List<ImagePullLog> list(Long baseImageId, Long afterId, int limit);

    /** 删除某基础镜像的全部日志。 */
    int deleteByBaseImage(Long baseImageId);

    /** 删除早于指定时间的日志（TTL 清理）。 */
    int deleteOlderThan(OffsetDateTime before);

    /** 仅保留最近 cap 条（防止日志无限增长）。 */
    int trimToCap(Long baseImageId, int cap);
}
