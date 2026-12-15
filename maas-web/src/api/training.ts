/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import {
  normalizeTrainingJob,
  toPage,
  type PageParams,
  type PageResult,
  type RawPage,
  type RawTrainingJob,
  type TrainingJob,
  type TrainingMethod,
  type TrainingStatus
} from './types'

/**
 * 训练任务 API —— training-orchestration
 *
 * 创建时后端会跨服务校验基座模型/数据集（base-model / dataset），有在线 trainer 时下发 TASK_ASSIGN，
 * 成功后注册 model_artifact 并回写 outputArtifactId。
 */

export interface CreateTrainingJobBody {
  name: string
  baseModelId: string | number
  datasetId: string | number
  method?: TrainingMethod
  hyperparams?: Record<string, unknown>
  priority?: number
  resourcePool?: string
  gpuType?: string
  gpuCount?: number
  nodeCount?: number
  nodeId?: string
  imageOverride?: string
  trainerId?: string
  maxRetries?: number
  autoRetry?: boolean
  heartbeatSeconds?: number
  resumeFrom?: string
  /** 向导扩展（ADR-0014，可选） */
  description?: string
  tags?: string[]
  baseModelVariant?: string
  validationDatasetId?: string | number
  testDatasetId?: string | number
  trainSubsetId?: string | number
  validationSubsetId?: string | number
  testSubsetId?: string | number
  /** 训练版本 split（datasetId 为训练版本 ID 时使用） */
  trainSplit?: string
  validationSplit?: string
  testSplit?: string
  outputName?: string
  outputPath?: string
}

/** 超参声明（trainers.yaml `hyperparams`，ADR-0014 / D6）。 */
export interface HyperparamSpec {
  type?: 'number' | 'integer' | 'boolean' | 'string' | 'enum' | 'array'
  label?: string
  i18nKey?: string
  description?: string
  default?: unknown
  minimum?: number
  maximum?: number
  multipleOf?: number
  enum?: unknown[]
  items?: string
  minItems?: number
  maxItems?: number
  pattern?: string
  unit?: string
  group?: 'basic' | 'optimizer' | 'peft' | 'evaluation' | 'compression' | 'advanced'
  required?: boolean
  advanced?: boolean
  visibleWhen?: { field?: string; equals?: unknown; in?: unknown[] }
}

/** 训练控制能力（与 trainers.yaml control 节点一致）。 */
export interface TrainerControlCapability {
  level?: 'none' | 'L1' | 'L2' | 'L3' | 'custom'
  cancel?: boolean
  pause?: boolean
  saveCheckpoint?: boolean
  periodicCheckpoint?: boolean
  resume?: boolean
  dynamicLr?: boolean
  notes?: string
}

/** 配方能力聚合。 */
export interface TrainerRecipeCapabilities {
  methods?: string[]
  accelerators?: string[]
  modelFormats?: string[]
  dataFormats?: string[]
  backends?: string[]
  parallelism?: string[]
  precision?: string[]
  taskTypes?: string[]
  modalities?: string[]
  control?: TrainerControlCapability
}

/** 训练配方（trainers.yaml，供创建/编辑动态渲染）。 */
export interface TrainerRecipe {
  id: string
  displayName?: string
  framework?: string
  methods: string[]
  parallelism: string[]
  precision: string[]
  supportLevel: Record<string, string>
  images: Record<string, string>
  knownLimits: string[]
  notes?: string
  /** 可调超参 schema（键→声明） */
  hyperparams: Record<string, HyperparamSpec>
  /** 能力聚合（含 control 控制能力） */
  capabilities?: TrainerRecipeCapabilities
}

/** 查询训练配方清单。 */
export async function getTrainerRecipes(): Promise<TrainerRecipe[]> {
  const raw = await api.get<RawTrainerRecipe[]>('/training-jobs/trainers')
  return raw.map((r) => ({
    id: r.id,
    displayName: r.displayName,
    framework: r.framework,
    methods: r.methods ?? [],
    parallelism: r.parallelism ?? [],
    precision: r.precision ?? [],
    supportLevel: r.supportLevel ?? {},
    images: r.images ?? {},
    knownLimits: r.knownLimits ?? [],
    notes: r.notes,
    hyperparams: r.hyperparams ?? {},
    capabilities: r.capabilities
  }))
}

