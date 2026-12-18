/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { getTenant, getToken } from '@/utils/token'

/** 预检项状态。 */
export type PreflightStatus = 'PASS' | 'WARN' | 'BLOCK'

/** 预检项。 */
export interface PreflightCheck {
  key: string
  label: string
  status: PreflightStatus
  message: string
}

/** 预检结果。 */
export interface PreflightResult {
  status: PreflightStatus
  checks: PreflightCheck[]
  generatedAt: string
}

/** 执行 AI 流水线统一预检。 */
export async function runPipelinePreflight(body: {
  baseModelId?: string
  datasetId?: string
  artifactId?: string
  nodeId?: string
  engine?: string
}): Promise<PreflightResult> {
  return api.post<PreflightResult>('/pipeline/preflight', body)
}

/** 血缘节点。 */
export interface LineageNode {
  type: 'base' | 'dataset' | 'training' | 'artifact' | 'endpoint'
  label: string
  id?: string | null
  name?: string | null
  status: string
}

/** 血缘评测摘要。 */
export interface LineageEvalTask {
  id: string
  name: string
  status: string
  score?: number | null
}

/** 全链路血缘。 */
export interface PipelineLineage {
  chain: string[]
  nodes: LineageNode[]
  evalTasks: LineageEvalTask[]
  generatedAt: string
}

/** 查询基座 → 数据集 → 训练 → 制品 → 推理 → 评测血缘。 */
export async function getPipelineLineage(params: {
  baseModelId?: string
  datasetId?: string
  trainingJobId?: string
  artifactId?: string
  endpointId?: string
}): Promise<PipelineLineage> {
  const qs = new URLSearchParams()
  Object.entries(params).forEach(([k, v]) => { if (v) qs.set(k, v) })
  return api.get<PipelineLineage>(`/pipeline/lineage?${qs.toString()}`)
}

/** 流水线日志行。 */
export interface PipelineLogEntry {
  seq: number
  stageKey?: string | null
  line: string
  createdAt?: string | null
}

/** 流水线关联资源。 */
export interface PipelineResourceRef {
  kind: string
  id: string
  name: string
  status?: string | null
  link?: string | null
  available?: boolean
}

/** 流水线运行阶段。 */
export interface PipelineRunStage {
  name: string
  status: string
  at: string
  id?: string | number
  message?: string
  [key: string]: unknown
}

/** 流水线运行记录。 */
export interface PipelineRun {
  runId: string
  status: string
  template?: string
  baseModelId?: string | null
  datasetId?: string | null
  trainingJobId?: string | null
  artifactId?: string | null
  endpointId?: string | null
  currentStage?: string
  currentStatus?: string
  createdAt?: string
  updatedAt?: string
  finishedAt?: string
  error?: string
  retryRequested?: boolean
  stages?: PipelineRunStage[]
  logs?: string[]
  metrics?: Record<string, unknown>
}

/** 查询最近流水线运行。 */
export async function listPipelineRuns(limit = 30): Promise<PipelineRun[]> {
  const page = await api.get<{ records: PipelineRun[] }>(`/pipeline/runs?page=1&size=${limit}`)
  return page.records || []
}

/** 查询流水线运行详情。 */
export async function getPipelineRun(runId: string): Promise<PipelineRun> {
  return api.get<PipelineRun>(`/pipeline/runs/${encodeURIComponent(runId)}`)
}

/** 请求重试流水线运行。 */
export async function retryPipelineRun(runId: string): Promise<PipelineRun> {
  return api.post<PipelineRun>(`/pipeline/runs/${encodeURIComponent(runId)}/retry`, {})
}

/** 最近成功运行基线。 */
export interface PipelineBaseline {
  runs: number
  chat: { avgFirstTokenMs: number; p50FirstTokenMs: number; p95FirstTokenMs: number }
  serving: { avgTokensPerSecond: number }
  training: { avgDurationMs: number }
  cost: { avgTotalCny: number }
}

/** 查询最近成功运行基线。 */
export async function getPipelineBaseline(limit = 20): Promise<PipelineBaseline> {
  return api.get<PipelineBaseline>(`/pipeline/runs/baseline?limit=${limit}`)
}


