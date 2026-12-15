/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { toPage, type PageParams, type PageResult, type RawPage } from './types'

/** 镜像规约。 */
export interface ImageSpecItem {
  id: string
  name: string
  description?: string
  baseImage?: string
  platforms?: string[]
  vendor?: string
  accelerator?: string
  labelsJson?: string
  specHash?: string
  createdAt?: string
  updatedAt?: string
}

/** 镜像规约详情（含 specJson 全文）。 */
export interface ImageSpecDetail extends ImageSpecItem {
  specJson: string
  createdBy?: string | number
  updatedBy?: string | number
}

/** 规约关联统计（列表异步填充）。 */
export interface SpecStatsItem {
  id: string
  historyCount: number
  buildCount: number
  latestBuildStatus?: string | null
  latestBuildAt?: string | null
  latestBuildId?: string | number | null
}

/** 基础镜像目录项。 */
export interface BaseImageItem {
  name: string
  digest: string
  sizeBytes?: number
  description?: string
  labels?: Record<string, string>
  source?: string
  license?: string
  lastUpdated?: string
}

/** 构建任务。 */
export interface BuildTaskItem {
  id: string
  specId?: string
  /** 规约名（best-effort，列表展示/跳转）。 */
  specName?: string
  /** 基础镜像引用（best-effort）。 */
  baseImage?: string
  /** 基础镜像记录 ID（best-effort，用于详情跳转）。 */
  baseImageId?: string
  status: string
  nodeId?: string
  builderName?: string
  builderHost?: string
  progress: number
  phase?: string
  imageRepository?: string
  imageDigest?: string
  imageSizeBytes?: number
  errorCode?: string
  errorMessage?: string
  retryCount?: number
  reason?: string
  errorClass?: string
  nextRetryAt?: string
  source?: string
  actor?: string
  maxRetries?: number
  submittedAt?: string
  startedAt?: string
  finishedAt?: string
}

/** 构建事件。 */
export interface BuildEventItem {
  id: string
  buildId: string
  type: string
  payload?: string
  createdAt: string
  fromState?: string
  toState?: string
  event?: string
  operator?: string
  sequenceNumber?: number
}

/** 镜像产物（含安全摘要）。 */
export interface ArtifactEventItem {
  source: 'build' | 'scan'
  event: string
  fromState?: string | null
  toState?: string | null
  operator?: string | null
  detail?: string | null
  at?: string | null
}

export interface ImageArtifactItem {
  id: string
  buildId?: string
  repository: string
  tag?: string
  digest: string
  sizeBytes?: number
  builtAt?: string
  signed: boolean
  hasSbom: boolean
  componentCount: number
  critical: number
  high: number
  medium: number
  low: number
  localAvailable?: boolean | null
}

/** 镜像产物详情（原始安全数据）。 */
export interface ImageArtifactDetail {
  id: string
  buildId?: string
  repository: string
  tag?: string
  digest: string
  sizeBytes?: number
  builtAt?: string
  sbomJson?: string
  scanJson?: string
  signature?: string
  structureScannedAt?: string
  contentScanStatus?: string
  contentScanAt?: string
  contentScanTaskId?: string | number
  contentScanError?: string
}

/** 规约校验结果。 */
export interface SpecValidation {
  valid: boolean
  errors: string[]
  warnings: string[]
}

interface RawSpec {
  id: string | number
  name: string
  description?: string
  baseImage?: string
  platforms?: string[]
  vendor?: string
  accelerator?: string
  labelsJson?: string
  specHash?: string
  createdAt?: string
  updatedAt?: string
}

interface RawSpecDetail extends RawSpec {
  specJson: string
  createdBy?: string | number
  updatedBy?: string | number
}

const normalizeSpec = (r: RawSpec): ImageSpecItem => ({
  id: String(r.id),
  name: r.name,
  description: r.description,
  baseImage: r.baseImage,
  platforms: r.platforms,
  vendor: r.vendor,
  accelerator: r.accelerator,
  labelsJson: r.labelsJson,
  specHash: r.specHash,
  createdAt: r.createdAt,
  updatedAt: r.updatedAt
})