interface RawTrainerRecipe {
  id: string
  displayName?: string
  framework?: string
  methods?: string[]
  parallelism?: string[]
  precision?: string[]
  supportLevel?: Record<string, string>
  images?: Record<string, string>
  knownLimits?: string[]
  notes?: string
  hyperparams?: Record<string, HyperparamSpec>
  capabilities?: TrainerRecipeCapabilities
}

/** 解析运行时镜像（按配方 + 节点 vendor）。 */
export async function resolveTrainingImage(body: {
  trainerId?: string
  method?: string
  nodeId?: string
}): Promise<{ image: string; vendor: string; reason: string }> {
  return api.post<{ image: string; vendor: string; reason: string }>('/training-jobs/resolve-image', body)
}

/** 编辑训练任务（轻量字段任意非终态；调度字段仅未启动/暂停/失败）。 */
export async function updateTrainingJob(
  id: string,
  body: Partial<CreateTrainingJobBody>
): Promise<TrainingJob> {
  const raw = await api.patch<RawTrainingJob>(`/training-jobs/${id}`, body)
  return normalizeTrainingJob(raw)
}

/** 分页查询训练任务。 */
export async function listTrainingJobs(
  params: PageParams & {
    status?: TrainingStatus
    method?: TrainingMethod
    statuses?: TrainingStatus[]
  }
): Promise<PageResult<TrainingJob>> {
  const query = {
    ...params,
    statuses: params.statuses && params.statuses.length ? params.statuses.join(',') : undefined
  }
  const raw = await api.get<RawPage<RawTrainingJob>>('/training-jobs', { params: query })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeTrainingJob) }
}

/** 训练任务详情。 */
export async function getTrainingJob(id: string): Promise<TrainingJob> {  const raw = await api.get<RawTrainingJob>(`/training-jobs/${id}`)
  return normalizeTrainingJob(raw)
}

/** 创建训练任务。 */
export async function createTrainingJob(body: CreateTrainingJobBody): Promise<TrainingJob> {
  const raw = await api.post<RawTrainingJob>('/training-jobs', body)
  return normalizeTrainingJob(raw)
}

/** 状态事件。 */
export interface TrainingStateEvent {
  id: string
  jobId: string
  fromState?: string
  toState: string
  reason?: string
  actor?: string
  attempt?: number
  createdAt: string
}

/** 查询任务状态事件（分页）。 */
export async function getTrainingStateEvents(
  id: string,
  params: { page?: number; size?: number } = {}
): Promise<PageResult<TrainingStateEvent>> {
  const raw = await api.get<RawPage<RawStateEvent>>(`/training-jobs/${id}/events`, {
    params: { page: params.page ?? 1, size: params.size ?? 20 }
  })
  const page = toPage(raw)
  return {
    ...page,
    items: page.items.map((e) => ({
      id: String(e.id),
      jobId: String(e.jobId),
      fromState: e.fromState,
      toState: e.toState,
      reason: e.reason,
      actor: e.actor,
      attempt: e.attempt,
      createdAt: e.createdAt
    }))
  }
}

/** 训练日志（持久化，分页）。 */
export interface TrainingJobLog {
  time: string
  level?: string
  message: string
}

export async function getTrainingLogs(
  id: string,
  params: { page?: number; size?: number; keyword?: string } = {}
): Promise<PageResult<TrainingJobLog>> {
  const raw = await api.get<RawPage<TrainingJobLog>>(`/training-jobs/${id}/logs`, {
    params: { page: params.page ?? 1, size: params.size ?? 200, keyword: params.keyword || undefined }
  })
  return toPage(raw)
}

