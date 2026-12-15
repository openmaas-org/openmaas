package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 拉取任务响应。
 *
 * @param id           任务 ID
 * @param baseImageId  基础镜像 ID
 * @param batchId      批次 ID
 * @param status       状态
 * @param totalBytes   总字节
 * @param doneBytes    已复制字节
 * @param errorMessage 错误
 * @param attempts     尝试次数
 * @param maxAttempts  最大尝试
 * @param retryAfter   下次可执行
 * @param createdAt    创建时间
 * @param finishedAt   完成时间
 * @param name         镜像名称
 * @param repository   仓库
 * @param tag          标签
 * @param sourceRef    源端路径
 * @param executorId   执行实例
 * @param executorHost 执行主机
 */
@Schema(description = "拉取任务")
public record PullTaskResponse(Long id, Long baseImageId, String batchId, String status, long totalBytes,
                               long doneBytes, String errorMessage, int attempts, int maxAttempts,
                               OffsetDateTime retryAfter, OffsetDateTime createdAt, OffsetDateTime finishedAt,
                               String name, String repository, String tag, String sourceRef,
                               String executorId, String executorHost) {
}
