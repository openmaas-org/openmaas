/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.entity.ImageGenTaskSnapshot;
import com.maas.serving.domain.repository.ImageGenTaskSnapshotRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 图像生成过程快照查询服务。
 *
 * <p>分层：app/service。先校验任务租户可见性，再读取快照。</p>
 */
@Service
public class ImageGenSnapshotService {

    private final ImageGenTaskService taskService;
    private final ImageGenTaskSnapshotRepository snapshotRepository;

    public ImageGenSnapshotService(ImageGenTaskService taskService,
                                   ImageGenTaskSnapshotRepository snapshotRepository) {
        this.taskService = taskService;
        this.snapshotRepository = snapshotRepository;
    }

    /** 查询任务快照。 */
    public List<ImageGenTaskSnapshot> list(Long taskId) {
        taskService.get(taskId);
        return snapshotRepository.findByTaskId(taskId);
    }

    /** 查询任务内指定快照。 */
    public ImageGenTaskSnapshot get(Long taskId, Long snapshotId) {
        ImageGenTask task = taskService.get(taskId);
        return snapshotRepository.findById(task.getId(), snapshotId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "过程快照不存在"));
    }
}