/** 运行期设置更新（autoRetry/heartbeatSeconds）。 */
export async function updateTrainingSettings(
  id: string,
  body: { autoRetry?: boolean; heartbeatSeconds?: number }
): Promise<TrainingJob> {
  const raw = await api.patch<RawTrainingJob>(`/training-jobs/${id}/settings`, body)
  return normalizeTrainingJob(raw)
}

/** 原始状态事件。 */
interface RawStateEvent {
  id: string | number
  jobId: string | number
  fromState?: string
  toState: string
  reason?: string
  actor?: string
  attempt?: number
  createdAt: string
}

/** 取消训练任务。 */
/** 暂停训练任务（优雅停止并释放显存，任务置 paused，可从检查点续跑）。 */
export async function pauseTrainingJob(id: string, mode?: 'freeze' | 'checkpoint'): Promise<TrainingJob> {
  const q = mode ? `?mode=${mode}` : ''
  const raw = await api.post<RawTrainingJob>(`/training-jobs/${id}/pause${q}`)
  return normalizeTrainingJob(raw)
}

/** 重试失败任务（FAILED→QUEUED）。 */
export async function retryTrainingJob(id: string): Promise<TrainingJob> {
  const raw = await api.post<RawTrainingJob>(`/training-jobs/${id}/retry`)
  return normalizeTrainingJob(raw)
}

/** 放弃失败任务（FAILED→ABANDONED）。 */
export async function abandonTrainingJob(id: string): Promise<TrainingJob> {
  const raw = await api.post<RawTrainingJob>(`/training-jobs/${id}/abandon`)
  return normalizeTrainingJob(raw)
}

/** 复活已放弃任务（ABANDONED→QUEUED）。 */
export async function reviveTrainingJob(id: string): Promise<TrainingJob> {
  const raw = await api.post<RawTrainingJob>(`/training-jobs/${id}/revive`)
  return normalizeTrainingJob(raw)
}

/** 续跑暂停任务（PAUSED→QUEUED，从检查点继续）。 */
export async function resumeTrainingJob(id: string): Promise<TrainingJob> {
  const raw = await api.post<RawTrainingJob>(`/training-jobs/${id}/resume`)
  return normalizeTrainingJob(raw)
}

export async function cancelTrainingJob(id: string): Promise<TrainingJob> {
  const raw = await api.post<RawTrainingJob>(`/training-jobs/${id}/cancel`)
  return normalizeTrainingJob(raw)
}

/** 训练指标点（逐 step）。 */
export interface TrainingMetricPoint {
  step: number
  epoch?: number
  loss?: number
  learningRate?: number
}

/** 训练完整指标响应。 */
export interface TrainingMetrics {
  taskId: string
  available: boolean
  note?: string
  files: string[]
  points: TrainingMetricPoint[]
}

/** 查询训练完整指标（解析产物 training_metrics.jsonl）。 */
export async function getTrainingMetrics(id: string): Promise<TrainingMetrics> {
  const raw = await api.get<{
    taskId: string | number
    available: boolean
    note?: string
    files?: string[]
    points?: Array<{ step?: number; epoch?: number; loss?: number; learningRate?: number }>
  }>(`/training-jobs/${id}/metrics`)
  return {
    taskId: String(raw.taskId),
    available: raw.available,
    note: raw.note,
    files: raw.files ?? [],
    points: (raw.points ?? []).map((p) => ({
      step: p.step ?? 0,
      epoch: p.epoch,
      loss: p.loss,
      learningRate: p.learningRate
    }))
  }
}

/** 训练运行时指标点（含 gradNorm）。 */
export interface TrainingRuntimePoint {
  step: number
  epoch?: number
  loss?: number
  learningRate?: number
  gradNorm?: number
}

/** 训练运行时日志行。 */
export interface TrainingRuntimeLog {
  time?: string
  level?: string
  message?: string
}

/** 训练运行时快照（实时阶段/指标点/日志）。 */
export interface TrainingRuntime {
  taskId: string
  available: boolean
  phase?: string
  progress: number
  step?: number
  totalSteps?: number
  metrics?: Record<string, unknown>
  points: TrainingRuntimePoint[]
  logs: TrainingRuntimeLog[]
}

