/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.entity;

import java.time.OffsetDateTime;

/**
 * 计算节点实体（由 maas-node-agent 注册）。
 *
 * <p>分层：domain，零框架依赖。</p>
 */
public class Node {

    /** 状态：在线。 */
    public static final String STATUS_ONLINE = "online";
    /** 状态：离线。 */
    public static final String STATUS_OFFLINE = "offline";
    /** 状态：已禁用。 */
    public static final String STATUS_DISABLED = "disabled";
    /** 状态：移除中（排空组件）。 */
    public static final String STATUS_DECOMMISSIONING = "decommissioning";
    /** 状态：已移除（墓碑，阻止同 ID 复活）。 */
    public static final String STATUS_DECOMMISSIONED = "decommissioned";

    /** 主键。 */
    private Long id;
    /** 租户 ID（基础设施节点默认 0）。 */
    private Long tenantId;
    /** 节点业务标识。 */
    private String nodeId;
    /** 主机名。 */
    private String hostname;
    /** IP 地址。 */
    private String ipAddress;
    /** 状态：online/offline/disabled。 */
    private String status;
    /** node-agent 版本。 */
    private String agentVersion;
    /** node-agent 镜像引用（host:port/repo:tag）。 */
    private String agentImage;
    /** node-agent 镜像摘要。 */
    private String agentDigest;
    /** node-agent 版本更新时间。 */
    private OffsetDateTime agentUpdatedAt;
    /** GPU 厂商：nvidia/amd/ascend。 */
    private String vendor;
    /** 环境快照 JSON。 */
    private String envJson;
    /** 硬件能力快照 JSON（对齐 hardware-capability schema v1）。 */
    private String capabilityJson;
    /** 组件实例数。 */
    private int componentCount;
    /** GPU 卡数。 */
    private int gpuCount;
    /** 是否禁用。 */
    private boolean disabled;
    /** 节点 token 散列。 */
    private String tokenHash;
    /** 最后心跳时间。 */
    private OffsetDateTime lastHeartbeatAt;
    /** 首次注册时间。 */
    private OffsetDateTime registeredAt;
    /** 创建时间。 */
    private OffsetDateTime createdAt;
    /** 更新时间。 */
    private OffsetDateTime updatedAt;
    /** 乐观锁版本。 */
    private Integer version;

    /** 是否在线。 */
    public boolean isOnline() {
        return STATUS_ONLINE.equals(status);
    }

    /** 更新环境快照与厂商/卡数（注册或心跳时）。 */
    public void applyEnv(String hostname, String ipAddress, String agentVersion, String vendor,
                         String envJson, int gpuCount) {
        this.hostname = hostname;
        this.ipAddress = ipAddress;
        this.agentVersion = agentVersion;
        this.vendor = vendor;
        this.envJson = envJson;
        this.gpuCount = gpuCount;
    }

    /** 标记在线并刷新心跳。 */
    public void touch(int componentCount, OffsetDateTime at) {
        this.status = STATUS_ONLINE;
        this.componentCount = componentCount;
        this.lastHeartbeatAt = at;
    }

    /** 是否被阻止接入（禁用/移除中/已移除）。 */
    public boolean isBlocked() {
        return disabled || STATUS_DISABLED.equals(status)
                || STATUS_DECOMMISSIONING.equals(status) || STATUS_DECOMMISSIONED.equals(status);
    }

    /** 禁用。 */
    public void disable() {
        this.disabled = true;
        this.status = STATUS_DISABLED;
    }

    /** 启用（回到 offline，等待心跳）。 */
    public void enable() {
        this.disabled = false;
        this.status = STATUS_OFFLINE;
    }

    /** 进入移除中。 */
    public void beginDecommission() {
        this.status = STATUS_DECOMMISSIONING;
    }

    /** 完成移除（墓碑）。 */
    public void completeDecommission() {
        this.status = STATUS_DECOMMISSIONED;
        this.disabled = true;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public void setTenantId(Long tenantId) {
        this.tenantId = tenantId;
    }

    public String getNodeId() {
        return nodeId;
    }

    public void setNodeId(String nodeId) {
        this.nodeId = nodeId;
    }

    public String getHostname() {
        return hostname;
    }

    public void setHostname(String hostname) {
        this.hostname = hostname;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public void setIpAddress(String ipAddress) {
        this.ipAddress = ipAddress;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getAgentVersion() {
        return agentVersion;
    }

    public void setAgentVersion(String agentVersion) {
        this.agentVersion = agentVersion;
    }

    public String getVendor() {
        return vendor;
    }

    public void setVendor(String vendor) {
        this.vendor = vendor;
    }

    public String getEnvJson() {
        return envJson;
    }

    public void setEnvJson(String envJson) {
        this.envJson = envJson;
    }

    public String getCapabilityJson() {
        return capabilityJson;
    }

    public void setCapabilityJson(String capabilityJson) {
        this.capabilityJson = capabilityJson;
    }

    public int getComponentCount() {
        return componentCount;
    }

    public void setComponentCount(int componentCount) {
        this.componentCount = componentCount;
    }

    public int getGpuCount() {
        return gpuCount;
    }

    public void setGpuCount(int gpuCount) {
        this.gpuCount = gpuCount;
    }

    public boolean isDisabled() {
        return disabled;
    }

    public void setDisabled(boolean disabled) {
        this.disabled = disabled;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    public OffsetDateTime getLastHeartbeatAt() {
        return lastHeartbeatAt;
    }

    public void setLastHeartbeatAt(OffsetDateTime lastHeartbeatAt) {
        this.lastHeartbeatAt = lastHeartbeatAt;
    }

    public OffsetDateTime getRegisteredAt() {
        return registeredAt;
    }

    public void setRegisteredAt(OffsetDateTime registeredAt) {
        this.registeredAt = registeredAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getAgentImage() { return agentImage; }
    public void setAgentImage(String agentImage) { this.agentImage = agentImage; }
    public String getAgentDigest() { return agentDigest; }
    public void setAgentDigest(String agentDigest) { this.agentDigest = agentDigest; }
    public OffsetDateTime getAgentUpdatedAt() { return agentUpdatedAt; }
    public void setAgentUpdatedAt(OffsetDateTime agentUpdatedAt) { this.agentUpdatedAt = agentUpdatedAt; }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }
}
