/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.image.domain.repository.ImagePullLogRepository;
import com.maas.image.domain.vo.ImagePullLog;
import com.maas.image.infrastructure.persistence.mapper.ImagePullLogMapper;
import com.maas.image.infrastructure.persistence.po.ImagePullLogPO;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Repository;

/** 基础镜像拉取日志仓储实现。 */
@Repository
public class ImagePullLogRepositoryImpl implements ImagePullLogRepository {

    private final ImagePullLogMapper mapper;

    public ImagePullLogRepositoryImpl(ImagePullLogMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void append(Long baseImageId, Long taskId, int attempt, String level, String message, String source) {
        ImagePullLogPO po = new ImagePullLogPO();
        po.setTenantId(0L);
        po.setBaseImageId(baseImageId);
        po.setTaskId(taskId);
        po.setAttempt(attempt);
        po.setLevel(level == null ? "INFO" : level);
        po.setMessage(message);
        po.setSource(source);
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
    }

    @Override
    public List<ImagePullLog> list(Long baseImageId, Long afterId, int limit) {
        QueryWrapper<ImagePullLogPO> q = new QueryWrapper<>();
        q.eq("base_image_id", baseImageId);
        if (afterId != null && afterId > 0) {
            q.gt("id", afterId);
        }
        q.orderByAsc("id").last("limit " + Math.max(1, Math.min(limit, 1000)));
        return mapper.selectList(q).stream().map(this::toView).toList();
    }

    @Override
    public int deleteByBaseImage(Long baseImageId) {
        return mapper.delete(new QueryWrapper<ImagePullLogPO>().eq("base_image_id", baseImageId));
    }

    @Override
    public int deleteOlderThan(OffsetDateTime before) {
        return mapper.deleteOlderThan(before);
    }

    @Override
    public int trimToCap(Long baseImageId, int cap) {
        return mapper.trimToCap(baseImageId, cap);
    }

    private ImagePullLog toView(ImagePullLogPO po) {
        return new ImagePullLog(po.getId(), po.getBaseImageId(), po.getTaskId(),
                po.getAttempt() == null ? 0 : po.getAttempt(), po.getLevel(), po.getMessage(), po.getSource(),
                po.getCreatedAt());
    }
}
