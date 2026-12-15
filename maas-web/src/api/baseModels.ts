/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import {
  normalizeBaseModel,
  toPage,
  type BaseModel,
  type ModelAssetVariant,
  type PageParams,
  type PageResult,
  type PullRequest,
  type PullTaskBrief,
  type PullTaskStatus,
  type RawBaseModel,
  type RawPage,
  type RawPullTask
} from './types'

/**
 * 基座模型 API —— 对照规划文档 §9.9（base-model-service）
 */

/** 分页查询基座模型（可用 family/status 过滤）。 */
export async function listBaseModels(
  params: PageParams & { family?: string; status?: string; source?: string; modality?: string; taskType?: string; parameterScale?: string; weightFormat?: string; minVariantSize?: number; maxVariantSize?: number; taskCategory?: string }
): Promise<PageResult<BaseModel>> {
  const raw = await api.get<RawPage<RawBaseModel>>('/base-models', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeBaseModel) }
}

/** 资产健康指标（近 N 天）。 */
export interface AssetMetrics {
  rangeDays: number
  /** 基模总数（全部，不随时间范围） */
  models?: { total: number }
  variants: {
    total: number
    byStatus: Record<string, number>
    /** 失败原因分布（reasonCode → 数量）。 */
    failureReasons?: Array<{ reason: string; cnt: number }>
  }
  scanTasks: { total: number; byStatus: Record<string, number>; p50Seconds: number | null; p95Seconds: number | null }
}

/** 查询资产健康指标。 */
export async function getAssetMetrics(days = 7): Promise<AssetMetrics> {
  return api.get<AssetMetrics>('/model-assets/metrics', { params: { days } })
}

/** 查询基座模型详情。 */
export async function getBaseModel(id: string): Promise<BaseModel> {
  const raw = await api.get<RawBaseModel>(`/base-models/${id}`)
  return normalizeBaseModel(raw)
}

/** 基模变体资产列表。 */
export async function listModelVariants(
  id: string,
  options: { schedulableOnly?: boolean } = {}
): Promise<ModelAssetVariant[]> {
  const raw = await api.get<ModelAssetVariant[]>(`/base-models/${id}/variants`, {
    params: { schedulableOnly: options.schedulableOnly ? true : undefined },
    timeout: 30000
  })
  return (raw ?? []).map((v) => ({ ...v, id: String(v.id), baseModelId: String(v.baseModelId) }))
}

/** 收尾扫描阶段。 */
export interface ScanStage {
  key: string
  status: string
  tool?: string | null
  toolVersion?: string | null
  durationMs?: number | null
  reasonCode?: string | null
  detail?: string | null
}

/** 变体收尾扫描详情。 */
/** 安全扫描结果（security）。 */
export interface AssetScanSecurity {
  level?: string | null
  sandbox?: string | null
  /** 是否因文件过大/超限条目跳过深度恶意扫描（picklescan/modelscan） */
  depthLimited?: boolean
  /** 跳过原因提示 */
  depthNote?: string | null
  scanners?: Array<{ tool?: string; version?: string | null; findings?: Array<Record<string, unknown>> }>
}

export interface AssetScanDetail {
  variantId: string
  variant: string
  status?: string | null
  disposition?: string | null
  reportUri?: string | null
  sbomUri?: string | null
  provenanceUri?: string | null
  scanTask?: {
    id: string
    status?: string
    progress?: number
    startedAt?: string
    finishedAt?: string
    errorMessage?: string | null
    summary?: Record<string, number> | null
  } | null
  stages: ScanStage[]
  checks?: unknown
  errors?: unknown
  warnings?: unknown
  error?: unknown
  reasons?: Array<Record<string, unknown>>
  primaryReason?: { code?: string; severity?: string; message?: string; source?: string } | null
  security?: AssetScanSecurity | null
  files?: unknown
  architecture?: unknown
  quantization?: unknown
  license?: unknown
  compatibility?: unknown
  meta?: unknown
  sizeBytes?: number
}

/** 手动触发基模收尾分析（整体）。 */
export async function triggerAssetScan(id: string): Promise<{ id: string; status?: string }> {
  const res = await api.post<{ id: string | number; status?: string }>(`/base-models/${id}/asset-scan`, undefined, { timeout: 30000 })
  return { id: String(res.id), status: res.status }
}

/** 取消收尾扫描任务。 */
export async function cancelAssetScan(taskId: string): Promise<void> {
  await api.post(`/model-asset-scan-tasks/${taskId}/cancel`)
}

/** 重放回填扫描报告（从 _scan_report.json 重新回填变体，修复历史失败任务）。 */
export async function replayAssetScan(taskId: string): Promise<{ count: number; errorMessage?: string | null }> {
  return api.post(`/model-asset-scan-tasks/${taskId}/replay`, undefined, { timeout: 60000 })
}

