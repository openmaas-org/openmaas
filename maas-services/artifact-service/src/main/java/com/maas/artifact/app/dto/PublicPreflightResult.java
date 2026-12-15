package com.maas.artifact.app.dto;

import java.util.List;

/** 公开预检结果。 */
public record PublicPreflightResult(boolean ready, int failCount, int warnCount,
                                    List<PublicPreflightCheck> checks) {
}
