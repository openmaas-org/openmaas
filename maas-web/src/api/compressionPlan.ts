/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { getTenant, getToken } from '@/utils/token'

/** 方案步骤。 */
export interface CompressionPlanStep {
  id: string
  stepKey: string
  stepType: string
  subtype?: string
  displayName?: string
  params?: Record<string, unknown>
  inputs?: Record<string, unknown>
  outputsSchema?: Record<string, unknown>
}

/** 步骤依赖边。 */
export interface CompressionPlanEdge {
  id: string
  fromStepId: string
  toStepId: string
  condition?: string
}

/** 方案执行。 */
export interface CompressionPlanRun {
  id: string
  status: string
  startedAt?: string
  finishedAt?: string
  errorMessage?: string
}

/** 步骤执行。 */
export interface CompressionStepRun {
  id: string
  stepId: string
  status: string
  attempt?: number
  progress?: number
  jobId?: string
  outputs?: Record<string, unknown>
  metrics?: Record<string, unknown>
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
}

/** 方案只读详情。 */
export interface CompressionPlanDetail {
  plan: {
    id: string
    name: string
    status: string
    templateId?: string
    profileRef?: string
    inputs?: Record<string, unknown>
    planHash?: string
    revision?: number
    layout?: {
      positions?: Record<string, { x: number; y: number }>
    }
    createdAt?: string
    updatedAt?: string
  }
  steps: CompressionPlanStep[]
  edges?: CompressionPlanEdge[]
  run?: CompressionPlanRun
  stepRuns: CompressionStepRun[]
}

/** 创建线性方案请求。 */
export interface CreateCompressionPlanBody {
  name: string
  templateId?: string
  sourceModelId?: string | number
  sourceArtifactId?: string | number
  calibrationDatasetId?: string | number
  steps: Array<{
    stepKey: string
    stepType: string
    subtype?: string
    displayName?: string
    params?: Record<string, unknown>
  }>
  edges?: Array<{
    fromStepKey: string
    toStepKey: string
    condition?: string
  }>
  revision?: number
  layout?: {
    positions?: Record<string, { x: number; y: number }>
  }
}

/** 方案列表行。 */
export interface CompressionPlanListItem {
  id: string
  name: string
  status: string
  templateId?: string
  sourceModelId?: string
  sourceArtifactId?: string
  sourceName?: string
  createdBy?: string
  createdByName?: string
  archivedAt?: string
  archivedBy?: string
  createdAt?: string
  updatedAt?: string
}

/** 分页查询方案。 */
export async function listCompressionPlans(params: {
  page: number
  size: number
  keyword?: string
  status?: string
  method?: string
  scope?: string
  sort?: string
  createdFrom?: string
  createdTo?: string
}): Promise<{ items: CompressionPlanListItem[]; total: number }> {
  const raw = await api.get<{ items?: CompressionPlanListItem[]; records?: CompressionPlanListItem[]; total: number }>(
    '/compression-plans', { params })
  return { items: raw.items || raw.records || [], total: raw.total }
}

/** 方案预检问题。 */
export interface CompressionPlanPreflightIssue {
  code: string
  message: string
  severity: 'error' | 'warning'
  stepKey?: string
  edgeKey?: string
}

/** 方案预检结果。 */
export interface CompressionPlanPreflightResult {
  valid: boolean
  issues: CompressionPlanPreflightIssue[]
}

/** 保存前预检画布定义。 */
export async function preflightCompressionPlan(
  body: CreateCompressionPlanBody
): Promise<CompressionPlanPreflightResult> {
  return api.post<CompressionPlanPreflightResult>('/compression-plans/preflight', body)
}

/** 步骤日志。 */
export interface CompressionStepLog {
  id: string
  seq?: number
  level: string
  message: string
  createdAt?: string
}

/** 日志快照。 */
export async function listCompressionStepLogs(
  planId: string,
  stepRunId: string,
  afterId = 0
): Promise<CompressionStepLog[]> {
  const result = await api.get<{ type: string; data: CompressionStepLog[] }>(
    `/compression-plans/${planId}/step-runs/${stepRunId}/logs`, { params: { afterId } })
  return result.data || []
}