/** 查询训练运行时进度。 */
export async function getTrainingRuntime(id: string): Promise<TrainingRuntime> {
  const raw = await api.get<{
    taskId: string | number
    available: boolean
    phase?: string
    progress?: number
    step?: number
    totalSteps?: number
    metrics?: Record<string, unknown>
    points?: TrainingRuntimePoint[]
    logs?: TrainingRuntimeLog[]
  }>(`/training-jobs/${id}/runtime`)
  return {
    taskId: String(raw.taskId),
    available: raw.available,
    phase: raw.phase,
    progress: raw.progress ?? 0,
    step: raw.step,
    totalSteps: raw.totalSteps,
    metrics: raw.metrics,
    points: raw.points ?? [],
    logs: raw.logs ?? []
  }
}

/** 训练检查点。 */
export interface TrainingCheckpoint {
  step: number
  path: string
  sizeBytes: number
  fileCount: number
  lastModified?: string
  device?: string
  epoch?: number
  sha256?: string
  /** 来源：runtime=运行时上报 / scan=产物扫描回填 */
  source?: 'runtime' | 'scan'
  /** 存储中已不存在（保留审计） */
  stale?: boolean
  /** 检查点文件（来自 manifest） */
  files?: string[]
  /** 检查点类型：hf-trainer/custom-state/weights-only */
  checkpointKind?: 'hf-trainer' | 'custom-state' | 'weights-only'
  stateFormatVersion?: number
  hasOptimizer?: boolean
  hasScheduler?: boolean
  hasScaler?: boolean
  optimizerBytes?: number
  /** full=完整训练状态；weights=仅权重 */
  resumeMode?: 'full' | 'weights'
  stateStrategy?: string
}

/** 从产物扫描回填检查点（幂等 upsert 到 DB）。 */
export async function syncTrainingCheckpoints(id: string): Promise<{
  scanned: number; inserted: number; updated: number; stale: number;
  valid?: number; staleTotal?: number
}> {
  return api.post(`/training-jobs/${id}/checkpoints/sync`)
}

/** 清理当前任务的失效检查点记录（存储已缺失），返回删除数量。 */
export async function cleanupStaleTrainingCheckpoints(id: string): Promise<number> {
  return api.delete<number>(`/training-jobs/${id}/checkpoints/stale`)
}

/** 从检查点续训（新建任务，resumeFrom=检查点）。 */
export async function resumeTrainingFromCheckpoint(id: string, step?: number): Promise<TrainingJob> {
  const q = step == null ? '' : `?step=${step}`
  const raw = await api.post<RawTrainingJob>(`/training-jobs/${id}/fork-from-checkpoint${q}`)
  return normalizeTrainingJob(raw)
}

/** 查询训练检查点列表（step 倒序）。 */
export async function getTrainingCheckpoints(id: string): Promise<TrainingCheckpoint[]> {
  const raw = await api.get<Array<{
    step: number
    path: string
    sizeBytes?: number
    fileCount?: number
    lastModified?: string
    device?: string
    epoch?: number
    sha256?: string
    source?: 'runtime' | 'scan'
    stale?: boolean
    files?: string[]
    checkpointKind?: 'hf-trainer' | 'custom-state' | 'weights-only'
    stateFormatVersion?: number
    hasOptimizer?: boolean
    hasScheduler?: boolean
    hasScaler?: boolean
    optimizerBytes?: number
    resumeMode?: 'full' | 'weights'
    stateStrategy?: string
  }>>(`/training-jobs/${id}/checkpoints`)
  return (raw ?? []).map((c) => ({
    step: c.step,
    path: c.path,
    sizeBytes: c.sizeBytes ?? 0,
    fileCount: c.fileCount ?? 0,
    lastModified: c.lastModified,
    device: c.device,
    epoch: c.epoch,
    sha256: c.sha256,
    source: c.source,
    stale: c.stale,
    files: c.files,
    checkpointKind: c.checkpointKind,
    stateFormatVersion: c.stateFormatVersion,
    hasOptimizer: c.hasOptimizer,
    hasScheduler: c.hasScheduler,
    hasScaler: c.hasScaler,
    optimizerBytes: c.optimizerBytes,
    resumeMode: c.resumeMode,
    stateStrategy: c.stateStrategy
  }))
}

