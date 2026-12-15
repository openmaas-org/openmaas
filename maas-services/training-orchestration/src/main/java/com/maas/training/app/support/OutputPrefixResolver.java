/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

import com.maas.training.domain.entity.TrainingJob;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 产物/检查点输出前缀解析（**唯一事实源**，避免调度与检查点查询路径漂移）。
 *
 * <p>规则：`{bucket}/{prefix}/tenant-{tenantId}/{outputName|slug(job.name,job.id)}[/{outputPath}]/`。</p>
 */
@Component
public class OutputPrefixResolver {

    private final String bucket;
    private final String prefix;

    public OutputPrefixResolver(@Value("${maas.storage.artifact-bucket:maas-artifacts}") String bucket,
                                @Value("${maas.storage.artifact-prefix:training}") String prefix) {
        this.bucket = bucket;
        this.prefix = prefix;
    }

    /** 对象前缀（不含 bucket/scheme）。 */
    public String objectPrefix(TrainingJob job, long tenantId) {
        String name = job.getOutputName() == null || job.getOutputName().isBlank()
                ? slug(job.getName(), job.getId()) : job.getOutputName().trim();
        String sub = job.getOutputPath() == null || job.getOutputPath().isBlank()
                ? "" : "/" + job.getOutputPath().trim().replaceAll("^/+", "");
        return prefix + "/tenant-" + tenantId + "/" + name + sub;
    }

    /** 完整产物 URI（含 scheme/bucket，末尾带 /）。 */
    public String outputUri(TrainingJob job, long tenantId) {
        return "s3://" + bucket + "/" + objectPrefix(job, tenantId) + "/";
    }

    /** 语义化 slug：任务名（空格转 `-`，保留中文），空则 `job-<id>`。 */
    public static String slug(String name, Long id) {
        if (name == null || name.isBlank()) {
            return "job-" + id;
        }
        return name.trim().replaceAll("\\s+", "-");
    }
}
