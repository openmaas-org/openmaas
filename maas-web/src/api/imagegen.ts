/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { toPage, type PageParams, type PageResult, type RawPage } from './types'

/**
 * 图像生成 API —— serving-service（ADR-0018/0019）。
 *
 * 任务异步执行：创建后轮询 status；成功后通过受保护的 /image 端点读取 PNG。
 */

/** 生命周期查询范围：活跃 / 最近 7 天 / 全部历史。 */
export type ImageGenTaskScope = 'active' | 'recent' | 'all' | 'hidden' | 'favorite'

export type ImageGenStatus =
  | 'queued'
  | 'leased'
  | 'loading'
  | 'running'
  | 'postprocessing'
  | 'succeeded'
  | 'failed'
  | 'cancelled'

/** 创建任务请求。 */
export interface CreateImageGenBody {
  modelId: string
  baseModelId?: string | number
  variantId?: string | number
  adapterArtifactId?: string | number
  baseModelUri?: string
  baseDigest?: string
  adapterUri?: string
  adapterDigest?: string
  prompt: string
  negativePrompt?: string
  width?: number
  height?: number
  steps?: number
  cfg?: number
  seed?: number
  scheduler?: string
  priority?: number
  snapshotEnabled?: boolean
  snapshotIntervalSteps?: number
  snapshotMaxCount?: number
  sourceUrl?: string
  sourceAutoFetch?: boolean
}

/** 后端原始任务（Long 序列化为字符串）。 */
export interface RawImageGenTask {
  id: string | number
  status: string
  idempotencyKey?: string
  modelId: string
  baseModelId?: string
  variantId?: string
  adapterArtifactId?: string
  baseModelUri?: string
  baseDigest?: string
  adapterUri?: string
  adapterDigest?: string
  width?: number
  height?: number
  steps?: number
  cfg?: number
  seed?: string | number
  scheduler?: string
  attempts?: number
  maxAttempts?: number
  recoveryCount?: number
  priority?: number
  workerId?: string
  errorCode?: string
  errorMessage?: string
  outputBucket?: string
  outputKey?: string
  progress?: number
  phase?: string
  currentStep?: number
  totalSteps?: number
  etaSeconds?: number
  snapshotEnabled?: boolean
  snapshotIntervalSteps?: number
  snapshotMaxCount?: number
  snapshotCount?: number
  latestSnapshotId?: string | number
  latestSnapshotStep?: number
  cancelRequestedAt?: string
  hiddenAt?: string
  hiddenBy?: string
  favorite?: boolean
  retryOfTaskId?: string
  createdAt?: string
  startedAt?: string
  finishedAt?: string
  prompt?: string
  negativePrompt?: string
  promptSummary?: string
  sourceUrl?: string
  sourceDomain?: string
  sourceTitle?: string
  comparisonStatus?: string
  hasComparisonImage?: boolean
  comparisonWidth?: number
  comparisonHeight?: number
  generationReferenceStatus?: string
  hasGenerationReference?: boolean
  generationReferenceWidth?: number
  generationReferenceHeight?: number
}

/** 前端任务。 */
export interface ImageGenTask {
  id: string
  status: ImageGenStatus
  idempotencyKey?: string
  modelId: string
  baseModelId?: string
  variantId?: string
  adapterArtifactId?: string
  baseModelUri?: string
  baseDigest?: string
  adapterUri?: string
  adapterDigest?: string
  width: number
  height: number
  steps: number
  cfg: number
  seed?: number
  scheduler?: string
  attempts: number
  maxAttempts: number
  recoveryCount: number
  priority: number
  workerId?: string
  errorCode?: string
  errorMessage?: string
  outputBucket?: string
  outputKey?: string
  progress: number
  phase?: string
  currentStep?: number
  totalSteps?: number
  etaSeconds?: number
  snapshotEnabled: boolean
  snapshotIntervalSteps?: number
  snapshotMaxCount: number
  snapshotCount: number
  latestSnapshotId?: string
  latestSnapshotStep?: number
  cancelRequestedAt?: string
  hiddenAt?: string
  hiddenBy?: string
  favorite?: boolean
  retryOfTaskId?: string
  createdAt?: string
  startedAt?: string
  finishedAt?: string
  prompt?: string
  negativePrompt?: string
  promptSummary?: string
  sourceUrl?: string
  sourceDomain?: string
  sourceTitle?: string
  comparisonStatus?: string
  hasComparisonImage: boolean
  comparisonWidth?: number
  comparisonHeight?: number
  generationReferenceStatus?: string
  hasGenerationReference: boolean
  generationReferenceWidth?: number
  generationReferenceHeight?: number
}

