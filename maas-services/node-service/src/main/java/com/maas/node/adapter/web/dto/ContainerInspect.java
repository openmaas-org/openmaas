package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 容器实例检视。
 *
 * @param status        容器状态
 * @param containerId   容器 ID
 * @param imageDigest   镜像 digest
 * @param imagePlatform 镜像平台
 * @param startedAt     启动时间
 * @param restartPolicy 重启策略
 * @param health        健康状态
 */
@Schema(description = "容器实例检视")
public record ContainerInspect(String status, String containerId, String imageDigest, String imagePlatform,
                               OffsetDateTime startedAt, String restartPolicy, String health) {
}
