/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import {
  normalizeDataset,
  normalizeDatasetVersion,
  normalizeImportTask,
  toPage,
  type Dataset,
  type DatasetFile,
  type DatasetImportTask,
  type DatasetStatus,
  type DatasetVersion,
  type PageParams,
  type PageResult,
  type RawDataset,
  type RawImportTask,
  type RawPage
} from './types'

/**
 * 数据集 API —— 对照规划文档“数据集模块 第 1 步”
 *
 * 后端真实契约（dataset-service）：
 * - 一行为一个“版本”；版本按 name 查询（GET /datasets/versions?name=）。
 * - 上传/校验：POST /datasets/{id}/upload（multipart）、POST /datasets/{id}/validate。
 * - 无导入任务/版本详情概念 → 相关方法为规划端点（后端待接入），调用会失败。
 */

/** UI 状态 → 后端 wire（用于列表筛选）。 */
function statusToWire(status?: DatasetStatus): string | undefined {
  switch (status) {
    case 'registered':
      return 'created'
    case 'syncing':
      return 'uploading'
    case 'ready':
      return 'available'
    case 'failed':
      return 'invalid'
    case 'archived':
      return 'archived'
    default:
      return undefined
  }
}

/* ---------------- 真实端点 ---------------- */

/** 分页查询数据集。 */
export async function listDatasets(
  params: PageParams & { status?: DatasetStatus; taskType?: string; purpose?: string; dataType?: string; source?: string; format?: string; minSizeBytes?: number; maxSizeBytes?: number; minRowCount?: number; maxRowCount?: number; latestOnly?: boolean }
): Promise<PageResult<Dataset>> {
  const raw = await api.get<RawPage<RawDataset>>('/datasets', {
    params: {
      page: params.page,
      size: params.size,
      keyword: params.keyword,
      taskType: params.taskType,
      purpose: params.purpose,
      status: statusToWire(params.status),
      modality: params.dataType,
      origin: params.source,
      format: params.format,
      minSizeBytes: params.minSizeBytes,
      maxSizeBytes: params.maxSizeBytes,
      minRowCount: params.minRowCount,
      maxRowCount: params.maxRowCount,
      latestOnly: params.latestOnly
    }
  })
  const page = toPage(raw)
  return { ...page, items: page.items.map((r) => normalizeDataset(r)) }
}

/** 数据集详情。 */
export async function getDataset(id: string): Promise<Dataset> {
  const raw = await api.get<RawDataset>(`/datasets/${id}`)
  return normalizeDataset(raw)
}

/** 撤回已发布数据版本。 */
export async function withdrawDataset(id: string, reason?: string): Promise<Dataset> {
  const raw = await api.post<RawDataset>(`/datasets/${id}/withdraw`, { reason })
  return normalizeDataset(raw)
}

/** 恢复已撤回数据版本。 */
export async function restoreDataset(id: string): Promise<Dataset> {
  const raw = await api.post<RawDataset>(`/datasets/${id}/restore`)
  return normalizeDataset(raw)
}

/** 软删除数据集。 */
export async function deleteDataset(id: string): Promise<void> {
  await api.delete<null>(`/datasets/${id}`)
}

export interface RegisterDatasetBody {
  name: string
  displayName?: string
  taskType?: string
  /** 数据用途；与 taskType 正交 */
  purpose?: string
  leakageGroup?: string
  modality?: string
  format?: string
  origin?: string
  /** 来源仓库 ID（HF/ModelScope org/name），来源为外部时填写 */
  sourceRepoId?: string
  description?: string
  /** public/internal；为空按名称前缀推断 */
  visibility?: string
  /** 许可 JSON 字符串 */
  licenseJson?: string
  /** 标签列表 */
  tags?: string[]
}

/** 注册数据集。 */
export async function registerDataset(body: RegisterDatasetBody): Promise<Dataset> {
  const raw = await api.post<RawDataset>('/datasets', body)
  return normalizeDataset(raw)
}

/** 更新数据集描述性字段。 */
export async function updateDataset(id: string, body: Record<string, unknown>): Promise<Dataset> {
  const raw = await api.put<RawDataset>(`/datasets/${id}`, body)
  return normalizeDataset(raw)
}

/** 上传数据文件（multipart）；成功即触发一次校验。（大文件上传，放宽超时） */
export async function uploadDatasetFile(id: string, file: File): Promise<Dataset> {
  const form = new FormData()
  form.append('file', file)
  const raw = await api.post<RawDataset>(`/datasets/${id}/upload`, form, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 120000
  })
  return normalizeDataset(raw)
}

