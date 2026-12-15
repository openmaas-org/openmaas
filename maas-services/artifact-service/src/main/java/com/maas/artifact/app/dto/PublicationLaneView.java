package com.maas.artifact.app.dto;

import java.util.List;

/** 公开发布通道判定结果。 */
public record PublicationLaneView(String lane, boolean eligible, List<String> reasons,
                                  List<String> warnings, String baseModel, String baseModelLicense,
                                  String baseLicenseType, boolean commercialUse,
                                  String method, String precision, String taskType,
                                  List<String> lineage, List<String> tags,
                                  boolean calibrationPublic, String calibrationSummary) {
}