/** 收尾扫描任务摘要。 */
export interface AssetScanTask {
  id: string
  baseModelId?: string
  revision?: string
  status?: string
  progress?: number
  retryCount?: number
  errorMessage?: string
  summary?: Record<string, number> | null
  startedAt?: string
  finishedAt?: string
}

/** 某基模最近一次收尾扫描任务。 */
export async function getLatestAssetScanTask(id: string): Promise<AssetScanTask | null> {
  const res = await api.get<AssetScanTask | null>(`/base-models/${id}/asset-scan-task`)
  return res ? { ...res, id: String(res.id) } : null
}

/** 变体扫描详情。 */
export async function getAssetScanDetail(id: string): Promise<AssetScanDetail> {
  return api.get<AssetScanDetail>(`/model-asset-variants/${id}/scan-detail`)
}

/** 收尾面板中的单个变体汇总（批量返回，避免 N+1）。 */
export interface ScanVariantSummary {
  variantId: string
  variant: string
  /** 展示用归一化 ID：{format}-{quant}，如 gguf-q4_k_m（P3.6） */
  normalizedId?: string | null
  /** 变体角色：model=可独立部署；component=管线子组件 */
  role?: string | null
  status?: string | null
  disposition?: string | null
  awaitingAck?: boolean
  errorMessage?: string | null
  sizeBytes?: number
  stages: ScanStage[]
  securityLevel?: string
  reasonCode?: string | null
  reasonText?: string | null
  licenseMatchType?: string | null
  fileCount?: number
}

/** 收尾扫描面板汇总（任务 + 事件 + 各变体）。 */
export interface AssetScanSummary {
  scanTask?: AssetScanTask | null
  events: Array<Record<string, unknown>>
  variants: ScanVariantSummary[]
}

/** 收尾扫描面板汇总（一次请求取回，替代按变体逐个 scan-detail）。 */
export async function getAssetScanSummary(id: string, revision?: string): Promise<AssetScanSummary> {
  const res = await api.get<AssetScanSummary>(`/base-models/${id}/asset-scan-summary`, { params: { revision }, timeout: 30000 })
  return {
    scanTask: res.scanTask ? { ...res.scanTask, id: String(res.scanTask.id) } : null,
    events: res.events ?? [],
    variants: res.variants ?? []
  }
}

/** 收尾扫描任务事件。 */
export async function getScanTaskEvents(id: string): Promise<Array<Record<string, unknown>>> {
  return (await api.get<Array<Record<string, unknown>>>(`/model-asset-scan-tasks/${id}/events`)) ?? []
}

/** 变体事件。 */
export async function getVariantEvents(id: string): Promise<Array<Record<string, unknown>>> {
  return (await api.get<Array<Record<string, unknown>>>(`/model-asset-variants/${id}/events`)) ?? []
}

/** 读取基模文件文本（经预签名直链；用于报告/SBOM/溯源 JSON 预览）。 */
export async function getBaseModelFileText(id: string, name: string): Promise<string> {
  const url = await getBaseModelFileUrl(id, name)
  const res = await fetch(url)
  if (!res.ok) throw new Error(`read file failed: ${res.status}`)
  return res.text()
}

/** 变体报告打包导出（ZIP）。 */
export async function exportModelVariantBundle(id: string): Promise<Blob> {
  return api.get(`/model-asset-variants/${id}/export`, { responseType: 'blob' }) as unknown as Blob
}

/** 基模文件预签名直链（用于打开报告/SBOM/溯源）。 */
export async function getBaseModelFileUrl(id: string, name: string): Promise<string> {
  const res = await api.get<{ url: string }>(`/base-models/${id}/files/url`, { params: { name } })
  return res.url
}

/** 变体合规人工确认（放行/拒绝）。 */
export async function ackModelVariant(
  id: string,
  body: { approved: boolean; note?: string }
): Promise<ModelAssetVariant> {
  const v = await api.post<ModelAssetVariant>(`/model-asset-variants/${id}/ack`, body)
  return { ...v, id: String(v.id), baseModelId: String(v.baseModelId) }
}

/** 变体人工重扫（blocked/quarantined）。 */
export async function rescanModelVariant(id: string): Promise<ModelAssetVariant> {
  const v = await api.post<ModelAssetVariant>(`/model-asset-variants/${id}/rescan`)
  return { ...v, id: String(v.id), baseModelId: String(v.baseModelId) }
}

/** 变体永久禁用（→ abandoned）。 */
export async function abandonModelVariant(id: string): Promise<ModelAssetVariant> {
  const v = await api.post<ModelAssetVariant>(`/model-asset-variants/${id}/abandon`)
  return { ...v, id: String(v.id), baseModelId: String(v.baseModelId) }
}