/** 重新校验（从对象存储读回文件，可能较慢，放宽超时）。 */
export async function validateDataset(id: string): Promise<Dataset> {
  const raw = await api.post<RawDataset>(`/datasets/${id}/validate`, undefined, { timeout: 60000 })
  return normalizeDataset(raw)
}

/** 按名称查询全部版本（后端返回数组，非分页）。 */
export async function listDatasetVersions(name: string): Promise<DatasetVersion[]> {
  const raw = await api.get<RawDataset[]>('/datasets/versions', { params: { name } })
  return (raw ?? []).map(normalizeDatasetVersion)
}

/** 查询最新版本。 */
export async function getLatestDatasetVersion(name: string): Promise<DatasetVersion> {
  const raw = await api.get<RawDataset>('/datasets/latest', { params: { name } })
  return normalizeDatasetVersion(raw)
}

/** 基于当前版本创建下一版本（需重新上传文件）。 */
export async function createNextDatasetVersion(id: string): Promise<Dataset> {
  const raw = await api.post<RawDataset>(`/datasets/${id}/versions`)
  return normalizeDataset(raw)
}

/* ---------------- 导入任务 / 文件（dataset-importer 运行时） ---------------- */

export interface ImportDatasetBody {
  source?: 'hf' | 'modelscope' | 'http' | 'local' | 'sftp' | 'oss'
  repoId?: string
  files?: string[]
  revision?: string
}

/** 触发导入任务，返回 taskId（后端创建 pending，由 dataset-importer 执行）。 */
export async function importDataset(
  id: string,
  body: ImportDatasetBody
): Promise<{ taskId: string }> {
  const res = await api.post<{ taskId: string | number }>(`/datasets/${id}/import`, body)
  return { taskId: String(res.taskId) }
}

/** 某数据集的导入任务分页。 */
export async function listDatasetImports(
  id: string,
  params: PageParams = {}
): Promise<PageResult<DatasetImportTask>> {
  const raw = await api.get<RawPage<RawImportTask>>(`/datasets/${id}/imports`, {
    params: { page: params.page ?? 1, size: params.size ?? 20 }
  })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeImportTask) }
}

/** 导入任务详情。 */
export async function getDatasetImport(taskId: string): Promise<DatasetImportTask> {
  const raw = await api.get<RawImportTask>(`/dataset-imports/${taskId}`)
  return normalizeImportTask(raw)
}

/** 取消导入任务。 */
export async function cancelDatasetImport(taskId: string, reason?: string): Promise<void> {
  await api.post<null>(`/dataset-imports/${taskId}/cancel`, reason ? { reason } : {})
}

/** 暂停导入任务（保留断点，可恢复续传）。 */
export async function pauseDatasetImport(taskId: string): Promise<void> {
  await api.post<null>(`/dataset-imports/${taskId}/pause`)
}

/** 恢复导入任务（paused → pending 续传）。 */
export async function resumeDatasetImport(taskId: string): Promise<void> {
  await api.post<null>(`/dataset-imports/${taskId}/resume`)
}

/* ---------------- 浏览器直传（预签名 / 分片） ---------------- */

/** 直传初始化结果。 */
export interface DirectUploadInit {
  key: string
  mode: 'put' | 'multipart'
  uploadUrl?: string
  uploadId?: string
  partSize: number
  partCount: number
}

/** 初始化直传。 */
export async function initDirectUpload(
  id: string,
  path: string,
  size: number
): Promise<DirectUploadInit> {
  return api.post<DirectUploadInit>(`/datasets/${id}/direct-uploads/init`, { path, size })
}

/** 分片预签名 URL。 */
export async function presignDirectPart(
  id: string,
  key: string,
  uploadId: string,
  partNumber: number
): Promise<string> {
  return api.get<string>(`/datasets/${id}/direct-uploads/presign`, {
    params: { key, uploadId, partNumber }
  })
}

/** 完成分片上传。 */
export async function completeDirectUpload(
  id: string,
  key: string,
  uploadId: string,
  parts: Array<{ partNumber: number; etag: string }>
): Promise<void> {
  await api.post<null>(`/datasets/${id}/direct-uploads/complete`, { key, uploadId, parts })
}

