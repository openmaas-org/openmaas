/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.common.mybatis.SearchText;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.training.domain.vo.TrainingJobLogView;
import com.maas.common.core.tenant.TenantContext;
import com.maas.training.infrastructure.persistence.mapper.TrainingJobLogMapper;
import com.maas.training.infrastructure.persistence.po.TrainingJobLogPO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 训练作业日志持久化（P3 增强）：终态/服务重启后仍可查看。
 *
 * <p>分层：app/service。</p>
 */
@Service
public class TrainingJobLogService {

    private static final int MAX_MESSAGE = 2000;

    private final TrainingJobLogMapper mapper;

    public TrainingJobLogService(TrainingJobLogMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 追加一条日志。
     *
     * @param jobId   任务 ID
     * @param level   级别
     * @param message 内容（超长截断）
     */
    @Transactional
    public void append(String jobId, String level, String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        TrainingJobLogPO po = new TrainingJobLogPO();
        po.setTenantId(TenantContext.getTenantId());
        po.setJobId(parseLong(jobId));
        po.setTs(OffsetDateTime.now());
        po.setLevel(level);
        po.setMessage(message.length() > MAX_MESSAGE ? message.substring(0, MAX_MESSAGE) : message);
        mapper.insert(po);
    }

    /**
     * 查询最近日志（升序返回）。
     *
     * @param jobId 任务 ID
     * @param limit 条数上限
     * @return 日志列表
     */
    public List<TrainingJobLogPO> recent(String jobId, int limit) {
        QueryWrapper<TrainingJobLogPO> q = new QueryWrapper<>();
        q.eq("job_id", parseLong(jobId)).orderByDesc("id").last("limit " + Math.max(1, Math.min(limit, 2000)));
        List<TrainingJobLogPO> list = new ArrayList<>(mapper.selectList(q));
        Collections.reverse(list);
        return list;
    }

    /**
     * 分页查询日志（时间升序）。
     *
     * @param jobId   任务 ID
     * @param page    页码
     * @param size    每页
     * @param keyword 关键字（可空）
     * @return 分页结果
     */
    public PageResult<TrainingJobLogView> pageLogs(String jobId, long page, long size, String keyword) {
        QueryWrapper<TrainingJobLogPO> q = new QueryWrapper<>();
        q.eq("job_id", parseLong(jobId))
                .apply(SearchText.contains(keyword) != null, "message ILIKE {0}", SearchText.contains(keyword))
                .orderByDesc("id");
        Page<TrainingJobLogPO> result = mapper.selectPage(new Page<>(page, size), q);
        java.util.List<TrainingJobLogView> records = new java.util.ArrayList<>(result.getRecords().stream()
                .map(po -> new TrainingJobLogView(po.getTs(), po.getLevel(), po.getMessage()))
                .toList());
        java.util.Collections.reverse(records);
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    private static Long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (Exception ex) {  // noqa: BLE001
            return -1L;
        }
    }
}
