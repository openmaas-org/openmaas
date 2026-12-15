package com.maas.artifact.domain.entity;

import java.time.OffsetDateTime;

/** 公开卡版本快照。 */
public class ArtifactPublicCardVersion {

    private Long id;
    private Long tenantId;
    private Long artifactId;
    private Integer versionNo;
    private String publicCardJson;
    private String status;
    private String actor;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getArtifactId() { return artifactId; }
    public void setArtifactId(Long artifactId) { this.artifactId = artifactId; }
    public Integer getVersionNo() { return versionNo; }
    public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
    public String getPublicCardJson() { return publicCardJson; }
    public void setPublicCardJson(String publicCardJson) { this.publicCardJson = publicCardJson; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