/** 流式读取运行日志（SSE over fetch）。 */
export async function streamPipelineLogs(
  runId: string,
  after: number,
  onLog: (entry: PipelineLogEntry) => void,
  signal: AbortSignal
): Promise<void> {
  const base = (import.meta.env.VITE_API_BASE || '/api/v1').replace(/\/$/, '')
  const token = getToken()
  const res = await fetch(`${base}/pipeline/runs/${encodeURIComponent(runId)}/logs/stream?after=${after}`, {
    headers: {
      Accept: 'text/event-stream',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      'X-Tenant-Id': getTenant()
    },
    signal
  })
  if (!res.ok || !res.body) throw new Error(`日志流 HTTP ${res.status}`)
  const reader = res.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  while (true) {
    const { value, done } = await reader.read()
    if (done) return
    buffer += decoder.decode(value, { stream: true })
    const blocks = buffer.split('\n\n')
    buffer = blocks.pop() || ''
    for (const block of blocks) {
      let id = -1
      const data: string[] = []
      for (const raw of block.split('\n')) {
        if (raw.startsWith('id:')) id = Number(raw.slice(3).trim())
        else if (raw.startsWith('data:')) data.push(raw.slice(5).trimStart())
      }
      if (!data.length) continue
      const raw = data.join('\n')
      try {
        const parsed = JSON.parse(raw) as Partial<PipelineLogEntry>
        onLog({
          seq: Number(parsed.seq ?? id),
          stageKey: parsed.stageKey ?? null,
          line: String(parsed.line ?? ''),
          createdAt: parsed.createdAt ?? null
        })
      } catch {
        onLog({ seq: id, line: raw, createdAt: null })
      }
    }
  }
}

/** 查询流水线归档。 */
export async function listPipelineArchives(limit = 30): Promise<PipelineRun[]> {
  return api.get<PipelineRun[]>(`/pipeline-runs/archive?limit=${limit}`)
}

/** P0-B 运行阶段（pipeline-service 响应）。 */
export interface PipelineRunStageRecord {
  stageKey: string
  stageName: string
  stageOrder: number
  status: string
  reused?: boolean
  sourceType?: string | null
  sourceId?: string | number | null
  attempt?: number
  nodeId?: string | null
  startedAt?: string | null
  finishedAt?: string | null
  errorCode?: string | null
  errorMessage?: string | null
  metricsJson?: string | null
}

/** P0-B 运行记录（pipeline-service 响应）。 */
export interface PipelineRunRecord {
  id?: string | number
  runId: string
  name: string
  pathType: string
  templateKey?: string
  status: string
  preflightStatus?: string | null
  preflightSnapshotId?: string | number | null
  currentStage?: string | null
  baseModelId?: string | number | null
  datasetId?: string | number | null
  artifactId?: string | number | null
  endpointId?: string | number | null
  configJson?: string | null
  costEstimateJson?: string | null
  costActualJson?: string | null
  departmentId?: string | null
  projectId?: string | null
  priority?: number
  approvalStatus?: string
  approvalNote?: string | null
  approvedBy?: string | number | null
  approvedAt?: string | null
  approvalLevel?: number
  approvalTotalLevels?: number
  createdBy?: string | number | null
  retryCount?: number
  maxRetry?: number
  createdAt?: string
  startedAt?: string | null
  finishedAt?: string | null
  errorCode?: string | null
  errorMessage?: string | null
  canRetry?: boolean
  retryRemaining?: number
  canRerun?: boolean
  stages?: PipelineRunStageRecord[]
  resources?: PipelineResourceRef[]
}

/** 分页运行记录。 */
export interface PipelineRunPage {
  page: number
  size: number
  total: number
  records: PipelineRunRecord[]
}

/** 创建运行。 */
export async function createPipelineRun(body: {
  pathType: string
  name?: string
  templateKey?: string
  baseModelId?: string | number
  datasetId?: string | number
  artifactId?: string | number
  evalSetId?: string | number
  departmentId?: string
  projectId?: string
  priority?: number
  requiresApproval?: boolean
  engine?: string
  training?: Record<string, unknown>
  deploy?: Record<string, unknown>
  evaluation?: Record<string, unknown>
}): Promise<PipelineRunRecord> {
  return api.post<PipelineRunRecord>('/pipeline/runs', body)
}

/** 运行绑定预检。 */
export async function preflightPipelineRun(runId: string): Promise<{
  snapshotId: string | number
  status: string
  policyVersion: string
  checks: Array<{ key: string; label: string; status: string; message: string; fixPath?: string | null }>
  plannedNodeId?: string | null
  plannedNodeName?: string | null
  plannedImage?: string | null
  plannedImageSource?: string | null
  checkedAt: string
}> {
  return api.post(`/pipeline/runs/${encodeURIComponent(runId)}/preflight`, {})
}

/** 启动运行。 */
export async function startPipelineRun(
  runId: string,
  snapshotId: string | number,
  confirmWarnings = false
): Promise<PipelineRunRecord> {
  return api.post<PipelineRunRecord>(`/pipeline/runs/${encodeURIComponent(runId)}/start`, {
    preflightSnapshotId: snapshotId,
    confirmWarnings
  })
}

