/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.entity;

import java.time.OffsetDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 节点上的运行时组件实例。
 *
 * <p>分层：domain。状态机：pending→deploying→running→stopping→stopped；failed/upgrading/uninstalling。</p>
 */
public class NodeComponent {
    /** 是否特权容器（仅 buildkit；受控）。 */
    private Boolean privileged;


    /** 状态：未知（节点离线）。 */
    public static final String STATUS_UNKNOWN = "unknown";
    /** 状态：已移除（节点移除）。 */
    public static final String STATUS_REMOVED = "removed";

    /** 主键。 */
    private Long id;
    /** 租户 ID。 */
    private Long tenantId;
    /** 组件业务标识。 */
    private String componentId;
    /** 所属节点业务标识。 */
    private String nodeId;
    /** 组件类型（wire）。 */
    private String role;
    /** 实例名。 */
    private String name;
    /** 状态。 */
    private String status;
    /** 镜像名。 */
    private String image;
    /** 镜像标签。 */
    private String tag;

    /** 上一版本镜像（回滚用）。 */
    private String prevImage;

    /** 上一版本标签（回滚用）。 */
    private String prevTag;

    private String volumesJson;
    private String restartPolicy;
    private String imageDigest;
    private String imagePlatform;
    private java.time.OffsetDateTime lastStartedAt;
    private java.time.OffsetDateTime archivedAt;
    private String health;
    /** 副本数。 */
    private int replicas;
    /** 端口 JSON。 */
    private String portsJson;
    /** 资源 JSON。 */
    private String resourcesJson;
    /** 环境变量 JSON。 */
    private String envJson;
    /** 容器 ID。 */
    private String containerId;
    /** 日志级别。 */
    private String logLevel;
    /** 错误信息。 */
    private String errorMessage;
    /** 部署时间。 */
    private OffsetDateTime deployedAt;
    /** 创建时间。 */
    private OffsetDateTime createdAt;
    /** 更新时间。 */
    private OffsetDateTime updatedAt;
    /** 乐观锁版本。 */
    private Integer version;


    /** 是否为一次性作业容器（命名/重启策略判定，兼容历史 job 记录）。 */
    public boolean isJob() {
        String n = name == null ? "" : name.toLowerCase();
        return "no".equalsIgnoreCase(restartPolicy) || n.contains("job-") || n.startsWith("job");
    }

    /** 作业对应的训练任务 ID；非作业或无法解析时返回 null。 */
    public String jobId() {
        if (!isJob()) {
            return null;
        }
        Matcher matcher = Pattern.compile("(\\d{10,})").matcher(
                (name == null ? "" : name) + " " + (componentId == null ? "" : componentId));
        return matcher.find() ? matcher.group(1) : null;
    }

    /** 是否平台预置组件（不可彻底删除）。 */
    public boolean isBuiltin() {
        return componentId != null && componentId.startsWith("platform:");
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getComponentId() { return componentId; }
    public void setComponentId(String componentId) { this.componentId = componentId; }
    public String getNodeId() { return nodeId; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getImage() { return image; }
    public void setImage(String image) { this.image = image; }
    public String getTag() { return tag; }
    public void setTag(String tag) { this.tag = tag; }

    public String getPrevImage() { return prevImage; }

    public void setPrevImage(String prevImage) { this.prevImage = prevImage; }

    public String getPrevTag() { return prevTag; }

    public void setPrevTag(String prevTag) { this.prevTag = prevTag; }

    public String getVolumesJson() { return volumesJson; }
    public void setVolumesJson(String volumesJson) { this.volumesJson = volumesJson; }
    public String getRestartPolicy() { return restartPolicy; }
    public void setRestartPolicy(String restartPolicy) { this.restartPolicy = restartPolicy; }
    public String getImageDigest() { return imageDigest; }
    public void setImageDigest(String imageDigest) { this.imageDigest = imageDigest; }
    public String getImagePlatform() { return imagePlatform; }
    public void setImagePlatform(String imagePlatform) { this.imagePlatform = imagePlatform; }
    public java.time.OffsetDateTime getLastStartedAt() { return lastStartedAt; }
    public void setLastStartedAt(java.time.OffsetDateTime lastStartedAt) { this.lastStartedAt = lastStartedAt; }
    public java.time.OffsetDateTime getArchivedAt() { return archivedAt; }
    public void setArchivedAt(java.time.OffsetDateTime archivedAt) { this.archivedAt = archivedAt; }
    public boolean isArchived() { return archivedAt != null; }
    public String getHealth() { return health; }
    public void setHealth(String health) { this.health = health; }
    public int getReplicas() { return replicas; }
    public void setReplicas(int replicas) { this.replicas = replicas; }
    public String getPortsJson() { return portsJson; }
    public void setPortsJson(String portsJson) { this.portsJson = portsJson; }
    public String getResourcesJson() { return resourcesJson; }
    public void setResourcesJson(String resourcesJson) { this.resourcesJson = resourcesJson; }
    public String getEnvJson() { return envJson; }
    public void setEnvJson(String envJson) { this.envJson = envJson; }
    public String getContainerId() { return containerId; }
    public void setContainerId(String containerId) { this.containerId = containerId; }
    public String getLogLevel() { return logLevel; }
    public void setLogLevel(String logLevel) { this.logLevel = logLevel; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public OffsetDateTime getDeployedAt() { return deployedAt; }
    public void setDeployedAt(OffsetDateTime deployedAt) { this.deployedAt = deployedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }

    public Boolean getPrivileged() { return privileged; }
    public void setPrivileged(Boolean privileged) { this.privileged = privileged; }
}