const normalizeSpecDetail = (r: RawSpecDetail): ImageSpecDetail => ({
  ...normalizeSpec(r),
  specJson: r.specJson,
  createdBy: r.createdBy,
  updatedBy: r.updatedBy
})

/** 规约分页。 */
export async function listImageSpecs(params: PageParams & { keyword?: string; sort?: string }): Promise<PageResult<ImageSpecItem>> {
  const raw = await api.get<RawPage<RawSpec>>('/images/specs', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeSpec) }
}

/** 创建规约。 */
export async function createImageSpec(specJson: string): Promise<ImageSpecDetail> {
  return normalizeSpecDetail(await api.post<RawSpecDetail>('/images/specs', { specJson }))
}

/** 更新规约。 */
export async function updateImageSpec(id: string, specJson: string): Promise<ImageSpecDetail> {
  return normalizeSpecDetail(await api.put<RawSpecDetail>(`/images/specs/${id}`, { specJson }))
}

/** 规约关联统计（批量）。 */
export async function listSpecStats(ids: Array<string | number>): Promise<SpecStatsItem[]> {
  if (!ids.length) return []
  const raw = await api.get<Array<{ id: string | number; historyCount: number; buildCount: number; latestBuildStatus?: string | null; latestBuildAt?: string | null; latestBuildId?: string | number | null }>>(
    '/images/specs/stats', { params: { ids: ids.join(',') } })
  return (raw ?? []).map((s) => ({ ...s, id: String(s.id), latestBuildId: s.latestBuildId == null ? null : String(s.latestBuildId) }))
}

