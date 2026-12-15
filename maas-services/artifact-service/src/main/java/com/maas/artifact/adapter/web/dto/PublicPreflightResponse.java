package com.maas.artifact.adapter.web.dto;

import java.util.List;

/** 公开预检结果。 */
public record PublicPreflightResponse(boolean ready, int failCount, int warnCount,
                                      List<PublicPreflightCheckResponse> checks) {
}
