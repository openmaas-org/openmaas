/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.image.domain.vo.BlobUploadSession;
import java.time.OffsetDateTime;
import java.util.Optional;

/** blob 上传会话仓储（跨节点共享）。 */
public interface BlobUploadSessionRepository {

    /** 查询会话。 */
    Optional<BlobUploadSession> find(String registry, String repository, String digest);

    /** 新建/更新会话。 */
    void upsert(String registry, String repository, String digest, String location, long offset);

    /** 删除会话。 */
    void delete(String registry, String repository, String digest);

    /** 清理早于阈值的会话（TTL）。 */
    int deleteOlderThan(OffsetDateTime before);
}
