/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.image.domain.repository.BlobUploadSessionRepository;
import com.maas.image.domain.vo.BlobUploadSession;
import com.maas.image.infrastructure.persistence.mapper.BlobUploadSessionMapper;
import com.maas.image.infrastructure.persistence.po.BlobUploadSessionPO;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** blob 上传会话仓储实现。 */
@Repository
public class BlobUploadSessionRepositoryImpl implements BlobUploadSessionRepository {

    private final BlobUploadSessionMapper mapper;

    public BlobUploadSessionRepositoryImpl(BlobUploadSessionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<BlobUploadSession> find(String registry, String repository, String digest) {
        BlobUploadSessionPO po = mapper.selectOne(new QueryWrapper<BlobUploadSessionPO>()
                .eq("registry", registry).eq("repository", repository).eq("digest", digest).last("limit 1"));
        return Optional.ofNullable(po).map(p -> new BlobUploadSession(p.getRegistry(), p.getRepository(),
                p.getDigest(), p.getLocation(), p.getOffsetBytes() == null ? 0 : p.getOffsetBytes(),
                p.getUpdatedAt()));
    }

    @Override
    public void upsert(String registry, String repository, String digest, String location, long offset) {
        BlobUploadSessionPO existing = mapper.selectOne(new QueryWrapper<BlobUploadSessionPO>()
                .eq("registry", registry).eq("repository", repository).eq("digest", digest).last("limit 1"));
        if (existing == null) {
            BlobUploadSessionPO po = new BlobUploadSessionPO();
            po.setTenantId(0L);
            po.setRegistry(registry);
            po.setRepository(repository);
            po.setDigest(digest);
            po.setLocation(location);
            po.setOffsetBytes(offset);
            po.setUpdatedAt(OffsetDateTime.now());
            mapper.insert(po);
        } else {
            existing.setLocation(location);
            existing.setOffsetBytes(offset);
            existing.setUpdatedAt(OffsetDateTime.now());
            mapper.updateById(existing);
        }
    }

    @Override
    public void delete(String registry, String repository, String digest) {
        mapper.delete(new QueryWrapper<BlobUploadSessionPO>()
                .eq("registry", registry).eq("repository", repository).eq("digest", digest));
    }

    @Override
    public int deleteOlderThan(OffsetDateTime before) {
        return mapper.delete(new QueryWrapper<BlobUploadSessionPO>().lt("updated_at", before));
    }
}
