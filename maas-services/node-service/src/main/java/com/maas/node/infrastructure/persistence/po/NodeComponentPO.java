/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;

import java.time.OffsetDateTime;

/** 组件实例持久化对象（node_component）。 */
@TableName("node_component")
public class NodeComponentPO {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long tenantId;
    private String componentId;
    private String nodeId;
    private String role;
    private String name;
    private String status;
    private String image;
    private String tag;
    private String prevImage;
    private String prevTag;
    private String volumesJson;
    private String restartPolicy;
    private String imageDigest;
    private String imagePlatform;
    private java.time.OffsetDateTime lastStartedAt;
    private java.time.OffsetDateTime archivedAt;
    private String health;
    private Integer replicas;
    private String portsJson;
    private String resourcesJson;
    private String envJson;
    private String containerId;
    private String logLevel;
    private String errorMessage;
    private OffsetDateTime deployedAt;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;

    @TableLogic
    private Integer deleted;
    @Version
    private Integer version;
    private Boolean privileged;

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
    public String getHealth() { return health; }
    public void setHealth(String health) { this.health = health; }
    public Integer getReplicas() { return replicas; }
    public void setReplicas(Integer replicas) { this.replicas = replicas; }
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
    public Integer getDeleted() { return deleted; }
    public void setDeleted(Integer deleted) { this.deleted = deleted; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public Boolean getPrivileged() { return privileged; }
    public void setPrivileged(Boolean privileged) { this.privileged = privileged; }
}