/** 批量操作结果。 */
export interface BatchResult {
  ok: number
  failed: string[]
}

/** 变体批量放行/拒绝。 */
export async function batchAckModelVariants(
  ids: string[],
  body: { approved: boolean; note?: string }
): Promise<BatchResult> {
  return api.post<BatchResult>('/model-asset-variants/batch/ack', { ids, ...body })
}

/** 变体批量重扫。 */
export async function batchRescanModelVariants(ids: string[]): Promise<BatchResult> {
  return api.post<BatchResult>('/model-asset-variants/batch/rescan', { ids })
}

/** 变体批量永久禁用。 */
export async function batchAbandonModelVariants(ids: string[]): Promise<BatchResult> {
  return api.post<BatchResult>('/model-asset-variants/batch/abandon', { ids })
}

/** 基座模型模型文件清单（列举 modelUri 前缀）。 */
export async function listBaseModelFiles(id: string): Promise<Array<{ name: string; size: number }>> {
  const raw = await api.get<Array<{ name: string; size: number }>>(`/base-models/${id}/files`)
  return raw ?? []
}

/** 基模目录层级（懒加载）。 */
export async function listBaseModelTree(
  id: string,
  prefix = '',
  includeSystem = false
): Promise<{ prefix: string; dirs: Array<{ name: string; path: string }>; files: Array<{ name?: string; path: string; size: number; modifiedAt?: string | null }> }> {
  const raw = await api.get<{
    prefix: string
    dirs: Array<{ name: string; path: string }>
    files: Array<{ name: string; path: string; size: string | number; modifiedAt?: string | null }>
  }>(`/base-models/${id}/files/tree`, { params: { prefix, includeSystem } })
  return {
    prefix: raw?.prefix ?? '',
    dirs: (raw?.dirs ?? []).map((d) => ({ name: d.name, path: d.path })),
    files: (raw?.files ?? []).map((f) => ({ name: f.name, path: f.path, size: Number(f.size), modifiedAt: f.modifiedAt }))
  }
}

/** 注册基座模型入参。 */
export interface CreateBaseModelBody {
  name: string
  family?: string
  provider?: string
  parameterScale?: string
  licenseType?: string
  licenseCommercialOk?: boolean
  contextLength?: number
  quantFormat?: string
  quantBits?: string
  weightFormat?: string
  source?: string
  sourceRepoId?: string
  sourceRevision?: string
  mirrorEndpoint?: string
  modality?: string
  taskType?: string
  tags?: string[]
  description?: string
  parameterCount?: number
  numLayers?: number
  numKvHeads?: number
  headDim?: number
  hiddenSize?: number
  tokenizer?: string
  sizeBytes?: number
}

/** 注册基座模型（source=hf/modelscope 时需 sourceRepoId）。 */
export async function createBaseModel(body: CreateBaseModelBody): Promise<BaseModel> {
  const raw = await api.post<RawBaseModel>('/base-models', body)
  return normalizeBaseModel(raw)
}

/** 按来源 + 仓库 ID 查询已注册基模（重复检测）。 */
export async function getBaseModelBySource(source: string, repoId: string, revision?: string): Promise<BaseModel | null> {
  const raw = await api.get<RawBaseModel | null>('/base-models/by-source', { params: { source, repoId, revision } })
  return raw ? normalizeBaseModel(raw) : null
}

/** 注册后补填/编辑字段；来源、仓库、权重格式与量化不在可编辑范围。 */
export interface UpdateBaseModelBody {
  name?: string
  family?: string
  provider?: string
  parameterScale?: string
  parameterCount?: number
  licenseType?: string
  licenseCommercialOk?: boolean
  contextLength?: number
  numLayers?: number
  numKvHeads?: number
  headDim?: number
  hiddenSize?: number
  tokenizer?: string
  modality?: string
  taskType?: string
  chatTemplate?: string
  tags?: string[]
  description?: string
}

/** 更新基模描述性元数据。 */
export async function updateBaseModel(id: string, body: UpdateBaseModelBody): Promise<BaseModel> {
  const raw = await api.put<RawBaseModel>(`/base-models/${id}`, body)
  return normalizeBaseModel(raw)
}

/** 软删除基座模型（有进行中任务时后端返回 40902）。 */
export async function deleteBaseModel(id: string): Promise<void> {
  await api.delete<null>(`/base-models/${id}`)
}

/** 触发拉取，返回新建任务 ID。 */
export async function pullBaseModel(
  id: string,
  body: PullRequest
): Promise<{ taskId: string }> {
  const res = await api.post<{ taskId: string | number }>(`/base-models/${id}/pull`, body)
  return { taskId: String(res.taskId) }
}

