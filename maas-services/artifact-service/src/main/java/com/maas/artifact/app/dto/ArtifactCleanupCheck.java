package com.maas.artifact.app.dto;

import java.util.List;

/** 制品清理前置检查。 */
public record ArtifactCleanupCheck(boolean eligible, long sizeBytes, String target,
                                   List<String> blockers) {
}
