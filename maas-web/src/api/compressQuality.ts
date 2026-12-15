/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'

/** 门禁检查项。 */
export interface QualityGateItem {
  code: string
  legacy_code?: string
  category: string
  check_kind: string
  title: string
  status: string
  required: boolean
  owner_role?: string
  due_at?: string
  conditions?: string[]
  profile_ref?: string
  evidence?: Array<{ type: string; summary?: string; uri?: string; checksum?: string }>
}

/** 金标指标。 */
export interface QualityMetric {
  benchmark_key: string
  n?: number
  required_n?: number
  baseline?: number
  candidate?: number
  diff?: number
  ci_low?: number
  ci_high?: number
  p01?: number
  p10?: number
  p_d?: number
  margin?: number
  verdict?: string
  reason?: string
}

/** 金标报告 payload。 */
export interface GoldenPayload {
  artifact_id?: string
  artifact_name?: string
  quantization?: string
  calibration?: string
  profile_ref?: string
  metrics: QualityMetric[]
  conclusion?: string
  next_options?: string[]
}

/** Judge 行。 */
export interface JudgeRow {
  name: string
  accuracy?: number | string
  fail_recall?: string
  false_pass?: number
  false_fail?: number
  accepted?: boolean
  reason?: string
}

/** Judge 报告 payload。 */
export interface JudgePayload {
  profile_ref?: string
  total?: number
  valid?: number
  skip?: number
  p_d?: number
  mcnemar_n?: number
  margin?: number
  judges?: JudgeRow[]
  threshold_scan?: Record<string, unknown>
  conclusion?: string
}

/** 质量报告快照。 */
export interface QualityReport<T = unknown> {
  id: string
  scopeType: string
  scopeId?: string
  reportType: string
  profileRef?: string
  status?: string
  schemaVersion: string
  sourceUri?: string
  checksum: string
  evalSetId?: string
  datasetChecksum?: string
  goldenReleaseVersion?: string
  calibrationDatasetId?: string
  calibrationChecksum?: string
  legacyUnlinked?: boolean
  payload: T
  importedBy?: string
  importedAt?: string
}

/** 总览响应。 */
export interface QualityOverview {
  profileRef?: string
  gate?: QualityReport<{ gate_items: QualityGateItem[]; profile_ref?: string }>
  judge?: QualityReport<JudgePayload>
  golden: QualityReport<GoldenPayload>[]
}

/** 查询质量总览。 */
export async function getCompressQualityOverview(profile?: string): Promise<QualityOverview> {
  return api.get<QualityOverview>('/compress-quality/overview', { params: { profile } })
}

/** 查询质量报告列表。 */
export async function listCompressQualityReports(params: {
  scopeType?: string
  scopeId?: string | number
  reportType?: string
  profile?: string
  limit?: number
} = {}): Promise<QualityReport[]> {
  return api.get<QualityReport[]>('/compress-quality/reports', { params })
}

/** 查询质量报告详情。 */
export async function getCompressQualityReport(id: string): Promise<QualityReport> {
  return api.get<QualityReport>(`/compress-quality/reports/${id}`)
}