/** 队列状态。 */
export interface ImageGenQueueStatus {
  queued: number
  leased: number
  loading: number
  running: number
  postprocessing: number
  oldestQueuedSeconds: number
  maxQueueLen: number
  /** 在线 worker 支持的最大边长；0=无在线 worker */
  maxResolution: number
  workerCount: number
  idleWorkers: number
  busyWorkers: number
  generationReferenceEnabled: boolean
  generationReferenceModels: string[]
}

export function normalizeImageGenTask(raw: RawImageGenTask): ImageGenTask {
  return {
    id: String(raw.id),
    status: raw.status as ImageGenStatus,
    idempotencyKey: raw.idempotencyKey,
    modelId: raw.modelId,
    baseModelId: raw.baseModelId == null ? undefined : String(raw.baseModelId),
    variantId: raw.variantId == null ? undefined : String(raw.variantId),
    adapterArtifactId: raw.adapterArtifactId == null ? undefined : String(raw.adapterArtifactId),
    baseModelUri: raw.baseModelUri,
    baseDigest: raw.baseDigest,
    adapterUri: raw.adapterUri,
    adapterDigest: raw.adapterDigest,
    width: raw.width ?? 1024,
    height: raw.height ?? 1024,
    steps: raw.steps ?? 30,
    cfg: raw.cfg ?? 7,
    seed: raw.seed == null ? undefined : Number(raw.seed),
    scheduler: raw.scheduler,
    attempts: raw.attempts ?? 0,
    maxAttempts: raw.maxAttempts ?? 2,
    recoveryCount: raw.recoveryCount ?? 0,
    priority: raw.priority ?? 0,
    workerId: raw.workerId,
    errorCode: raw.errorCode,
    errorMessage: raw.errorMessage,
    outputBucket: raw.outputBucket,
    outputKey: raw.outputKey,
    progress: raw.progress ?? 0,
    phase: raw.phase,
    currentStep: raw.currentStep,
    totalSteps: raw.totalSteps,
    etaSeconds: raw.etaSeconds,
    snapshotEnabled: raw.snapshotEnabled === true,
    snapshotIntervalSteps: raw.snapshotIntervalSteps,
    snapshotMaxCount: raw.snapshotMaxCount ?? 12,
    snapshotCount: raw.snapshotCount ?? 0,
    latestSnapshotId: raw.latestSnapshotId == null ? undefined : String(raw.latestSnapshotId),
    latestSnapshotStep: raw.latestSnapshotStep,
    cancelRequestedAt: raw.cancelRequestedAt,
    hiddenAt: raw.hiddenAt,
    hiddenBy: raw.hiddenBy,
    favorite: Boolean(raw.favorite),
    retryOfTaskId: raw.retryOfTaskId == null ? undefined : String(raw.retryOfTaskId),
    sourceUrl: raw.sourceUrl,
    sourceDomain: raw.sourceDomain,
    sourceTitle: raw.sourceTitle,
    comparisonStatus: raw.comparisonStatus,
    hasComparisonImage: raw.hasComparisonImage === true,
    comparisonWidth: raw.comparisonWidth,
    comparisonHeight: raw.comparisonHeight,
    generationReferenceStatus: raw.generationReferenceStatus,
    hasGenerationReference: raw.hasGenerationReference === true,
    generationReferenceWidth: raw.generationReferenceWidth,
    generationReferenceHeight: raw.generationReferenceHeight,
    createdAt: raw.createdAt,
    startedAt: raw.startedAt,
    finishedAt: raw.finishedAt,
    prompt: raw.prompt,
    negativePrompt: raw.negativePrompt,
    promptSummary: raw.promptSummary
  }
}

