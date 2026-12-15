package com.maas.artifact.adapter.web.dto;

import java.util.List;

/** 制品治理摘要。 */
public record ArtifactGovernanceResponse(
        boolean evaluationPresent, boolean modelCardComplete,
        boolean releaseReady, List<String> blockers) {
}
