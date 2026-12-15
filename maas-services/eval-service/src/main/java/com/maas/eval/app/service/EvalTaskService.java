/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.eval.app.dto.EvalTaskCreateCmd;
import com.maas.eval.domain.entity.EvalTask;
import com.maas.eval.domain.repository.EvalSetRepository;
import com.maas.eval.domain.repository.EvalTaskRepository;
import com.maas.eval.domain.vo.EvalStatus;
import com.maas.eval.domain.vo.EvalType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 评测任务写/读服务。 */
@Service
public class EvalTaskService {

    private final EvalTaskRepository taskRepository;
    private final EvalSetRepository evalSetRepository;
    private final EvalTaskExecutor executor;
    private final ObjectMapper objectMapper;
    private final double defaultThreshold;
    private final String defaultMethod;

    public EvalTaskService(EvalTaskRepository taskRepository, EvalSetRepository evalSetRepository,
                           EvalTaskExecutor executor, ObjectMapper objectMapper,
                           @Value("${maas.eval.default-threshold:0.8}") double defaultThreshold,
                           @Value("${maas.eval.default-method:exact}") String defaultMethod) {
        this.taskRepository = taskRepository;
        this.evalSetRepository = evalSetRepository;
        this.executor = executor;
        this.objectMapper = objectMapper;
        this.defaultThreshold = defaultThreshold;
        this.defaultMethod = defaultMethod;
    }

    /**
     * 创建评测任务（pending）并异步执行。
     *
     * @param cmd 命令
     * @return 新建任务
     * @throws BizException 金标集不存在 40400；缺推理实例 40000
     */
    @Transactional
    public EvalTask create(EvalTaskCreateCmd cmd) {
        evalSetRepository.findById(cmd.evalSetId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "金标集不存在"));
        if (cmd.inferenceInstanceId() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "必须指定 inferenceInstanceId（在线评测 endpoint）");
        }
        EvalTask task = new EvalTask();
        task.setName(cmd.name());
        task.setArtifactId(cmd.artifactId());
        task.setInferenceInstanceId(cmd.inferenceInstanceId());
        task.setEvalSetId(cmd.evalSetId());
        task.setEvalType(cmd.evalType() == null ? EvalType.AUTO : cmd.evalType());
        task.setMetricsConfigJson(configJson(cmd.method(), cmd.threshold()));
        task.setStatus(EvalStatus.PENDING);
        EvalTask saved = taskRepository.save(task);
        executor.run(saved.getId());
        return saved;
    }

    /** 分页查询。 */
    public PageResult<EvalTask> page(String keyword, EvalStatus status, long page, long size) {
        return taskRepository.page(keyword, status, page, size);
    }

    /** 详情。 */
    public EvalTask detail(Long id) {
        return taskRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "评测任务不存在"));
    }

    private String configJson(String method, Double threshold) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("method", method == null || method.isBlank() ? defaultMethod : method);
        node.put("threshold", threshold == null ? defaultThreshold : threshold);
        return node.toString();
    }
}