/** 分页查询任务。 */
export async function listImageGenTasks(
  params: PageParams & { status?: ImageGenStatus; scope?: ImageGenTaskScope }
): Promise<PageResult<ImageGenTask>> {
  const raw = await api.get<RawPage<RawImageGenTask>>('/imagegen/tasks', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeImageGenTask) }
}

/** 查询任务详情（含提示词）。 */
export async function getImageGenTask(id: string): Promise<ImageGenTask> {
  const raw = await api.get<RawImageGenTask>(`/imagegen/tasks/${id}`)
  return normalizeImageGenTask(raw)
}

/** 创建任务；相同幂等键返回已有任务。 */
export async function createImageGenTask(
  body: CreateImageGenBody,
  idempotencyKey: string
): Promise<ImageGenTask> {
  const raw = await api.post<RawImageGenTask>('/imagegen/generations', body, {
    headers: { 'Idempotency-Key': idempotencyKey }
  })
  return normalizeImageGenTask(raw)
}

/** 创建带单图 subject 生成参考图的任务（multipart）。 */
export async function createImageGenTaskWithReference(
  body: CreateImageGenBody,
  reference: File,
  idempotencyKey: string
): Promise<ImageGenTask> {
  const form = new FormData()
  form.append('request', new Blob([JSON.stringify(body)], { type: 'application/json' }))
  form.append('reference', reference)
  const raw = await api.post<RawImageGenTask>('/imagegen/generations/with-reference', form, {
    headers: { 'Idempotency-Key': idempotencyKey }
  })
  return normalizeImageGenTask(raw)
}

/** 读取平台保存的生成参考图（带 JWT）。 */
export async function fetchImageGenCondition(taskId: string): Promise<Blob> {
  return api.get<Blob>(`/imagegen/tasks/${taskId}/generation-reference`, { responseType: 'blob' })
}

/** 设置收藏/优质结果标记。 */
export async function setImageGenFavorite(id: string, favorite: boolean): Promise<ImageGenTask> {
  const raw = await api.post<RawImageGenTask>(`/imagegen/tasks/${id}/favorite`, { favorite })
  return normalizeImageGenTask(raw)
}

/** 隐藏终态任务。 */
export async function hideImageGenTask(id: string): Promise<ImageGenTask> {
  const raw = await api.post<RawImageGenTask>(`/imagegen/tasks/${id}/hide`)
  return normalizeImageGenTask(raw)
}

/** 恢复隐藏任务。 */
export async function unhideImageGenTask(id: string): Promise<ImageGenTask> {
  const raw = await api.post<RawImageGenTask>(`/imagegen/tasks/${id}/unhide`)
  return normalizeImageGenTask(raw)
}

/** 批量隐藏任务。 */
export async function hideImageGenTasks(ids: string[]): Promise<{ deleted: number; skipped: string[] }> {
  return api.post('/imagegen/tasks/batch-hide', { ids })
}

/** 重试失败任务；后端复制完整参数。 */
export async function retryImageGenTask(id: string): Promise<ImageGenTask> {
  const raw = await api.post<RawImageGenTask>(`/imagegen/tasks/${id}/retry`)
  return normalizeImageGenTask(raw)
}

/** 取消任务。 */
export async function cancelImageGenTask(id: string): Promise<ImageGenTask> {
  const raw = await api.post<RawImageGenTask>(`/imagegen/tasks/${id}/cancel`)
  return normalizeImageGenTask(raw)
}

/** 队列状态。 */
export async function getImageGenQueueStatus(): Promise<ImageGenQueueStatus> {
  return api.get<ImageGenQueueStatus>('/imagegen/queue/status')
}

/** 在线 imagegen worker 驻留状态。 */
export interface ImageGenWorkerView {
  nodeId: string
  busy: boolean
  loaded: boolean
  loadedBaseDigest?: string
  maxResolution: number
  loadedModelId?: string
  loadedVramMb?: number
  peakVramMb?: number
  loadedAt?: string
  lastUsedAt?: string
  idleTtlSeconds?: number
}

/** 查询在线 worker 驻留状态。 */
export async function listImageGenWorkers(): Promise<ImageGenWorkerView[]> {
  return (await api.get<ImageGenWorkerView[]>('/imagegen/workers')) ?? []
}

