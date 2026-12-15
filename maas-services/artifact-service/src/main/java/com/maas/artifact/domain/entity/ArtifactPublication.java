package com.maas.artifact.domain.entity;

import java.time.OffsetDateTime;

/** 制品公开发布快照。 */
public class ArtifactPublication {

    private Long id;
    private Long tenantId;
    private Long artifactId;
    private String target;
    private String status;
    private String publicCardJson;
    private String preflightJson;
    private String snapshotJson;
    private String actor;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getArtifactId() { return artifactId; }
    public void setArtifactId(Long artifactId) { this.artifactId = artifactId; }
    public String getTarget() { return target; }
    public void setTarget(String target) { this.target = target; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPublicCardJson() { return publicCardJson; }
    public void setPublicCardJson(String publicCardJson) { this.publicCardJson = publicCardJson; }
    public String getPreflightJson() { return preflightJson; }
    public void setPreflightJson(String preflightJson) { this.preflightJson = preflightJson; }
    public String getSnapshotJson() { return snapshotJson; }
    public void setSnapshotJson(String snapshotJson) { this.snapshotJson = snapshotJson; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