/** 通过 fetch + ReadableStream 消费 SSE 日志。 */
export async function streamCompressionStepLogs(
  planId: string,
  stepRunId: string,
  afterId: number,
  onLog: (log: CompressionStepLog) => void,
  signal: AbortSignal
): Promise<void> {
  const base = (import.meta.env.VITE_API_BASE || '/api/v1').replace(/\/$/, '')
  const response = await fetch(
    `${base}/compression-plans/${planId}/step-runs/${stepRunId}/logs?stream=true&afterId=${afterId}`,
    { headers: { Authorization: `Bearer ${getToken()}`, 'X-Tenant-Id': getTenant(), Accept: 'text/event-stream' }, signal })
  if (!response.ok || !response.body) {
    throw new Error(`日志流连接失败 (${response.status})`)
  }
  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    const blocks = buffer.split('\n\n')
    buffer = blocks.pop() || ''
    for (const block of blocks) {
      const data = block.split('\n').filter((line) => line.startsWith('data:'))
        .map((line) => line.slice(5).trim()).join('\n')
      if (!data) continue
      try {
        onLog(JSON.parse(data) as CompressionStepLog)
      } catch {
        // 忽略非 JSON 注释/心跳
      }
    }
  }
}

/** 方案对比项。 */
export interface CompressionPlanCompareItem {
  id: string
  name: string
  status: string
  reference: boolean
  durationMs?: number
  stepCount?: number
  gatePassed?: boolean
  artifactId?: string
  artifactSize?: number
  metrics?: Record<string, unknown>
}

/** 方案对比结果。 */
export interface CompressionPlanCompareResult {
  comparable: boolean
  comparisonKey: string
  dimensions?: Record<string, unknown>
  reasons: string[]
  plans: CompressionPlanCompareItem[]
}

/** 对比方案。 */
export async function compareCompressionPlans(planIds: Array<string | number>): Promise<CompressionPlanCompareResult> {
  return api.post<CompressionPlanCompareResult>('/compression-plans/compare', { planIds })
}

/** 创建线性方案（draft）。 */
export async function createCompressionPlan(
  body: CreateCompressionPlanBody,
  idempotencyKey?: string
): Promise<CompressionPlanDetail> {
  return api.post<CompressionPlanDetail>('/compression-plans', body,
    idempotencyKey ? { headers: { 'Idempotency-Key': idempotencyKey } } : undefined)
}

/** 复制方案为新草稿。 */
export async function cloneCompressionPlan(
  id: string,
  body: { name?: string; sourceModelId?: string | number; sourceArtifactId?: string | number; calibrationDatasetId?: string | number } = {}
): Promise<CompressionPlanDetail> {
  return api.post<CompressionPlanDetail>(`/compression-plans/${id}/clone`, body)
}

/** 更新草稿方案。 */
export async function updateCompressionPlan(
  id: string,
  body: CreateCompressionPlanBody
): Promise<CompressionPlanDetail> {
  return api.put<CompressionPlanDetail>(`/compression-plans/${id}`, body)
}

/** 按压缩任务查询执行计划。 */
export async function getCompressionPlanByJob(jobId: string): Promise<CompressionPlanDetail> {
  return api.get<CompressionPlanDetail>(`/compression-plans/by-job/${jobId}`)
}

/** 查询方案详情。 */
export async function getCompressionPlan(id: string): Promise<CompressionPlanDetail> {
  return api.get<CompressionPlanDetail>(`/compression-plans/${id}`)
}

/** 校验方案。 */
export async function validateCompressionPlan(id: string): Promise<CompressionPlanDetail> {
  await api.post(`/compression-plans/${id}/validate`)
  return getCompressionPlan(id)
}

/** 运行方案。 */
export async function runCompressionPlan(id: string): Promise<CompressionPlanDetail> {
  return api.post<CompressionPlanDetail>(`/compression-plans/${id}/run`)
}

/** 删除草稿方案。 */
export async function deleteCompressionPlan(id: string): Promise<void> {
  await api.delete(`/compression-plans/${id}`)
}

/** 归档方案（只影响列表可见性）。 */
export async function archiveCompressionPlan(id: string): Promise<void> {
  await api.post(`/compression-plans/${id}/archive`)
}

/** 取消归档。 */
export async function unarchiveCompressionPlan(id: string): Promise<void> {
  await api.post(`/compression-plans/${id}/unarchive`)
}

/** 手动重试失败步骤。 */
export async function retryCompressionStep(planId: string, stepRunId: string): Promise<CompressionPlanDetail> {
  return api.post<CompressionPlanDetail>(`/compression-plans/${planId}/steps/${stepRunId}/retry`)
}

/** 取消方案当前运行。 */
export async function cancelCompressionPlan(id: string): Promise<CompressionPlanDetail> {
  return api.post<CompressionPlanDetail>(`/compression-plans/${id}/cancel`)
}