/** 规约关联构建（分页）。 */
export async function listSpecBuilds(id: string, params: PageParams = {}): Promise<PageResult<BuildTaskItem>> {
  const raw = await api.get<RawPage<BuildTaskItem>>(`/images/specs/${id}/builds`, { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map((b) => ({ ...b, id: String(b.id), specId: b.specId == null ? undefined : String(b.specId) })) }
}

/** 删除规约。 */
export async function deleteImageSpec(id: string): Promise<void> {
  await api.delete(`/images/specs/${id}`)
}

/** 校验规约。 */
export async function validateImageSpec(specJson: string): Promise<SpecValidation> {
  return api.post<SpecValidation>('/images/specs/validate', { specJson })
}

/** 基础镜像目录。 */
export async function listBaseImages(): Promise<BaseImageItem[]> {
  return api.get<BaseImageItem[]>('/images/catalog')
}

/** 提交构建。 */
export async function createBuild(body: { specId?: string; specJson?: string; nodeId?: string; source?: string; actor?: string }): Promise<BuildTaskItem> {
  const raw = await api.post<BuildTaskItem>('/images/builds', body)
  return { ...raw, id: String(raw.id), specId: raw.specId == null ? undefined : String(raw.specId) }
}

/** 构建任务各状态计数。 */
export async function listBuildStatusCounts(): Promise<Record<string, number>> {
  return api.get<Record<string, number>>('/images/builds/status-counts')
}

/** 批量取消构建任务（仅非终态）。 */
export async function cancelBuildsBatch(ids: Array<string | number>):
Promise<Array<{ id: string; result: string; reason?: string }>> {
  return api.post<Array<{ id: string; result: string; reason?: string }>>('/images/builds/cancel-batch', { ids })
}

/** 构建任务分页。 */
export async function listBuilds(params: PageParams & { status?: string; group?: string; keyword?: string; from?: number; to?: number; sort?: string }): Promise<PageResult<BuildTaskItem>> {
  const raw = await api.get<RawPage<BuildTaskItem>>('/images/builds', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map((b) => ({ ...b, id: String(b.id), specId: b.specId == null ? undefined : String(b.specId), baseImageId: b.baseImageId == null ? undefined : String(b.baseImageId) })) }
}

/** 构建详情。 */
/** 构建依赖视图。 */
export interface BuildDependencyQuery {
  baseImage?: string
  repository?: string
  digests?: string[]
  producerId?: string | number
  producerStatus?: string
}
export async function getBuildDependencies(id: string): Promise<BuildDependencyQuery> {
  return api.get<BuildDependencyQuery>(`/images/builds/${id}/dependencies`)
}

/** 规约对比（上次成功）。 */
export interface BuildSpecDiff {
  previousId?: string | number
  previousSpecJson?: string
  currentSpecJson?: string
}
export async function getBuildSpecDiff(id: string): Promise<BuildSpecDiff> {
  return api.get<BuildSpecDiff>(`/images/builds/${id}/spec-diff`)
}

/** 构建规约快照。 */
export interface BuildArtifact {
  artifactId?: string | number
  repository?: string
  tag?: string
  digest?: string
  sizeBytes?: number
  platforms?: string[]
}
/** 状态机定义。 */
export interface FlowStateItem { wire: string; type: string }
export interface FlowTransitionItem { from: string; event: string; to: string }
export interface BuildStateMachine { states: FlowStateItem[]; transitions: FlowTransitionItem[] }
export async function getBuildStateMachine(): Promise<BuildStateMachine> {
  return api.get<BuildStateMachine>('/images/builds/state-machine')
}

export async function getBuildArtifact(id: string): Promise<BuildArtifact | null> {
  return api.get<BuildArtifact | null>(`/images/builds/${id}/artifact`)
}

export async function getBuildSpec(id: string): Promise<string> {
  const r = await api.get<{ specJson?: string }>(`/images/builds/${id}/spec`)
  return r.specJson || ''
}

/** 生成的 Dockerfile。 */
export async function getBuildDockerfile(id: string): Promise<string> {
  const r = await api.get<{ dockerfile?: string }>(`/images/builds/${id}/dockerfile`)
  return r.dockerfile || ''
}

export async function getBuild(id: string): Promise<BuildTaskItem> {
  const raw = await api.get<BuildTaskItem>(`/images/builds/${id}`)
  return { ...raw, id: String(raw.id), specId: raw.specId == null ? undefined : String(raw.specId) }
}

/** 取消构建。 */
export async function cancelBuild(id: string): Promise<BuildTaskItem> {
  return getBuildResult(await api.post<BuildTaskItem>(`/images/builds/${id}/cancel`))
}

/** 重试构建。 */
export async function reviveBuild(id: string): Promise<BuildTaskItem> {
  return getBuildResult(await api.post<BuildTaskItem>(`/images/builds/${id}/revive`))
}

export async function retryBuild(id: string): Promise<BuildTaskItem> {
  return getBuildResult(await api.post<BuildTaskItem>(`/images/builds/${id}/retry`))
}

function getBuildResult(raw: BuildTaskItem): BuildTaskItem {
  return { ...raw, id: String(raw.id), specId: raw.specId == null ? undefined : String(raw.specId) }
}

/** 构建事件。 */
export async function listBuildEvents(id: string, params: PageParams = {}): Promise<PageResult<BuildEventItem>> {
  const raw = await api.get<RawPage<BuildEventItem>>(`/images/builds/${id}/events`, { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map((e) => ({ ...e, id: String(e.id), buildId: String(e.buildId) })) }
}

/** 镜像产物分页。 */
export async function listImageArtifacts(params: PageParams & { keyword?: string; sort?: string; from?: number; to?: number; buildId?: string | number; probe?: boolean } = {}): Promise<PageResult<ImageArtifactItem>> {
  const raw = await api.get<RawPage<ImageArtifactItem>>('/images/artifacts', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map((a) => ({ ...a, id: String(a.id), buildId: a.buildId == null ? undefined : String(a.buildId) })) }
}

/** 产物详情。 */
/** 按镜像引用解析产物（热点链接定位；ref=仓库[:tag]）。 */
export async function resolveImageArtifact(ref: string): Promise<{ id: string | number; repository: string; tag?: string; digest?: string }> {
  return api.get(`/images/artifacts/resolve`, { params: { ref } })
}

export async function getImageArtifact(id: string): Promise<ImageArtifactDetail> {
  const raw = await api.get<ImageArtifactDetail>(`/images/artifacts/${id}`)
  return { ...raw, id: String(raw.id), buildId: raw.buildId == null ? undefined : String(raw.buildId) }
}

/** 删除产物。 */
export async function deleteImageArtifact(id: string): Promise<void> {
  await api.delete(`/images/artifacts/${id}`)
}

/** 基础镜像（DB 源，含双路径）。 */
export interface BaseImageRecord {
  id: string
  name: string
  digest?: string
  repository?: string
  tag?: string
  sourceRef?: string
  localRef?: string
  sizeBytes?: number
  description?: string
  labelsJson?: string
  source?: string
  license?: string
  lastUpdated?: string
  platformsJson?: string
  vendor?: string
  accelerator?: string
  status: string
  category?: string
  framework?: string
  platform?: string
  recommended: boolean
  pullStatus: string
  progressDoneBytes?: number
  progressTotalBytes?: number
  catalogVersion?: string
  lockedDigest?: string
  publishedAt?: string
  localAvailable?: boolean
  localPlatforms?: string[]
  scannedAt?: string
  createdAt?: string
  updatedAt?: string
  /** 内容（安全）扫描状态：none/pending/running/succeeded/failed */
  contentScanStatus?: string
  /** 内容扫描完成时间 */
  contentScanAt?: string
  /** 内容扫描结果：scanned/flagged */
  contentScanResult?: string
  /** SBOM 构件数量 */
  componentCount?: number
  /** 安全扫描失败原因（最近一次失败） */
  contentScanError?: string
  /** 活动扫描任务 ID（pending/running） */
  contentScanTaskId?: string | number
  /** 活动扫描开始时间 */
  contentScanStartedAt?: string
  /** 是否数据制品（非容器镜像，不支持扫描） */
  artifact?: boolean
}

/** 镜像分层。 */
export interface ImageLayerItem {
  seq: number
  digest?: string
  sizeBytes?: number
  mediaType?: string
  createdBy?: string
  emptyLayer: boolean
}

/** 镜像构件。 */
export interface ImageComponentItem {
  name: string
  version?: string
  type?: string
  license?: string
  purl?: string
  source?: string
  ecosystem?: string
  category?: string
}

/** 镜像特征。 */
export interface ImageFeatureItem {
  key: string
  value?: string
  kind?: string
  source?: string
}

/** 镜像结构档案。 */
export interface ImageProfileItem {
  repository?: string
  digest?: string
  mediaType?: string
  os?: string
  architecture?: string
  variant?: string
  sizeBytes?: number
  layerCount?: number
  configJson?: string
  sourceRef?: string
  localRef?: string
  scanStatus: string
  scanner?: string
  publishedAt?: string
  scannedAt?: string
  componentCount: number
  layers: ImageLayerItem[]
}

interface RawBaseImage extends Omit<BaseImageRecord, 'id'> { id: string | number }
const normalizeBaseImage = (r: RawBaseImage): BaseImageRecord => ({ ...r, id: String(r.id) })

/** 基础镜像分页。 */
export async function listBaseImagePage(params: PageParams & { keyword?: string; category?: string }): Promise<PageResult<BaseImageRecord>> {
  const raw = await api.get<RawPage<RawBaseImage>>('/images/base-images', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeBaseImage) }
}

/** 基础镜像详情。 */
export async function getBaseImage(id: string): Promise<BaseImageRecord> {
  return normalizeBaseImage(await api.get<RawBaseImage>(`/images/base-images/${id}`))
}

/** 注册基础镜像（拉取并本地化）。 */
export async function registerBaseImage(body: { sourceRef: string; name?: string; description?: string; labelsJson?: string; vendor?: string; accelerator?: string }): Promise<BaseImageRecord> {
  return normalizeBaseImage(await api.post<RawBaseImage>('/images/base-images', body))
}

/** 重新本地化。 */
export async function mirrorBaseImage(id: string): Promise<BaseImageRecord> {
  return normalizeBaseImage(await api.post<RawBaseImage>(`/images/base-images/${id}/mirror`))
}

/** 结构检视。 */
export async function scanBaseImage(id: string): Promise<BaseImageRecord> {
  return normalizeBaseImage(await api.post<RawBaseImage>(`/images/base-images/${id}/scan`))
}

/** 触发内容扫描（构件/漏洞）。 */
export async function contentScanBaseImage(id: string): Promise<string> {
  return api.post<string>(`/images/base-images/${id}/content-scan`)
}

/** 删除基础镜像。 */
export async function deleteBaseImage(id: string): Promise<void> {
  await api.delete(`/images/base-images/${id}`)
}

/** 结构档案。 */
export async function getBaseImageProfile(id: string): Promise<ImageProfileItem> {
  return api.get<ImageProfileItem>(`/images/base-images/${id}/profile`)
}

/** 构件分页。 */
export async function listBaseImageComponents(id: string, params: PageParams & { keyword?: string } = {}): Promise<PageResult<ImageComponentItem>> {
  const raw = await api.get<RawPage<ImageComponentItem>>(`/images/base-images/${id}/components`, { params })
  return toPage(raw)
}

/** 产物结构档案。 */
export async function getArtifactProfile(id: string): Promise<ImageProfileItem> {
  return api.get<ImageProfileItem>(`/images/artifacts/${id}/profile`)
}

/** 产物构件分页。 */
export async function listArtifactComponents(id: string, params: PageParams & { keyword?: string } = {}): Promise<PageResult<ImageComponentItem>> {
  const raw = await api.get<RawPage<ImageComponentItem>>(`/images/artifacts/${id}/components`, { params })
  return toPage(raw)
}

/** 触发产物内容扫描。 */
/** 产物事件（构建+扫描合流）。 */
export async function listArtifactEvents(id: string): Promise<ArtifactEventItem[]> {
  return api.get<ArtifactEventItem[]>(`/images/artifacts/${id}/events`)
}

/** 结构分析（解析分层/配置/特征）。 */
export async function inspectArtifact(id: string): Promise<void> {
  await api.post(`/images/artifacts/${id}/inspect`)
}

/** 批量删除产物。 */
export async function deleteArtifactsBatch(ids: Array<string | number>): Promise<number> {
  return api.post<number>('/images/artifacts/delete-batch', { ids })
}

/** 批量安全扫描。 */
export async function contentScanArtifactsBatch(ids: Array<string | number>): Promise<number> {
  return api.post<number>('/images/artifacts/content-scan-batch', { ids })
}

export async function contentScanArtifact(id: string): Promise<string> {
  return api.post<string>(`/images/artifacts/${id}/content-scan`)
}

/** 规约详情。 */
export async function getImageSpec(id: string): Promise<ImageSpecDetail> {
  return normalizeSpecDetail(await api.get<RawSpecDetail>(`/images/specs/${id}`))
}

/** 拉取预览（上游 vs 当前摘要）。 */
export interface PullPreview {
  upstreamDigest?: string
  currentDigest?: string
  same: boolean
  note?: string
  /** 当前拉取状态 */
  pullStatus?: string
  /** 是否可恢复（暂停/取消/失败），可恢复时忽略 same 门控 */
  resumable?: boolean
  /** 本地是否可用（未拉取时不应提示摘要未变化） */
  localAvailable?: boolean
}

/** 拉取预览。 */
export async function pullPreviewBaseImage(id: string): Promise<PullPreview> {
  return api.get<PullPreview>(`/images/base-images/${id}/pull-preview`)
}

/** 触发单个拉取（force=true 强制重拉；返回 taskId，-1 表示未变化跳过）。 */
export async function pullBaseImage(id: string, force = false): Promise<string | number> {
  return api.post<string | number>(`/images/base-images/${id}/pull`, { force })
}

/** 暂停拉取（已完成层保留，可 retry 继续）。 */
export async function pausePullBaseImage(id: string): Promise<void> {
  await api.post(`/images/base-images/${id}/pause`)
}

/** 批量拉取（force=true 强制重拉；返回 batchId）。 */
export async function pullBaseImagesBatch(ids: string[], force = false): Promise<string> {
  return api.post<string>('/images/base-images/pull', { ids: ids.map((i) => Number(i)), force })
}

/** 批量暂停拉取。 */
export async function pauseBaseImagesBatch(ids: string[]): Promise<number> {
  return api.post<number>('/images/base-images/pause-batch', { ids: ids.map((i) => Number(i)) })
}

/** 取消拉取。 */
export async function cancelPullBaseImage(id: string): Promise<void> {
  await api.post(`/images/base-images/${id}/cancel-pull`)
}

/** 本地仓库状态。 */
export interface LocalStatus {
  available: boolean
  platforms: string[]
  publishedAt?: string
}

/** 校验基础镜像本地可用性。 */
export async function verifyLocalBaseImage(id: string): Promise<BaseImageRecord> {
  return normalizeBaseImage(await api.post<RawBaseImage>(`/images/base-images/${id}/verify-local`))
}

/** 校验产物本地可用性。 */
export async function verifyLocalArtifact(id: string): Promise<LocalStatus> {
  return api.post<LocalStatus>(`/images/artifacts/${id}/verify-local`)
}

/** 拉取任务。 */
export interface PullTaskItem {
  id: string
  baseImageId: string
  batchId?: string
  status: string
  totalBytes: number
  doneBytes: number
  errorMessage?: string
  attempts: number
  maxAttempts: number
  retryAfter?: string
  createdAt?: string
  finishedAt?: string
  /** 镜像名称（后端补充） */
  name?: string
  repository?: string
  tag?: string
  sourceRef?: string
  /** 执行实例 */
  executorId?: string
  /** 执行主机/节点 */
  executorHost?: string
}

/** 拉取过程日志条目。 */
export interface ImagePullLogItem {
  id: string
  baseImageId: string
  taskId?: string
  attempt: number
  level: string
  message: string
  /** 执行器标识 */
  source?: string
  createdAt?: string
}

/** 拉取日志（增量：afterId 之后）。 */
export async function listBaseImagePullLogs(
  id: string,
  params: { afterId?: string; limit?: number } = {}
): Promise<ImagePullLogItem[]> {
  return (await api.get<ImagePullLogItem[]>(`/images/base-images/${id}/pull-logs`, { params })) ?? []
}

/** 拉取任务列表。 */
export async function listPullTasks(params: { status?: string; batchId?: string; limit?: number } = {}): Promise<PullTaskItem[]> {
  const raw = await api.get<Array<Omit<PullTaskItem, 'id' | 'baseImageId'> & { id: string | number; baseImageId: string | number }>>('/images/base-images/pull-tasks', { params })
  return raw.map((x) => ({ ...x, id: String(x.id), baseImageId: String(x.baseImageId) }))
}

/** 重试拉取任务。 */
export async function retryPullTask(taskId: string): Promise<void> {
  await api.post(`/images/base-images/pull-tasks/${taskId}/retry`)
}

/** 批量重试任务（按任务 id）。 */
export async function retryPullTasks(ids: string[]): Promise<number> {
  return api.post<number>('/images/base-images/pull-tasks/retry', { ids: ids.map((i) => Number(i)) })
}

/** 批量暂停任务（按任务 id）。 */
export async function pausePullTasks(ids: string[]): Promise<number> {
  return api.post<number>('/images/base-images/pull-tasks/pause', { ids: ids.map((i) => Number(i)) })
}

/** 批量取消任务（按任务 id）。 */
export async function cancelPullTasks(ids: string[]): Promise<number> {
  return api.post<number>('/images/base-images/pull-tasks/cancel', { ids: ids.map((i) => Number(i)) })
}

/** 清理所选任务（hard=true 彻底删除并清日志）。 */
export async function cleanupSelectedPullTasks(ids: string[], hard = false): Promise<number> {
  return api.post<number>('/images/base-images/pull-tasks/cleanup', { ids: ids.map((i) => Number(i)), hard })
}

/** 构建器状态。 */
export interface BuilderStatus {
  nodeId: string
  mode: string
  online: boolean
  lastSeen?: string
}

/** 构建器在线列表。 */
export async function listImageBuilders(): Promise<BuilderStatus[]> {
  return api.get<BuilderStatus[]>('/images/builders')
}

/** 清理已结束拉取任务（succeeded/failed/cancelled）。 */
export async function cleanupPullTasks(hard = false): Promise<number> {
  return api.delete<number>('/images/base-images/pull-tasks', { params: { hard } })
}

/** 基础镜像特征。 */
export async function getBaseImageFeatures(id: string): Promise<ImageFeatureItem[]> {
  return (await api.get<ImageFeatureItem[]>(`/images/base-images/${id}/features`)) ?? []
}

/** 产物特征。 */
export async function getArtifactFeatures(id: string): Promise<ImageFeatureItem[]> {
  return (await api.get<ImageFeatureItem[]>(`/images/artifacts/${id}/features`)) ?? []
}

/** 按特征筛选基础镜像。 */
export async function searchBaseImagesByFeature(key: string, value?: string): Promise<BaseImageRecord[]> {
  const raw = await api.get<RawBaseImage[]>('/images/base-images/features/search', { params: { key, value } })
  return (raw ?? []).map(normalizeBaseImage)
}
/** 规约文本转换结果（JSON↔YAML + 校验）。 */
export interface SpecConvertResult {
  valid: boolean
  json?: string
  yaml?: string
  errors: string[]
  warnings: string[]
}

/** 文本转换（JSON↔YAML）并校验。 */
export async function convertImageSpec(text: string, format: 'json' | 'yaml'): Promise<SpecConvertResult> {
  return api.post<SpecConvertResult>('/images/specs/convert', { text, format })
}

/** 格式化规约文本。 */
export async function formatImageSpec(text: string, format: 'json' | 'yaml'): Promise<{ text: string; format: string }> {
  return api.post<{ text: string; format: string }>('/images/specs/format', { text, format })
}

/** 规约模板。 */
export interface SpecTemplate {
  id: string
  name: string
  description?: string
  tier: string
  tags: string[]
  specJson: string
}

/** 规约模板列表。 */
export async function listSpecTemplates(): Promise<SpecTemplate[]> {
  return (await api.get<SpecTemplate[]>('/images/spec-templates')) ?? []
}
/** 规约历史版本。 */
export interface SpecHistoryItem {
  id: string
  specId: string
  name: string
  description?: string
  labelsJson?: string
  specJson: string
  createdAt?: string
  createdBy?: string | number
}

/** 规约历史列表。 */
export async function listSpecHistory(id: string): Promise<SpecHistoryItem[]> {
  return (await api.get<SpecHistoryItem[]>(`/images/specs/${id}/history`)) ?? []
}

/** 回滚到历史版本。 */
export async function rollbackImageSpec(id: string, historyId: string): Promise<ImageSpecDetail> {
  return normalizeSpecDetail(await api.post<RawSpecDetail>(`/images/specs/${id}/rollback/${historyId}`))
}

/** 差异项。 */
export interface SpecDiffEntry { path: string; left?: string; right?: string; kind: 'added' | 'removed' | 'changed' }

/** 规约差异对比。 */
export async function diffImageSpecs(left: string, right: string): Promise<SpecDiffEntry[]> {
  return (await api.post<SpecDiffEntry[]>('/images/specs/diff', { left, right })) ?? []
}

/** 批量导入结果。 */
export interface SpecImportResult { total: number; items: Array<{ name: string; status: string; errors: string[] }> }

/** 导出规约（json|yaml 文本）。 */
export async function exportImageSpecs(format: 'json' | 'yaml' = 'yaml'): Promise<string> {
  return api.get<string>('/images/specs/export', { params: { format } })
}

/** 批量导入规约。 */
export async function importImageSpecs(text: string, dryRun = false): Promise<SpecImportResult> {
  return api.post<SpecImportResult>('/images/specs/import', { text, dryRun })
}

/** 批量迁移结果。 */
export interface SpecMigrateResult {
  total: number
  migrated: number
  invalid: number
  items: Array<{ id: string; name: string; status: string; errors: string[] }>
}

/** 批量迁移规约。 */
export async function migrateImageSpecs(dryRun = false): Promise<SpecMigrateResult> {
  return api.post<SpecMigrateResult>('/images/specs/migrate', { dryRun })
}
/** 可引用镜像目录项。 */
export interface ReferenceItem {
  kind: 'base' | 'engine' | 'artifact' | 'component' | 'flavor'
  name: string
  ref: string
  digest?: string
  platforms: string[]
  vendor?: string
  accelerator?: string
  category?: string
  recommended: boolean
}

/** 可引用镜像目录（基础镜像/产物/组件/flavor）。 */
export async function getReferenceCatalog(): Promise<ReferenceItem[]> {
  return (await api.get<ReferenceItem[]>('/images/reference-catalog')) ?? []
}

/** 单个漏洞条目。 */
export interface ImageVulnerability {
  id: string
  pkgName: string
  installedVersion?: string
  fixedVersion?: string
  severity?: string
  title?: string
}

/** 基础镜像安全扫描结果。 */
export interface BaseImageSecurity {
  status?: string
  scannedAt?: string
  componentCount?: number
  severityCounts?: Record<string, number>
  vulnerabilities: ImageVulnerability[]
}

/** 安全扫描结果（漏洞明细与统计）。 */
export async function getBaseImageSecurity(id: string): Promise<BaseImageSecurity> {
  return api.get<BaseImageSecurity>(`/images/base-images/${id}/security`)
}

/** 取消扫描任务。 */
export async function cancelScannerTask(id: string | number): Promise<void> {
  await api.post(`/images/scanner-tasks/${id}/cancel`)
}

/** 重排扫描任务。 */
export async function retryScannerTask(id: string | number): Promise<void> {
  await api.post(`/images/scanner-tasks/${id}/retry`)
}

/** 暂停/恢复扫描派发。 */
export async function setScanPaused(paused: boolean): Promise<{ paused: boolean }> {
  return api.post<{ paused: boolean }>('/images/scanner-tasks/pause', { paused })
}

/** 扫描任务项。 */
export interface ScannerTaskItem {
  id: string | number
  subjectId: string | number
  scanType: string
  status: string
  nodeId?: string
  error?: string
}

/** 扫描任务队列。 */
export async function listScannerTasks(params: { status?: string; limit?: number } = {}): Promise<ScannerTaskItem[]> {
  return api.get<ScannerTaskItem[]>('/images/scanner-tasks', { params })
}

/** 处置策略结果（M2-a；后端 Map 键为小写）。 */
export interface DispositionRow {
  disposition?: string
  critical?: number
  high?: number
  medium?: number
  low?: number
  scanstatus?: string
  waived?: boolean
  waiverreason?: string
  disposedat?: string
}

/** 产物处置结果。 */
export async function getArtifactDisposition(id: string): Promise<DispositionRow> {
  return (await api.get<DispositionRow>(`/images/artifacts/${id}/disposition`)) ?? {}
}

/** 豁免产物处置阻断。 */
export async function waiverArtifact(id: string, reason: string): Promise<void> {
  await api.post(`/images/artifacts/${id}/waiver`, { reason })
}

/** 基础镜像处置结果。 */
export async function getBaseImageDisposition(id: string): Promise<DispositionRow> {
  return (await api.get<DispositionRow>(`/images/base-images/${id}/disposition`)) ?? {}
}

/** 豁免基础镜像处置阻断。 */
export async function waiverBaseImage(id: string, reason: string): Promise<void> {
  await api.post(`/images/base-images/${id}/waiver`, { reason })
}

/** 产物索引项（M2-b）。 */
export interface ImageIndexItem {
  id: string | number
  artifactId: string | number
  role?: string
  vendor?: string
  repository?: string
  tag?: string
  digest?: string
  sizeBytes?: string | number
  disposition?: string
  critical?: number
  high?: number
  medium?: number
  low?: number
  manifestKey?: string
  sbomKey?: string
  scanKey?: string
  metaKey?: string
  builtAt?: string
}

/** 检索镜像产物索引。 */
export async function listImageIndex(params: { role?: string; tag?: string; disposition?: string; keyword?: string; page?: number; size?: number } = {}): Promise<{ items: ImageIndexItem[]; total: number }> {
  const raw = await api.get<RawPage<ImageIndexItem>>('/images/index', { params })
  const items = raw?.records ?? []
  return { items, total: Number(raw?.total ?? items.length) }
}