/** 复制为新运行。 */
export async function rerunPipelineRun(runId: string): Promise<PipelineRunRecord> {
  return api.post<PipelineRunRecord>(`/pipeline/runs/${encodeURIComponent(runId)}/rerun`, {})
}

/** 取消运行。 */
export async function cancelPipelineRun(runId: string): Promise<PipelineRunRecord> {
  return api.post<PipelineRunRecord>(`/pipeline/runs/${encodeURIComponent(runId)}/cancel`, {})
}

/** 查询运行详情（P0-B 类型）。 */
export async function getPipelineRunRecord(runId: string): Promise<PipelineRunRecord> {
  return api.get<PipelineRunRecord>(`/pipeline/runs/${encodeURIComponent(runId)}`)
}

/** 分页查询运行（带筛选）。 */
export async function listPipelineRunsPage(params: {
  page?: number
  size?: number
  keyword?: string
  status?: string
  pathType?: string
  createdFrom?: string
  createdTo?: string
  createdBy?: string | number
}): Promise<PipelineRunPage> {
  return api.get<PipelineRunPage>('/pipeline/runs', { params })
}

/** 查询日志（非 SSE）。 */
export async function listPipelineLogs(runId: string, after = 0, stageKey?: string): Promise<PipelineLogEntry[]> {
  const rows = await api.get<Array<PipelineLogEntry & { seq: string | number }>>(
    `/pipeline/runs/${encodeURIComponent(runId)}/logs`,
    { params: { after, stageKey, limit: 500 } }
  )
  return rows.map((row) => ({ ...row, seq: Number(row.seq) }))
}

/** 流水线用户模板。 */
export interface PipelineTemplate {
  id: string | number
  name: string
  pathType: string
  templateKey?: string | null
  configJson?: string | null
  visibility: 'PRIVATE' | 'TENANT' | 'GLOBAL'
  version?: number
  createdBy?: string | number | null
  createdAt?: string
  updatedAt?: string
}

/** 查询可见流水线模板。 */
export async function listPipelineTemplates(keyword = ''): Promise<PipelineTemplate[]> {
  return api.get<PipelineTemplate[]>('/pipeline/templates', { params: { keyword: keyword || undefined, limit: 100 } })
}

/** 保存流水线模板。 */
export async function createPipelineTemplate(body: {
  name: string
  pathType: string
  templateKey?: string
  config?: Record<string, unknown>
  visibility: 'PRIVATE' | 'TENANT' | 'GLOBAL'
}): Promise<PipelineTemplate> {
  return api.post<PipelineTemplate>('/pipeline/templates', body)
}

/** 删除流水线模板。 */
export async function deletePipelineTemplate(id: string | number): Promise<void> {
  await api.delete(`/pipeline/templates/${id}`)
}

/** 更新流水线模板。 */
export async function updatePipelineTemplate(id: string | number, body: {
  name: string
  pathType: string
  templateKey?: string
  config?: Record<string, unknown>
  visibility: 'PRIVATE' | 'TENANT' | 'GLOBAL'
}): Promise<PipelineTemplate> {
  return api.put<PipelineTemplate>(`/pipeline/templates/${id}`, body)
}


/** 流水线触发器。 */
export interface PipelineTrigger {
  id: string | number
  name: string
  triggerType: 'CRON' | 'WEBHOOK'
  cronExpr?: string | null
  webhookToken: string
  /** 后端按当前请求解析出的 Webhook 完整地址。 */
  webhookUrl?: string
  pipelineId?: string | number | null
  configJson: string
  enabled: boolean
  nextRunAt?: string | null
  lastRunAt?: string | null
  createdAt?: string
}

/** 查询触发器。 */
export async function listPipelineTriggers(): Promise<PipelineTrigger[]> {
  return api.get<PipelineTrigger[]>('/pipeline/triggers')
}

/** 创建触发器。 */
export async function createPipelineTrigger(body: {
  name: string
  type: 'CRON' | 'WEBHOOK'
  cronExpr?: string
  pipelineId?: string | number
  config?: Record<string, unknown>
}): Promise<PipelineTrigger> {
  return api.post<PipelineTrigger>('/pipeline/triggers', body)
}

/** 删除触发器。 */
export async function deletePipelineTrigger(id: string | number): Promise<void> {
  await api.delete(`/pipeline/triggers/${id}`)
}