/** 中止分片上传。 */
export async function abortDirectUpload(id: string, key: string, uploadId: string): Promise<void> {
  await api.post<null>(`/datasets/${id}/direct-uploads/abort`, { key, uploadId })
}

/** 直传收尾：写清单并置数据集可用。 */
export async function finalizeDirectUpload(
  id: string,
  entries: Array<{ path: string; size: number }>
): Promise<Dataset> {
  const raw = await api.post<RawDataset>(`/datasets/${id}/direct-uploads/finalize`, { entries })
  return normalizeDataset(raw)
}

/** 数据集文件清单（平铺；导入中返回已上传对象）。 */
export async function listDatasetFiles(id: string): Promise<DatasetFile[]> {
  const raw = await api.get<Array<{ path: string; size: string | number }>>(`/datasets/${id}/files`)
  return (raw ?? []).map((f) => ({ path: f.path, size: Number(f.size) }))
}

/** 目录层级条目。 */
export interface DatasetTreeDir {
  name: string
  path: string
}

/** 目录层级响应。 */
export interface DatasetTreeResponse {
  prefix: string
  dirs: DatasetTreeDir[]
  files: DatasetFile[]
}

/** 目录层级（懒加载）。 */
export async function listDatasetTree(id: string, prefix = '', includeSystem = false): Promise<DatasetTreeResponse> {
  const raw = await api.get<{
    prefix: string
    dirs: Array<{ name: string; path: string }>
    files: Array<{ name: string; path: string; size: string | number; modifiedAt?: string | null }>
  }>(`/datasets/${id}/files/tree`, { params: { prefix, includeSystem } })
  return {
    prefix: raw?.prefix ?? '',
    dirs: (raw?.dirs ?? []).map((d) => ({ name: d.name, path: d.path })),
    files: (raw?.files ?? []).map((f) => ({ name: f.name, path: f.path, size: Number(f.size), modifiedAt: f.modifiedAt }))
  }
}

/** 外部数据集源站元数据（导入前自动填充）。 */
export interface DatasetSourceMeta {
  repoId: string
  known: boolean
  displayName: string
  description: string
  language: string
  license: string
  tags: string[]
  modality: string
  formats: string[]
  splits: string[]
  fileCount: number
  totalBytes: number
}

/** 按来源仓库查询已注册数据集（重复导入提示）。 */
export async function listDatasetsBySource(origin: string, repoId: string): Promise<Dataset[]> {
  const raw = await api.get<RawDataset[]>('/datasets/by-source', {
    params: { source: origin, repoId },
    timeout: 15000
  })
  return (raw ?? []).map((item) => normalizeDataset(item))
}

/** 查询 HF/ModelScope 数据集源站元数据。 */
export async function getDatasetSourceMeta(source: string, repoId: string): Promise<DatasetSourceMeta> {
  return api.get<DatasetSourceMeta>('/datasets/source-meta', {
    params: { source, repoId },
    timeout: 30000
  })
}

/** 数据集体积估算（代理 HF API）。 */
export interface DatasetImportEstimate {
  repoId: string
  known: boolean
  fileCount: number
  totalBytes: number
  largeFiles: Array<{ path: string; size: number }>
}

/** 估算 HF 数据集体积（导入前提示）。 */
export async function estimateDatasetImport(
  repoId: string,
  subset?: string,
  split?: string
): Promise<DatasetImportEstimate> {
  return api.get<DatasetImportEstimate>('/dataset-import-estimates', {
    params: { repoId, subset, split },
    timeout: 30000
  })
}

/** 数据集收尾扫描任务。 */
export interface DatasetScanTask {
  id: string
  datasetId?: string
  datasetVersion?: number
  status?: string
  progress?: number
  retryCount?: number
  errorMessage?: string
  summary?: string
  startedAt?: string
  finishedAt?: string
}

/** 数据集收尾扫描结果（dataset.scan_*）。 */
export interface DatasetScanInfo {
  status?: string | null
  disposition?: string | null
  license?: string | null
  stats?: string | null
  split?: string | null
  reportUri?: string | null
  reportPath?: string | null
  scannedAt?: string | null
  ackedAt?: string | null
  ackNote?: string | null
  provenance?: string | null
}

/** 收尾扫描汇总。 */
export interface DatasetScanSummary {
  scanTask?: DatasetScanTask | null
  scan: DatasetScanInfo
  events: Array<Record<string, unknown>>
  /** 扫描阶段（dataset_scan_stage） */
  stages?: Array<Record<string, unknown>>
  report?: Record<string, unknown> | null
}