/** 释放指定 worker 的常驻模型显存。 */
export async function unloadImageGenWorker(nodeId: string): Promise<void> {
  await api.post(`/imagegen/workers/${encodeURIComponent(nodeId)}/unload`)
}

/** 读取成功任务 PNG（带 JWT）。 */
export async function fetchImageGenImage(id: string): Promise<Blob> {
  return api.get<Blob>(`/imagegen/tasks/${id}/image`, { responseType: 'blob' })
}

/** 来源对照图状态。 */
export interface ImageGenSource {
  sourceUrl?: string
  sourceDomain?: string
  sourceTitle?: string
  comparisonStatus: 'none' | 'pending' | 'ready' | 'failed'
  errorMessage?: string
  comparisonWidth?: number
  comparisonHeight?: number
  comparisonSizeBytes?: string | number
}

/** 上传来源对照图（失败时仍保留来源 URL）。 */
export async function uploadImageGenComparison(taskId: string, file: File): Promise<ImageGenSource> {
  const body = new FormData()
  body.append('file', file)
  const raw = await api.post<{
    sourceUrl?: string
    sourceDomain?: string
    sourceTitle?: string
    comparisonStatus?: string
    errorMessage?: string
    comparisonWidth?: number
    comparisonHeight?: number
    comparisonSizeBytes?: string | number
  }>(`/imagegen/tasks/${taskId}/source-comparison`, body)
  return {
    sourceUrl: raw.sourceUrl,
    sourceDomain: raw.sourceDomain,
    sourceTitle: raw.sourceTitle,
    comparisonStatus: (raw.comparisonStatus as ImageGenSource['comparisonStatus']) || 'none',
    errorMessage: raw.errorMessage,
    comparisonWidth: raw.comparisonWidth,
    comparisonHeight: raw.comparisonHeight,
    comparisonSizeBytes: raw.comparisonSizeBytes
  }
}

/** 读取平台保存的来源对照图副本（带 JWT）。 */
export async function fetchImageGenComparison(taskId: string): Promise<Blob> {
  return api.get<Blob>(`/imagegen/tasks/${taskId}/source-comparison`, { responseType: 'blob' })
}


/** 图像生成过程快照。 */
export interface ImageGenSnapshot {
  id: string
  taskId: string
  step: number
  totalSteps: number
  checksum?: string
  sizeBytes?: number
  triggerType: string
  createdAt?: string
}

/** 查询任务过程快照。 */
export async function listImageGenSnapshots(taskId: string): Promise<ImageGenSnapshot[]> {
  const rows = await api.get<Array<{
    id: string | number
    taskId: string | number
    step?: number
    totalSteps?: number
    checksum?: string
    sizeBytes?: number
    triggerType?: string
    createdAt?: string
  }>>(`/imagegen/tasks/${taskId}/snapshots`)
  return rows.map((raw) => ({
    id: String(raw.id),
    taskId: String(raw.taskId),
    step: raw.step ?? 0,
    totalSteps: raw.totalSteps ?? 0,
    checksum: raw.checksum,
    sizeBytes: raw.sizeBytes,
    triggerType: raw.triggerType || 'interval',
    createdAt: raw.createdAt
  }))
}

/** 读取过程快照 PNG（带 JWT）。 */
export async function fetchImageGenSnapshotImage(
  taskId: string,
  snapshotId: string
): Promise<Blob> {
  return api.get<Blob>(`/imagegen/tasks/${taskId}/snapshots/${snapshotId}/image`, {
    responseType: 'blob'
  })
}

/** 删除失败/已取消任务。 */
export async function deleteImageGenTask(id: string): Promise<void> {
  await api.delete(`/imagegen/tasks/${id}`)
}

/** 批量删除失败/已取消任务。 */
export async function deleteImageGenTasks(ids: string[]): Promise<{ deleted: number; skipped: string[] }> {
  const result = await api.post<{ deleted: number; skipped: Array<string | number> }>(
    '/imagegen/tasks/batch-delete',
    { ids }
  )
  return { deleted: result.deleted, skipped: result.skipped.map(String) }
}