/** 查询运行资源视图。 */
export async function getPipelineResources(runId: string): Promise<{
  nodes?: Array<Record<string, unknown>>
  gpus: unknown
  usage: unknown
  allocations: Array<Record<string, unknown>>
  allocationMode?: string
  generatedAt: string
}> {
  return api.get(`/pipeline/runs/${encodeURIComponent(runId)}/resources`)
}


/** 审批通过。 */
export async function approvePipelineRun(runId: string, note = ''): Promise<PipelineRunRecord> {
  return api.post<PipelineRunRecord>(`/pipeline/runs/${encodeURIComponent(runId)}/approve`, { note })
}

/** 审批驳回。 */
export async function rejectPipelineRun(runId: string, note = ''): Promise<PipelineRunRecord> {
  return api.post<PipelineRunRecord>(`/pipeline/runs/${encodeURIComponent(runId)}/reject`, { note })
}

/** 成本中心。 */
export interface PipelineCostCenter {
  id: string | number
  parentId?: string | number | null
  type: 'DEPARTMENT' | 'PROJECT'
  code: string
  name: string
  status?: string
}

/** 查询成本中心。 */
export async function listPipelineCostCenters(): Promise<PipelineCostCenter[]> {
  return api.get<PipelineCostCenter[]>('/pipeline/cost-centers')
}

/** 创建成本中心。 */
export async function createPipelineCostCenter(body: Partial<PipelineCostCenter>): Promise<PipelineCostCenter> {
  return api.post<PipelineCostCenter>('/pipeline/cost-centers', body)
}

/** 更新成本中心。 */
export async function updatePipelineCostCenter(id: string | number, body: {
  type: 'DEPARTMENT' | 'PROJECT'
  code: string
  name: string
  parentId?: string
}): Promise<void> {
  await api.put(`/pipeline/cost-centers/${id}`, body)
}

/** 删除成本中心。 */
export async function deletePipelineCostCenter(id: string | number): Promise<void> {
  await api.delete(`/pipeline/cost-centers/${id}`)
}

/** 查询预算。 */
export async function listPipelineBudgets(periodMonth: string): Promise<Array<{
  id: string | number
  costCenterId?: string | number | null
  periodMonth: string
  amountCny: number
}>> {
  return api.get('/pipeline/budgets', { params: { periodMonth } })
}

/** 设置预算。 */
export async function setPipelineBudget(
  costCenterId: string | number, periodMonth: string, amountCny: number
): Promise<void> {
  await api.put('/pipeline/budgets', null, { params: { costCenterId, periodMonth, amountCny } })
}

/** 流水线可选能力开关。 */
export interface PipelineSettings {
  approvalEnabled: boolean
}

/** 查询流水线可选能力开关。 */
export async function getPipelineSettings(): Promise<PipelineSettings> {
  return api.get<PipelineSettings>('/pipeline/settings')
}

/** 自动审批规则。 */
export interface PipelineApprovalRule {
  id: string | number
  name: string
  pathType?: string | null
  minEstimatedCny?: number
  requiredApprovals: number
  levelsJson?: string | null
  priority?: number
  enabled: boolean
}

/** 查询审批规则。 */
export async function listPipelineApprovalRules(): Promise<PipelineApprovalRule[]> {
  return api.get<PipelineApprovalRule[]>('/pipeline/approval-rules')
}

/** 创建审批规则。 */
export async function createPipelineApprovalRule(body: Partial<PipelineApprovalRule>): Promise<PipelineApprovalRule> {
  return api.post<PipelineApprovalRule>('/pipeline/approval-rules', body)
}

/** 删除审批规则。 */
export async function deletePipelineApprovalRule(id: string | number): Promise<void> {
  await api.delete(`/pipeline/approval-rules/${id}`)
}

/** 预算使用汇总。 */
export async function getPipelineBudgetSummary(periodMonth: string): Promise<Array<{
  id: string | number
  name: string
  type: string
  actualCny: number
  budgetCny: number
  remainingCny: number
}>> {
  return api.get('/pipeline/budgets/summary', { params: { periodMonth } })
}

/** 检索流水线日志。 */
export async function searchPipelineLogs(runId: string, q: string): Promise<PipelineLogEntry[]> {
  const rows = await api.get<Array<PipelineLogEntry & { seq: string | number }>>(
    `/pipeline/runs/${encodeURIComponent(runId)}/logs/search`,
    { params: { q, limit: 200 } }
  )
  return rows.map((row) => ({ ...row, seq: Number(row.seq) }))
}

/** 恢复归档日志。 */
export async function restorePipelineLogs(runId: string): Promise<{ restored: number }> {
  return api.post(`/pipeline/runs/${encodeURIComponent(runId)}/logs/restore`, {})
}