/** 触发数据集收尾扫描。 */
export async function triggerDatasetScan(id: string): Promise<DatasetScanTask> {
  const res = await api.post<DatasetScanTask>(`/datasets/${id}/asset-scan`)
  return { ...res, id: String(res.id) }
}

/** 最近一次收尾扫描任务。 */
export async function getLatestDatasetScanTask(id: string): Promise<DatasetScanTask | null> {
  const res = await api.get<DatasetScanTask | null>(`/datasets/${id}/asset-scan-task`)
  return res ? { ...res, id: String(res.id) } : null
}

/** 收尾扫描汇总（任务+结果+事件）。 */
export async function getDatasetScanSummary(id: string): Promise<DatasetScanSummary> {
  const res = await api.get<DatasetScanSummary>(`/datasets/${id}/asset-scan-summary`)
  return { ...res, events: res.events ?? [] }
}

/** 取消收尾扫描任务。 */
export async function cancelDatasetScanTask(taskId: string): Promise<void> {
  await api.post(`/dataset-asset-scan-tasks/${taskId}/cancel`)
}

/** 收尾扫描人工确认（warn 放行）。 */
export async function ackDatasetScan(id: string, note?: string): Promise<DatasetScanInfo> {
  return api.post<DatasetScanInfo>(`/datasets/${id}/asset-scan/ack`, { note })
}

/** 数据集派生处理任务。 */
export interface DatasetTransformTask {
  id: string
  datasetId?: string
  sourceVersion?: number
  outputPrefix?: string
  status?: string
  progress?: number
  retryCount?: number
  errorMessage?: string
  reportJson?: string
  derivedDatasetId?: string | null
  startedAt?: string
  finishedAt?: string
}

/** 派生操作项。 */
export interface DatasetTransformOp {
  type: 'normalize' | 'convert' | 'dedup' | 'pii' | 'split' | 'decompress'
  target?: 'jsonl' | 'csv'
  ratios?: Record<string, number>
}

/** 触发数据集派生处理（产出派生新版本）。 */
export async function triggerDatasetTransform(
  id: string, operations: DatasetTransformOp[]
): Promise<DatasetTransformTask> {
  const res = await api.post<DatasetTransformTask>(`/datasets/${id}/transform`, { operations })
  return { ...res, id: String(res.id) }
}

/** 物化训练版本：按 split 比例生成 data/train|val|test + manifest。 */
export async function materializeTrainingVersion(
  id: string, ratios: Record<string, number> = { train: 0.8, val: 0.1, test: 0.1 }
): Promise<DatasetTransformTask> {
  const res = await api.post<DatasetTransformTask>(`/datasets/${id}/training-version`, { ratios })
  return { ...res, id: String(res.id) }
}

/** 物化训练版本：按 dataset_subset 配方生成 data/train|val|test + manifest。 */
export async function materializeTrainingVersionFromSubsets(
  id: string, subsets: Record<string, string>
): Promise<DatasetTransformTask> {
  const res = await api.post<DatasetTransformTask>(`/datasets/${id}/training-version`, { subsets })
  return { ...res, id: String(res.id) }
}

/** 最近一次派生任务。 */
export async function getLatestDatasetTransformTask(id: string): Promise<DatasetTransformTask | null> {
  const res = await api.get<DatasetTransformTask | null>(`/datasets/${id}/transform-task`)
  return res ? { ...res, id: String(res.id) } : null
}

/** 取消派生任务。 */
export async function cancelDatasetTransformTask(taskId: string): Promise<void> {
  await api.post(`/dataset-transform-tasks/${taskId}/cancel`)
}

/** 派生任务历史（按时间倒序）。 */
export async function listDatasetTransformTasks(id: string): Promise<DatasetTransformTask[]> {
  const arr = await api.get<DatasetTransformTask[]>(`/datasets/${id}/transform-tasks`)
  return (arr ?? []).map((t) => ({ ...t, id: String(t.id) }))
}