/** 手动保存检查点（仅运行中任务）。 */
export async function saveTrainingCheckpoint(id: string): Promise<void> {
  await api.post<null>(`/training-jobs/${id}/save-checkpoint`)
}

/** 服务端训练草稿（当前用户，跨端同步）。 */
export interface TrainingDraft {
  payload: Record<string, unknown> | null
  updatedAt?: string
}

/** 查询当前用户训练草稿。 */
export async function getTrainingDraft(): Promise<TrainingDraft> {
  const res = await api.get<{ payload: Record<string, unknown> | null; updatedAt?: string }>('/training-jobs/drafts/current')
  return { payload: res?.payload ?? null, updatedAt: res?.updatedAt }
}

/** 保存当前用户训练草稿。 */
export async function saveTrainingDraft(payload: Record<string, unknown>): Promise<void> {
  await api.put<null>('/training-jobs/drafts/current', payload)
}

/** 删除当前用户训练草稿。 */
export async function deleteTrainingDraft(): Promise<void> {
  await api.delete<null>('/training-jobs/drafts/current')
}

/** 训练运行时镜像候选（交付物⑧ R1）。 */
export interface RuntimeImageCandidate {
  image: string
  vendor: string
  content: string
  source: string
  available: boolean
}
export interface RuntimeImagesView {
  repository: string
  vendors: string[]
  contentVariants: string[]
  statics: RuntimeImageCandidate[]
  dynamic: string[]
  resolved: RuntimeImageCandidate | null
}

/** 查询运行时镜像候选（静态优先 + 动态兜底）。 */
export async function getRuntimeImages(platform?: string): Promise<RuntimeImagesView> {
  return api.get<RuntimeImagesView>('/training-jobs/runtime-images', { params: { platform } })
}

/** 触发运行时镜像构建（R2），返回 buildId 与目标镜像名。 */
export async function buildRuntimeImage(body: {
  vendor?: string; content?: string; repository?: string; version?: string; nodeId?: string
}): Promise<{ buildId: string; image?: string }> {
  return api.post<{ buildId: string; image?: string }>('/training-jobs/runtime-images/build', body)
}

/** 运行时镜像构建详情（透传镜像服务）。 */
export interface RuntimeBuildDetail {
  id: string | number
  status: string
  progress?: number
  phase?: string
  imageRepository?: string
  imageDigest?: string
  errorCode?: string
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
}

/** 查询运行时镜像构建详情。 */
export async function getRuntimeBuild(buildId: string): Promise<RuntimeBuildDetail> {
  return api.get<RuntimeBuildDetail>(`/training-jobs/runtime-images/builds/${buildId}`)
}

/** 查询运行时镜像构建增量事件。 */
export async function getRuntimeBuildEvents(buildId: string, after = 0, limit = 50): Promise<Array<Record<string, unknown>>> {
  const res = await api.get<Array<Record<string, unknown>>>(`/training-jobs/runtime-images/builds/${buildId}/events`, { params: { after, limit } })
  return Array.isArray(res) ? res : []
}

/** 训练配置校验结果项（只读校验，不创建）。 */
export interface TrainingValidationIssue {
  step: string
  level: 'ok' | 'warn' | 'error' | string
  code?: number | null
  message: string
}

/** 只读校验训练配置（不落库）；支持 AbortSignal 取消。 */
export async function validateTrainingJob(body: CreateTrainingJobBody, signal?: AbortSignal): Promise<TrainingValidationIssue[]> {
  return api.post<TrainingValidationIssue[]>('/training-jobs/validate', body, { signal })
}