/** 暂停拉取任务（停止传输，保留断点）。 */
export async function pausePullTask(taskId: string): Promise<void> {
  await api.post(`/model-pull-tasks/${taskId}/pause`)
}

/** 恢复拉取任务（paused → pending，staging 续传）。 */
export async function resumePullTask(taskId: string): Promise<void> {
  await api.post(`/model-pull-tasks/${taskId}/resume`)
}

/** 重试拉取任务（复用同任务，利用 staging 续传）。 */
export async function retryPullTask(taskId: string): Promise<void> {
  await api.post(`/model-pull-tasks/${taskId}/retry`)
}

/** 查询某基座模型的拉取记录（历史）。 */
export async function getBaseModelPulls(
  id: string,
  params: PageParams
): Promise<PageResult<PullTaskBrief>> {
  const raw = await api.get<RawPage<RawPullTask>>(`/base-models/${id}/pulls`, { params })
  const page = toPage(raw)
  return {
    ...page,
    items: page.items.map((t) => ({
      id: String(t.taskId),
      status: t.status as PullTaskStatus,
      progress: t.progress ?? 0,
      errorMessage: t.errorMessage,
      finishedAt: t.finishedAt
    }))
  }
}

/** 拉取体积估算（代理 HF API）。 */
export interface PullEstimate {
  source: string
  repoId: string
  revision?: string
  known: boolean
  note?: string
  fileCount: number
  totalBytes: number
  largeFiles: Array<{ path: string; size: number }>
}

/** 估算 HF/ModelScope 仓库体积（拉取前提示）。 */
export async function estimatePull(
  repoId: string,
  revision?: string,
  source: 'hf' | 'modelscope' = 'hf'
): Promise<PullEstimate> {
  return api.get<PullEstimate>('/pull-estimates', { params: { source, repoId, revision } })
}

/** 源站元数据（注册自动填充）。 */
export interface SourceMeta {
  known: boolean
  note?: string
  source: string
  repoId: string
  revision?: string
  suggestedName?: string
  author?: string
  pipelineTag?: string
  libraryName?: string
  tags: string[]
  licenseType?: string
  commercialOk?: boolean
  description?: string
  family?: string
  parameterScale?: string
  parameterCount?: number
  contextLength?: number
  numLayers?: number
  numKvHeads?: number
  headDim?: number
  hiddenSize?: number
  tokenizer?: string
  quantFormat?: string
  quantBits?: string
  weightFormat?: string
  downloads?: number
  likes?: number
  createdAt?: string
  lastModified?: string
  totalBytes?: number
}

/** 查询源站元数据（HuggingFace / ModelScope）。 */
export async function querySourceMeta(source: string, repoId: string, revision?: string): Promise<SourceMeta> {
  return api.get<SourceMeta>('/base-models/source-meta', { params: { source, repoId, revision } })
}

/** 查询源站版本（分支/tag，失败返回空）。 */
export async function querySourceRefs(source: string, repoId: string): Promise<string[]> {
  return (await api.get<string[]>('/base-models/source-refs', { params: { source, repoId } })) ?? []
}

/** 在线基模拉取器。 */
export interface ModelPuller {
  nodeId: string
  runtimeType?: string
  tenantId?: number
  online: boolean
  connectedAt?: string
  lastHeartbeatAt?: string
  sandboxCapable?: boolean
  toolVersions?: Record<string, string>
  activeTaskCount?: number
  runningTasks?: string[]
}

/** 列出在线基模拉取器（model-puller 运行时）。 */
export async function listModelPullers(): Promise<ModelPuller[]> {
  return (await api.get<ModelPuller[]>('/runtime/nodes', { params: { runtimeType: 'model-puller' } })) ?? []
}


/** 扫描任务历史项（过程痕迹）。 */
export interface AssetScanTaskHistory {
  id: string
  status?: string | null
  progress?: number | null
  retryCount?: number | null
  errorMessage?: string | null
  reportUri?: string | null
  startedAt?: string | null
  finishedAt?: string | null
}

/** 基模扫描任务历史（过程痕迹）。 */
export async function listAssetScanTasks(id: string, limit = 20): Promise<AssetScanTaskHistory[]> {
  const arr = await api.get<AssetScanTaskHistory[]>(`/base-models/${id}/asset-scan-tasks`, { params: { limit } })
  return (arr ?? []).map((x) => ({ ...x, id: String(x.id) }))
}

/** 某扫描任务的聚合报告（历史版本）。 */
export async function getScanTaskReport(taskId: string): Promise<Record<string, unknown>> {
  return api.get<Record<string, unknown>>(`/model-asset-scan-tasks/${taskId}/report`)
}