/** 训练版本摘要。 */
export interface TrainingVersionSummary {
  datasetId: string
  name: string
  version?: number
  manifestChecksum?: string | null
  manifestChecksumAlgorithm?: string | null
  integrity: 'verified' | 'legacy'
  leakage?: Array<{ sha256: string; splits: string[]; files: string[] }>
  rowLeakage?: { rowCount?: number; samples?: Array<{ sha256: string; splits: string[]; files: string[] }> }
  splits: Record<string, { rowCount?: number | null; files: string[] }>
  recipe?: {
    sourceDatasetId?: string | null
    sourceVersion?: number | null
    type?: string | null
    subsetIds?: Record<string, string>
  }
}

/** 训练版本摘要：manifest 完整性、split rowCount、派生配方。 */
export async function getTrainingVersionSummary(id: string): Promise<TrainingVersionSummary> {
  return api.get<TrainingVersionSummary>(`/datasets/${id}/training-version-summary`)
}

/** 数据集血缘：本版本来源 + 由本数据集派生的版本。 */
export interface DatasetLineageRef {
  id: string
  name: string
  version?: number
  status?: string
  isLatest?: boolean
  provenance?: Record<string, unknown> | null
  createdAt?: string
}
export interface DatasetLineage {
  self: { id: string; name: string; version?: number; provenance?: Record<string, unknown> | null }
  derived: DatasetLineageRef[]
}
export async function getDatasetLineage(id: string): Promise<DatasetLineage> {
  return api.get<DatasetLineage>(`/datasets/${id}/lineage`)
}

/** 数据子集（train/val/test/自定义）。 */
export interface DatasetSubset {
  id: string
  datasetId?: string
  datasetVersion?: number
  name: string
  kind?: string
  strategy?: string
  selection?: string | null
  ratio?: number | null
  sampleCount?: number | null
  fileCount?: number | null
  sizeBytes?: number | null
  status?: string
  materializedUri?: string | null
  createdAt?: string
  updatedAt?: string
}

/** 子集列表。 */
export async function listDatasetSubsets(id: string): Promise<DatasetSubset[]> {
  const arr = await api.get<DatasetSubset[]>(`/datasets/${id}/subsets`)
  return (arr ?? []).map((s) => ({ ...s, id: String(s.id) }))
}

/** 新建子集。 */
export async function createDatasetSubset(id: string, body: Record<string, unknown>): Promise<DatasetSubset> {
  const res = await api.post<DatasetSubset>(`/datasets/${id}/subsets`, body)
  return { ...res, id: String(res.id) }
}

/** 更新子集。 */
export async function updateDatasetSubset(id: string, subsetId: string, body: Record<string, unknown>): Promise<DatasetSubset> {
  const res = await api.put<DatasetSubset>(`/datasets/${id}/subsets/${subsetId}`, body)
  return { ...res, id: String(res.id) }
}

/** 删除子集。 */
export async function deleteDatasetSubset(id: string, subsetId: string): Promise<void> {
  await api.delete(`/datasets/${id}/subsets/${subsetId}`)
}

/** 从扫描结果导入子集划分。 */
export async function importDatasetSubsetsFromScan(id: string): Promise<DatasetSubset[]> {
  const arr = await api.post<DatasetSubset[]>(`/datasets/${id}/subsets/import-scan`)
  return (arr ?? []).map((s) => ({ ...s, id: String(s.id) }))
}

/** 检索索引任务。 */
export interface DatasetIndexTask {
  id: string
  datasetId?: string
  sourceVersion?: number
  kind?: string
  outputPrefix?: string
  status?: string
  progress?: number
  retryCount?: number
  errorMessage?: string
  indexUri?: string
  reportJson?: string
  startedAt?: string
  finishedAt?: string
}

/** 检索命中。 */
export interface DatasetSearchHit {
  id: number
  score: number
  snippet: string
}

/** 触发数据集检索索引构建。 */
export async function triggerDatasetIndex(id: string): Promise<DatasetIndexTask> {
  const res = await api.post<DatasetIndexTask>(`/datasets/${id}/index`)
  return { ...res, id: String(res.id) }
}

/** 最近一次检索索引任务。 */
export async function getLatestDatasetIndexTask(id: string): Promise<DatasetIndexTask | null> {
  const res = await api.get<DatasetIndexTask | null>(`/datasets/${id}/index-task`)
  return res ? { ...res, id: String(res.id) } : null
}

/** 数据集检索（BM25）。 */
export async function searchDataset(id: string, q: string, topK = 10): Promise<DatasetSearchHit[]> {
  const res = await api.get<DatasetSearchHit[]>(`/datasets/${id}/search`, { params: { q, topK } })
  return res ?? []
}
