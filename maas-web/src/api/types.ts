/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * API 通用类型 —— 对照规划文档 §9.9 现有接口、§4 状态模型
 *
 * 说明：后端统一响应为 { code, message, data, traceId }；分页数据字段为 records，
 * 本层归一化为 items（便于前端消费）。所有 ID 为字符串（雪花 ID，避免 JS 精度丢失）。
 */

/** 后端统一响应体 */
export interface ApiResponse<T> {
  code: number
  message: string
  data: T
  traceId?: string
}

/** 分页请求参数 */
export interface PageParams {
  page?: number
  size?: number
  keyword?: string
  sortBy?: string
  sortOrder?: 'asc' | 'desc'
}

/** 后端原始分页结构（字段 records） */
export interface RawPage<T> {
  page: number
  size: number
  total: number
  records: T[]
}

/** 前端归一化分页结构（字段 items） */
export interface PageResult<T> {
  items: T[]
  total: number
  page: number
  size: number
}

/** 归一化后端分页。 */
export function toPage<T>(raw: RawPage<T> | null | undefined): PageResult<T> {
  return {
    items: raw?.records ?? [],
    total: raw?.total ?? 0,
    page: raw?.page ?? 1,
    size: raw?.size ?? 20
  }
}

/* ---------------- 基座模型 ---------------- */

export type BaseModelStatus = 'registered' | 'available' | 'offline' | 'deprecated'

/** 变体资产汇总（可调度/待确认/阻止/隔离）。 */
export interface AssetSummary {
  total: number
  schedulable: number
  awaitingAck: number
  blocked: number
  quarantined: number
}

/** 基模变体资产。 */
export interface ModelAssetVariant {
  id: string
  baseModelId: string
  revision: string
  variant: string
  storagePrefix?: string
  /** 变体入口文件相对路径（单文件权重） */
  entryPath?: string
  /** 变体入口文件 sha256 */
  entryDigest?: string
  /** 变体入口下载 URI（prefix + entryPath） */
  downloadUri?: string | null
  /** 可读变体名 */
  displayName?: string
  /** base / adapter / component / auxiliary / other */
  assetKind?: string
  /** 是否推荐作为完整基模 */
  recommended?: boolean
  sizeBytes?: number
  status: string
  disposition?: string | null
  /** 变体角色：model=可独立部署；component=管线子组件（默认不可单独调度） */
  role?: string | null
  schedulable: boolean
  awaitingAck: boolean
  ackedAt?: string
  ackedBy?: string | number
  ackNote?: string
  architecture?: string | null
  quantization?: string | null
  license?: string | null
  provenance?: string | null
  compatibility?: string | null
  security?: string | null
  reportUri?: string
  errorMessage?: string
  /** 非 ready 主原因 JSON（后端 toVariant） */
  reason?: string | null
}

export interface PullTaskBrief {
  id: string
  status: PullTaskStatus
  progress: number
  downloadedBytes?: number
  totalBytes?: number
  reusedBytes?: number
  completedFiles?: number
  totalFiles?: number
  startedAt?: string
  errorMessage?: string
  finishedAt?: string
  retryCount?: number
}

export interface BaseModel {
  id: string
  name: string
  family?: string
  parameterScale?: string
  source?: string
  sourceRepoId?: string
  weightFormat?: string
  /** 模态: text/image/audio/video/multimodal */
  modality?: string
  /** 任务类型（HF pipeline_tag） */
  taskType?: string
  /** 变体大小范围（字节，含组件） */
  variantSizeMin?: number
  variantSizeMax?: number
  sizeBytes?: number
  status: BaseModelStatus
  latestPullTask?: PullTaskBrief
  assetSummary?: AssetSummary
  updatedAt?: string
  // 详情额外字段
  provider?: string
  parameterCount?: number
  contextLength?: number
  numLayers?: number
  numKvHeads?: number
  headDim?: number
  hiddenSize?: number
  tokenizer?: string
  chatTemplate?: string
  license?: string
  commercialOk?: boolean
  quantization?: string
  quantBits?: string
  version?: string
  mirror?: string
  tags?: string[]
  description?: string
  modelUri?: string
  checksum?: string
  createdAt?: string
}

/** 后端原始基座模型结构。 */
export interface RawBaseModel {
  id: string | number
  name: string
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
  chatTemplate?: string
  quantFormat?: string
  quantBits?: string
  weightFormat?: string
  modelUri?: string
  sizeBytes?: number
  checksum?: string
  source?: string
  sourceRepoId?: string
  sourceRevision?: string
  mirrorEndpoint?: string
  modality?: string
  taskType?: string
  variantSizeMin?: number
  variantSizeMax?: number
  tags?: string[]
  status: string
  description?: string
  createdAt?: string
  updatedAt?: string
  assetSummary?: {
    total?: number
    schedulable?: number
    awaitingAck?: number
    blocked?: number
    quarantined?: number
  }
  latestPullTask?: {
    taskId: string | number
    status: string
    progress?: number
    downloadedBytes?: number
    totalBytes?: number
    reusedBytes?: number
    completedFiles?: number
    totalFiles?: number
    startedAt?: string
    errorMessage?: string
    finishedAt?: string
    retryCount?: number
  }
}

/** 后端基座模型 → 前端基座模型。 */
export function normalizeBaseModel(raw: RawBaseModel): BaseModel {
  return {
    id: String(raw.id),
    name: raw.name,
    family: raw.family,
    parameterScale: raw.parameterScale,
    source: raw.source,
    sourceRepoId: raw.sourceRepoId,
    weightFormat: raw.weightFormat,
    modality: raw.modality,
    taskType: raw.taskType,
    variantSizeMin: raw.variantSizeMin,
    variantSizeMax: raw.variantSizeMax,
    sizeBytes: raw.sizeBytes,
    quantBits: raw.quantBits,
    status: raw.status as BaseModelStatus,
    updatedAt: raw.updatedAt,
    provider: raw.provider,
    parameterCount: raw.parameterCount,
    contextLength: raw.contextLength,
    numLayers: raw.numLayers,
    numKvHeads: raw.numKvHeads,
    headDim: raw.headDim,
    hiddenSize: raw.hiddenSize,
    tokenizer: raw.tokenizer,
    chatTemplate: raw.chatTemplate,
    license: raw.licenseType,
    commercialOk: raw.licenseCommercialOk,
    quantization: raw.quantFormat,
    version: raw.sourceRevision,
    mirror: raw.mirrorEndpoint,
    tags: raw.tags,
    description: raw.description,
    modelUri: raw.modelUri,
    checksum: raw.checksum,
    createdAt: raw.createdAt,
    assetSummary: raw.assetSummary
      ? {
          total: raw.assetSummary.total ?? 0,
          schedulable: raw.assetSummary.schedulable ?? 0,
          awaitingAck: raw.assetSummary.awaitingAck ?? 0,
          blocked: raw.assetSummary.blocked ?? 0,
          quarantined: raw.assetSummary.quarantined ?? 0
        }
      : undefined,
    latestPullTask: raw.latestPullTask
      ? {
          id: String(raw.latestPullTask.taskId),
          status: raw.latestPullTask.status as PullTaskStatus,
          progress: raw.latestPullTask.progress ?? 0,
          downloadedBytes: raw.latestPullTask.downloadedBytes ?? 0,
          totalBytes: raw.latestPullTask.totalBytes ?? 0,
          reusedBytes: raw.latestPullTask.reusedBytes ?? 0,
          completedFiles: raw.latestPullTask.completedFiles,
          totalFiles: raw.latestPullTask.totalFiles,
          startedAt: raw.latestPullTask.startedAt,
          errorMessage: raw.latestPullTask.errorMessage,
          finishedAt: raw.latestPullTask.finishedAt,
          retryCount: raw.latestPullTask.retryCount
        }
      : undefined
  }
}

/* ---------------- 拉取任务 ---------------- */

export type PullTaskStatus =
  | 'pending'
  | 'running'
  | 'succeeded'
  | 'failed'
  | 'cancelled'
  | 'abandoned'
  | 'paused'

export interface TaskEvent {
  timestamp: string
  phase: string
  message: string
}

export interface TaskFile {
  filename: string
  size: number
  status: 'pending' | 'downloading' | 'completed' | 'skipped'
  downloadedBytes?: number
}

export interface PullTask {
  id: string
  baseModelId: string
  baseModelName?: string
  source: string
  repoId: string
  revision?: string
  status: PullTaskStatus
  progress: number
  downloadedBytes: number
  totalBytes: number
  reusedBytes?: number
  completedFiles: number
  totalFiles: number
  createdAt?: string
  startedAt?: string
  finishedAt?: string
  errorMessage?: string
  outputUri?: string
  retryCount?: number
  speed?: number
  eta?: number
  events?: TaskEvent[]
  files?: TaskFile[]
}

/** 后端原始拉取任务结构（字段 taskId）。 */
export interface RawPullTask {
  taskId: string | number
  baseModelId: string | number
  modelName?: string
  source?: string
  repoId?: string
  revision?: string
  status: string
  progress?: number
  downloadedBytes?: number
  totalBytes?: number
  reusedBytes?: number
  completedFiles?: number
  totalFiles?: number
  outputUri?: string
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
  retryCount?: number
}

/** 后端拉取任务 → 前端拉取任务。 */
export function normalizePullTask(raw: RawPullTask): PullTask {
  return {
    id: String(raw.taskId),
    baseModelId: String(raw.baseModelId),
    baseModelName: raw.modelName,
    source: raw.source ?? '',
    repoId: raw.repoId ?? '',
    revision: raw.revision,
    status: raw.status as PullTaskStatus,
    progress: raw.progress ?? 0,
    downloadedBytes: raw.downloadedBytes ?? 0,
    totalBytes: raw.totalBytes ?? 0,
    reusedBytes: raw.reusedBytes ?? 0,
    completedFiles: raw.completedFiles ?? 0,
    totalFiles: raw.totalFiles ?? 0,
    createdAt: raw.createdAt,
    startedAt: raw.startedAt,
    finishedAt: raw.finishedAt,
    errorMessage: raw.errorMessage,
    outputUri: raw.outputUri,
    retryCount: raw.retryCount
  }
}

/* ---------------- 节点 ---------------- */

export type RuntimeNodeType = 'puller' | 'trainer' | 'server' | 'compressor' | 'dataset-importer'

export interface RuntimeNode {
  nodeId: string
  runtimeType: RuntimeNodeType
  online: boolean
  tenantId: string
  connectedAt?: string
  lastHeartbeatAt?: string
  backends: string[]
}

/** 后端原始节点结构（runtimeType 形如 model-puller）。 */
export interface RawRuntimeNode {
  nodeId: string
  runtimeType: string
  online: boolean
  tenantId: string | number
  connectedAt?: string
  lastHeartbeatAt?: string
  backends?: string[]
}

/** model-puller → puller（与前端类型对齐）。 */
function normalizeNodeType(value: string): RuntimeNodeType {
  const short = value.replace('model-', '').replace('compression', 'compressor')
  return short as RuntimeNodeType
}

/** 后端节点 → 前端节点。 */
export function normalizeNode(raw: RawRuntimeNode): RuntimeNode {
  return {
    nodeId: raw.nodeId,
    runtimeType: normalizeNodeType(raw.runtimeType),
    online: raw.online,
    tenantId: String(raw.tenantId),
    connectedAt: raw.connectedAt,
    lastHeartbeatAt: raw.lastHeartbeatAt,
    backends: raw.backends ?? []
  }
}

/* ---------------- 请求体 ---------------- */

export interface PullRequest {
  /** 来源 hf/modelscope */
  source?: 'hf' | 'modelscope'
  repoId?: string
  revision?: string
  /** 文件通配符列表，为空=全量 */
  files?: string[]
  /** 排除通配符列表 */
  excludePatterns?: string[]
  /** 来源端点覆盖（ModelScope 可空） */
  endpoint?: string
  /** Token 的 Secret 引用名 */
  secretRef?: string
  /** 指定拉取器节点 ID（空=自动分配） */
  pullerNodeId?: string
  /** 任务总超时秒数 */
  timeoutSeconds?: number
}

/* ---------------- 数据集 ---------------- */

/** UI 统一状态（由后端 wire 归一化，见 uiDatasetStatus）。 */
export type DatasetStatus = 'registered' | 'syncing' | 'ready' | 'failed' | 'archived'

/** 数据用途（与训练任务类型正交）。 */
export type DatasetPurpose =
  | 'source'
  | 'training'
  | 'calibration'
  | 'golden'
  | 'fidelity'
  | 'knowledge'
  | 'regression'
  | 'safety'
  | 'test-fixture'

/** 数据集来源。 */
export type DatasetSource = 'huggingface' | 'modelscope' | 'http' | 'host' | 'sftp' | 'local' | 'oss' | 'other'

/** 数据类型（模态）。 */
export type DataType = 'text' | 'multimodal' | 'audio' | 'image' | 'tabular' | 'robot' | 'other'

export interface DatasetImportTaskBrief {
  id: string
  status: ImportTaskStatus
  progress: number
  downloadedBytes: number
  totalBytes: number
  reusedBytes: number
  completedFiles: number
  totalFiles: number
  startedAt?: string
  finishedAt?: string
  updatedAt?: string
}

export interface Dataset {
  id: string
  assetId?: string
  name: string
  displayName?: string
  source: DatasetSource
  repoId?: string
  dataType: DataType
  /** 文件格式：jsonl/csv/parquet */
  format?: string
  taskType?: string
  purpose?: DatasetPurpose
  leakageGroup?: string
  releaseStatus?: string
  releasedAt?: string
  manifestChecksum?: string
  frozenAt?: string
  scanDisposition?: string
  sizeBytes: number
  status: DatasetStatus
  /** 业务版本号（后端每个版本为一行） */
  version?: number
  isLatest?: boolean
  /** 版本总数 / 文件数 / 样本数（fileCount 后端暂缺） */
  versionCount: number
  sampleCount: number
  fileCount?: number
  license?: string
  description?: string
  tags?: string[]
  /** 溯源（来源/派生/方法），解析自 provenanceJson */
  provenance?: Record<string, unknown>
  storageUri?: string
  checksum?: string
  createdAt?: string
  updatedAt?: string
  latestImportTask?: DatasetImportTaskBrief
}

export interface DatasetVersion {
  id: string
  datasetId: string
  /** 展示版本号：v{n} */
  version: string
  versionNo: number
  isLatest: boolean
  status: DatasetStatus
  fileCount?: number
  sampleCount: number
  sizeBytes: number
  importedAt?: string
  note?: string
}

/** 后端原始数据集结构（一个版本一行）。 */
export interface RawDataset {
  id: string | number
  assetId?: string | number
  name: string
  displayName?: string
  taskType?: string
  purpose?: string
  leakageGroup?: string
  releaseStatus?: string
  releasedAt?: string
  manifestChecksum?: string
  frozenAt?: string
  scanStatus?: string
  scanDisposition?: string
  modality?: string
  format?: string
  schemaJson?: string
  version?: number
  isLatest?: boolean
  storageUri?: string
  rowCount?: number | string
  sizeBytes?: number | string
  checksum?: string
  labelStudioProjectId?: string | number
  annotationStatus?: string
  status: string
  origin?: string
  /** 最近一次导入的仓库 ID（后端从导入任务补全） */
  repoId?: string
  /** 最近一次导入任务摘要（列表/详情展示进度） */
  latestImportTask?: RawImportTaskBrief
  description?: string
  provenanceJson?: string
  splitJson?: string
  statsJson?: string
  licenseJson?: string
  tags?: string[]
  createdAt?: string
  updatedAt?: string
}

/** 后端原始导入任务摘要（列表内嵌）。 */
export interface RawImportTaskBrief {
  taskId: string | number
  status: string
  progress?: number
  downloadedBytes?: number | string
  totalBytes?: number | string
  reusedBytes?: number | string
  completedFiles?: number
  totalFiles?: number
  startedAt?: string
  finishedAt?: string
  updatedAt?: string
}

/** 后端导入任务摘要 → 前端。 */
export function normalizeImportTaskBrief(raw: RawImportTaskBrief): DatasetImportTaskBrief {
  return {
    id: String(raw.taskId),
    status: raw.status as ImportTaskStatus,
    progress: raw.progress ?? 0,
    downloadedBytes: Number(raw.downloadedBytes ?? 0),
    totalBytes: Number(raw.totalBytes ?? 0),
    reusedBytes: Number(raw.reusedBytes ?? 0),
    completedFiles: raw.completedFiles ?? 0,
    totalFiles: raw.totalFiles ?? 0,
    startedAt: raw.startedAt,
    finishedAt: raw.finishedAt,
    updatedAt: raw.updatedAt
  }
}

/** 后端状态 wire → UI 状态。 */
export function uiDatasetStatus(wire: string): DatasetStatus {
  switch (wire) {
    case 'created':
      return 'registered'
    case 'uploading':
    case 'validating':
      return 'syncing'
    case 'available':
      return 'ready'
    case 'invalid':
      return 'failed'
    case 'archived':
      return 'archived'
    default:
      return 'registered'
  }
}

/** 后端 origin → UI 来源。 */
function uiDatasetSource(origin?: string): DatasetSource {
  switch (origin) {
    // 现行来源（注册时直接透传）
    case 'huggingface':
    case 'hf':
      return 'huggingface'
    case 'modelscope':
      return 'modelscope'
    case 'http':
    case 'https':
    case 'url':
      return 'http'
    case 'host':
    case 'path':
      return 'host'
    case 'sftp':
    case 'ssh':
      return 'sftp'
    case 'local':
      return 'local'
    case 'oss':
      return 'oss'
    // 历史兼容（早期注册把 HF/MS 记为 upload、OSS 记为 import）
    case 'upload':
      return 'local'
    case 'import':
      return 'oss'
    default:
      return 'other'
  }
}

/** 后端 modality → UI 数据类型。 */
function uiDataType(modality?: string): DataType {
  switch (modality) {
    case 'text':
      return 'text'
    case 'multi':
    case 'multimodal':
      return 'multimodal'
    case 'audio':
      return 'audio'
    case 'image':
      return 'image'
    case 'tabular':
      return 'tabular'
    case 'robot':
      return 'robot'
    default:
      // 后端 modality 常为空，默认按文本处理
      return 'text'
  }
}

/** 后端数据集行 → 前端 Dataset。 */
/** 安全解析 JSON 字符串为对象，失败返回 undefined。 */
function safeJson(text: string): Record<string, unknown> | undefined {
  try {
    const v = JSON.parse(text)
    return v && typeof v === 'object' ? (v as Record<string, unknown>) : undefined
  } catch {
    return undefined
  }
}

/** licenseJson（字符串或 JSON 对象）→ 展示文本。 */
function uiDatasetLicense(value: string): string {
  try {
    const parsed = JSON.parse(value)
    if (typeof parsed === 'string') return parsed
    if (parsed && typeof parsed === 'object') {
      const obj = parsed as Record<string, unknown>
      for (const key of ['declared', 'license', 'name', 'spdxId']) {
        const value = obj[key]
        if (typeof value === 'string' && value.trim()) return value
      }
    }
  } catch {
    // 非 JSON 直接展示原文
  }
  return value
}

export function normalizeDataset(raw: RawDataset, versionCount = 1): Dataset {
  return {
    id: String(raw.id),
    assetId: raw.assetId == null ? undefined : String(raw.assetId),
    name: raw.name,
    displayName: raw.displayName,
    source: uiDatasetSource(raw.origin),
    repoId: raw.repoId,
    dataType: uiDataType(raw.modality),
    format: raw.format,
    taskType: raw.taskType,
    purpose: raw.purpose as DatasetPurpose | undefined,
    leakageGroup: raw.leakageGroup,
    releaseStatus: raw.releaseStatus,
    releasedAt: raw.releasedAt,
    manifestChecksum: raw.manifestChecksum,
    frozenAt: raw.frozenAt,
    scanDisposition: raw.scanDisposition,
    sizeBytes: Number(raw.sizeBytes ?? 0),
    status: uiDatasetStatus(raw.status),
    version: raw.version,
    isLatest: raw.isLatest,
    versionCount,
    sampleCount: Number(raw.rowCount ?? 0),
    description: raw.description,
    license: raw.licenseJson ? uiDatasetLicense(raw.licenseJson) : undefined,
    tags: raw.tags,
    provenance: raw.provenanceJson ? safeJson(raw.provenanceJson) : undefined,
    storageUri: raw.storageUri,
    checksum: raw.checksum,
    createdAt: raw.createdAt,
    updatedAt: raw.updatedAt,
    latestImportTask: raw.latestImportTask
      ? normalizeImportTaskBrief(raw.latestImportTask)
      : undefined
  }
}

/** 后端数据集行 → 前端 DatasetVersion。 */
export function normalizeDatasetVersion(raw: RawDataset): DatasetVersion {
  const no = Number(raw.version ?? 1)
  return {
    id: String(raw.id),
    datasetId: String(raw.id),
    version: `v${no}`,
    versionNo: no,
    isLatest: raw.isLatest ?? false,
    status: uiDatasetStatus(raw.status),
    sampleCount: Number(raw.rowCount ?? 0),
    sizeBytes: Number(raw.sizeBytes ?? 0),
    importedAt: raw.updatedAt ?? raw.createdAt,
    note: raw.description
  }
}

/* ---------------- 数据集导入任务 / 文件 ---------------- */

export type ImportTaskStatus = 'pending' | 'running' | 'paused' | 'succeeded' | 'failed' | 'cancelled' | 'abandoned'

export interface DatasetImportTask {
  id: string
  datasetId: string
  source: string
  repoId?: string
  revision?: string
  status: ImportTaskStatus
  progress: number
  downloadedBytes: number
  totalBytes: number
  reusedBytes: number
  completedFiles: number
  totalFiles: number
  outputUri?: string
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
}

/** 后端原始导入任务结构（字段 taskId，长整型为字符串）。 */
export interface RawImportTask {
  taskId: string | number
  datasetId: string | number
  source?: string
  repoId?: string
  revision?: string
  status: string
  progress?: number
  downloadedBytes?: number | string
  totalBytes?: number | string
  reusedBytes?: number | string
  completedFiles?: number
  totalFiles?: number
  outputUri?: string
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
}

/** 后端导入任务 → 前端。 */
export function normalizeImportTask(raw: RawImportTask): DatasetImportTask {
  return {
    id: String(raw.taskId),
    datasetId: String(raw.datasetId),
    source: raw.source ?? 'hf',
    repoId: raw.repoId,
    revision: raw.revision,
    status: raw.status as ImportTaskStatus,
    progress: raw.progress ?? 0,
    downloadedBytes: Number(raw.downloadedBytes ?? 0),
    totalBytes: Number(raw.totalBytes ?? 0),
    reusedBytes: Number(raw.reusedBytes ?? 0),
    completedFiles: raw.completedFiles ?? 0,
    totalFiles: raw.totalFiles ?? 0,
    outputUri: raw.outputUri,
    errorMessage: raw.errorMessage,
    startedAt: raw.startedAt,
    finishedAt: raw.finishedAt,
    createdAt: raw.createdAt
  }
}

/** 数据集文件（来自导入产物清单）。 */
export interface DatasetFile {
  name?: string
  path: string
  size: number
  /** 最后修改时间（ISO-8601，可空） */
  modifiedAt?: string | null
}

/* ---------------- 训练任务 ---------------- */

export type TrainingMethod = 'lora' | 'qlora' | 'full' | 'dpo' | 'pretrain'

export type TrainingStatus =
  | 'pending'
  | 'queued'
  | 'running'
  | 'paused'
  | 'succeeded'
  | 'failed'
  | 'cancelled'
  | 'abandoned'

export interface TrainingJob {
  id: string
  name: string
  baseModelId: string
  datasetId: string
  method: TrainingMethod
  configJson?: string
  priority?: number
  resourcePool?: string
  gpuType?: string
  gpuCount?: number
  nodeCount?: number
  engineJobId?: string
  outputArtifactId?: string
  progress: number
  metricsJson?: string
  mode?: string
  containerized?: boolean
  trainerId?: string
  runtimeImage?: string
  imageOverride?: string
  retryCount?: number
  maxRetries?: number
  autoRetry?: boolean
  checkpointPath?: string
  heartbeatSeconds?: number
  precision?: string
  status: TrainingStatus
  errorMessage?: string
  /** 指定计算节点（编辑预填）。 */
  targetNodeId?: string
  /** 任务描述（向导字段）。 */
  description?: string
  /** 任务标签（向导字段）。 */
  tags?: string[]
  /** 基座模型变体 key（向导字段）。 */
  baseModelVariant?: string
  /** 验证集数据集 ID（向导字段）。 */
  validationDatasetId?: string
  /** 测试集数据集 ID（向导字段）。 */
  testDatasetId?: string
  /** 训练集子集 ID（dataset_subset.id，可空=整份）。 */
  trainSubsetId?: string
  /** 验证集子集 ID（dataset_subset.id，可空）。 */
  validationSubsetId?: string
  /** 测试集子集 ID（dataset_subset.id，可空）。 */
  testSubsetId?: string
  /** 训练版本 split。 */
  trainSplit?: string
  /** 验证集 split。 */
  validationSplit?: string
  /** 测试集 split。 */
  testSplit?: string
  /** 输出产物名（向导字段）。 */
  outputName?: string
  /** 输出尾部子路径（向导字段）。 */
  outputPath?: string
  submittedAt?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
  updatedAt?: string
}

/** 后端原始训练任务结构（长整型为字符串）。 */
export interface RawTrainingJob {
  id: string | number
  name: string
  baseModelId: string | number
  datasetId: string | number
  method?: string
  configJson?: string
  priority?: number
  resourcePool?: string
  gpuType?: string
  gpuCount?: number
  nodeCount?: number
  engineJobId?: string
  outputArtifactId?: string | number
  progress?: number
  metricsJson?: string
  mode?: string
  containerized?: boolean
  trainerId?: string
  runtimeImage?: string
  imageOverride?: string
  retryCount?: number
  maxRetries?: number
  autoRetry?: boolean
  checkpointPath?: string
  heartbeatSeconds?: number
  precision?: string
  status: string
  errorMessage?: string
  targetNodeId?: string
  description?: string
  tags?: string[]
  baseModelVariant?: string
  validationDatasetId?: string | number | null
  testDatasetId?: string | number | null
  trainSubsetId?: string | number | null
  validationSubsetId?: string | number | null
  testSubsetId?: string | number | null
  trainSplit?: string | null
  validationSplit?: string | null
  testSplit?: string | null
  outputName?: string
  outputPath?: string
  submittedAt?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
  updatedAt?: string
}

/** 后端训练任务 → 前端。 */
export function normalizeTrainingJob(raw: RawTrainingJob): TrainingJob {
  return {
    id: String(raw.id),
    name: raw.name,
    baseModelId: String(raw.baseModelId),
    datasetId: String(raw.datasetId),
    method: (raw.method ?? 'lora') as TrainingMethod,
    configJson: raw.configJson,
    priority: raw.priority,
    resourcePool: raw.resourcePool,
    gpuType: raw.gpuType,
    gpuCount: raw.gpuCount,
    nodeCount: raw.nodeCount,
    engineJobId: raw.engineJobId,
    outputArtifactId: raw.outputArtifactId == null ? undefined : String(raw.outputArtifactId),
    progress: raw.progress ?? 0,
    metricsJson: raw.metricsJson,
    mode: raw.mode,
    containerized: raw.containerized,
    trainerId: raw.trainerId,
    runtimeImage: raw.runtimeImage,
    imageOverride: raw.imageOverride,
    retryCount: raw.retryCount,
    maxRetries: raw.maxRetries,
    autoRetry: raw.autoRetry,
    checkpointPath: raw.checkpointPath,
    heartbeatSeconds: raw.heartbeatSeconds,
    precision: raw.precision,
    status: raw.status as TrainingStatus,
    errorMessage: raw.errorMessage,
    targetNodeId: raw.targetNodeId,
    description: raw.description,
    tags: raw.tags,
    baseModelVariant: raw.baseModelVariant,
    validationDatasetId: raw.validationDatasetId == null ? undefined : String(raw.validationDatasetId),
    testDatasetId: raw.testDatasetId == null ? undefined : String(raw.testDatasetId),
    trainSubsetId: raw.trainSubsetId == null ? undefined : String(raw.trainSubsetId),
    validationSubsetId: raw.validationSubsetId == null ? undefined : String(raw.validationSubsetId),
    testSubsetId: raw.testSubsetId == null ? undefined : String(raw.testSubsetId),
    trainSplit: raw.trainSplit ?? undefined,
    validationSplit: raw.validationSplit ?? undefined,
    testSplit: raw.testSplit ?? undefined,
    outputName: raw.outputName,
    outputPath: raw.outputPath,
    submittedAt: raw.submittedAt,
    startedAt: raw.startedAt,
    finishedAt: raw.finishedAt,
    createdAt: raw.createdAt,
    updatedAt: raw.updatedAt
  }
}

/* ---------------- 推理实例 ---------------- */

export type InferenceEngine = 'vllm' | 'llama-cpp' | 'tgi' | 'ollama' | 'transformers'

export type InferenceStatus =
  | 'creating'
  | 'deploying'
  | 'running'
  | 'upgrading'
  | 'degraded'
  | 'failed'
  | 'stopped'

export interface InferenceInstance {
  id: string
  name: string
  artifactId?: string
  baseModelId?: string
  engine: InferenceEngine
  precision?: string
  device?: string
  maxLoras?: number
  maxLoraRank?: number
  loraName?: string
  deploymentType?: string
  endpointUrl?: string
  publicEndpointUrl?: string
  nodeName?: string
  apiKeyPrefix?: string
  apiKeyOnce?: string
  apiKeyCreatedAt?: string
  apiKeyRevokedAt?: string
  authMode?: string
  authDisabledUntil?: string
  openaiCompatible?: boolean
  replicas?: number
  gpuType?: string
  gpuCount?: number
  configJson?: string
  healthStatus?: string
  lastHealthAt?: string
  status: InferenceStatus
  errorMessage?: string
  startedAt?: string
  stoppedAt?: string
  createdAt?: string
  updatedAt?: string
}

/** 后端原始推理实例结构（长整型为字符串）。 */
export interface RawInferenceInstance {
  id: string | number
  name: string
  artifactId?: string | number | null
  baseModelId?: string | number
  engine?: string
  precision?: string
  device?: string
  maxLoras?: number
  maxLoraRank?: number
  loraName?: string
  deploymentType?: string
  endpointUrl?: string
  publicEndpointUrl?: string
  nodeName?: string
  apiKeyPrefix?: string
  apiKeyOnce?: string
  apiKeyCreatedAt?: string
  apiKeyRevokedAt?: string
  authMode?: string
  authDisabledUntil?: string
  openaiCompatible?: boolean
  replicas?: number
  gpuType?: string
  gpuCount?: number
  configJson?: string
  healthStatus?: string
  lastHealthAt?: string
  status: string
  errorMessage?: string
  startedAt?: string
  stoppedAt?: string
  createdAt?: string
  updatedAt?: string
}

/** 后端推理实例 → 前端。 */
export function normalizeInferenceInstance(raw: RawInferenceInstance): InferenceInstance {
  return {
    id: String(raw.id),
    name: raw.name,
    artifactId: raw.artifactId == null ? undefined : String(raw.artifactId),
    baseModelId: raw.baseModelId == null ? undefined : String(raw.baseModelId),
    engine: (raw.engine ?? 'ollama') as InferenceEngine,
    precision: raw.precision,
    device: raw.device,
    maxLoras: raw.maxLoras,
    maxLoraRank: raw.maxLoraRank,
    loraName: raw.loraName,
    deploymentType: raw.deploymentType,
    endpointUrl: raw.endpointUrl,
    publicEndpointUrl: raw.publicEndpointUrl || raw.endpointUrl,
    nodeName: raw.nodeName,
    apiKeyPrefix: raw.apiKeyPrefix,
    apiKeyOnce: raw.apiKeyOnce,
    apiKeyCreatedAt: raw.apiKeyCreatedAt,
    apiKeyRevokedAt: raw.apiKeyRevokedAt,
    authMode: raw.authMode,
    authDisabledUntil: raw.authDisabledUntil,
    openaiCompatible: raw.openaiCompatible,
    replicas: raw.replicas,
    gpuType: raw.gpuType,
    gpuCount: raw.gpuCount,
    configJson: raw.configJson,
    healthStatus: raw.healthStatus,
    lastHealthAt: raw.lastHealthAt,
    status: raw.status as InferenceStatus,
    errorMessage: raw.errorMessage,
    startedAt: raw.startedAt,
    stoppedAt: raw.stoppedAt,
    createdAt: raw.createdAt,
    updatedAt: raw.updatedAt
  }
}

/** 解析推理实例 configJson（失败返回空对象）。 */
export function parseInferenceConfig(configJson?: string): Record<string, unknown> {
  if (!configJson) return {}
  try {
    const parsed = JSON.parse(configJson)
    return parsed && typeof parsed === 'object' ? (parsed as Record<string, unknown>) : {}
  } catch {
    return {}
  }
}

/* ---------------- 模型评测 ---------------- */

/** 评测任务状态。 */
export type EvalStatus = 'pending' | 'running' | 'succeeded' | 'failed' | 'cancelled'

/** 评测类型。 */
export type EvalType = 'auto' | 'human' | 'ab' | 'regression'

/** 打分方法。 */
export type EvalMethod = 'exact' | 'contains' | 'choice'

/** 金标集状态。 */
export type EvalSetStatus = 'active' | 'archived'

/** 金标集。 */
export interface EvalSet {
  id: string
  code: string
  name: string
  taskType?: string
  version?: number
  rowCount?: number
  datasetId?: string
  storageUri: string
  checksum?: string
  status: EvalSetStatus
  createdAt?: string
  updatedAt?: string
}

/** 后端原始金标集结构。 */
export interface RawEvalSet {
  id: string | number
  code: string
  name: string
  taskType?: string
  version?: number
  rowCount?: number
  datasetId?: string | number
  storageUri: string
  checksum?: string
  status?: string
  createdAt?: string
  updatedAt?: string
}

/** 后端金标集 → 前端。 */
export function normalizeEvalSet(raw: RawEvalSet): EvalSet {
  return {
    id: String(raw.id),
    code: raw.code,
    name: raw.name,
    taskType: raw.taskType,
    version: raw.version,
    rowCount: raw.rowCount,
    datasetId: raw.datasetId == null ? undefined : String(raw.datasetId),
    storageUri: raw.storageUri,
    checksum: raw.checksum,
    status: (raw.status ?? 'active') as EvalSetStatus,
    createdAt: raw.createdAt,
    updatedAt: raw.updatedAt
  }
}

/** 评测指标（metricsResultJson 解析结果）。 */
export interface EvalMetrics {
  total?: number
  hits?: number
  method?: EvalMethod
  threshold?: number
}

/** 评测任务。 */
export interface EvalTask {
  id: string
  name: string
  artifactId: string
  /** 在线评测推理实例 ID（离线评测可为空）。 */
  inferenceInstanceId?: string
  evalSetId: string
  evalType: EvalType
  metricsConfigJson?: string
  metricsResultJson?: string
  score?: number
  gatePassed?: boolean
  status: EvalStatus
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
}

/** 后端原始评测任务结构。 */
export interface RawEvalTask {
  id: string | number
  name: string
  artifactId: string | number
  inferenceInstanceId: string | number
  evalSetId: string | number
  evalType?: string
  metricsConfigJson?: string
  metricsResultJson?: string
  score?: number | string
  gatePassed?: boolean
  status: string
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
}

/** 后端评测任务 → 前端。 */
export function normalizeEvalTask(raw: RawEvalTask): EvalTask {
  return {
    id: String(raw.id),
    name: raw.name,
    artifactId: String(raw.artifactId),
    inferenceInstanceId: raw.inferenceInstanceId == null ? undefined : String(raw.inferenceInstanceId),
    evalSetId: String(raw.evalSetId),
    evalType: (raw.evalType ?? 'auto') as EvalType,
    metricsConfigJson: raw.metricsConfigJson,
    metricsResultJson: raw.metricsResultJson,
    score: raw.score == null ? undefined : Number(raw.score),
    gatePassed: raw.gatePassed,
    status: raw.status as EvalStatus,
    errorMessage: raw.errorMessage,
    startedAt: raw.startedAt,
    finishedAt: raw.finishedAt,
    createdAt: raw.createdAt
  }
}

/** 解析评测任务 metricsResultJson（失败返回空对象）。 */
export function parseEvalMetrics(json?: string): EvalMetrics {
  if (!json) return {}
  try {
    const parsed = JSON.parse(json) as Record<string, unknown>
    return {
      total: parsed.total == null ? undefined : Number(parsed.total),
      hits: parsed.hits == null ? undefined : Number(parsed.hits),
      method: parsed.method == null ? undefined : (String(parsed.method) as EvalMethod),
      threshold: parsed.threshold == null ? undefined : Number(parsed.threshold)
    }
  } catch {
    return {}
  }
}

/* ---------------- 模型压缩 ---------------- */

/** 压缩方法。 */
export type CompressMethod = 'awq' | 'gptq' | 'prune' | 'distill' | 'gguf'

/** 目标量化精度。 */
export type TargetQuant = 'int4' | 'int8' | 'fp16' | 'q4_k_m'

/** 压缩任务状态。 */
export type CompressStatus = 'pending' | 'queued' | 'running' | 'succeeded' | 'failed' | 'cancelled'

/** 压缩任务。 */
export interface CompressionJob {
  id: string
  name: string
  sourceModelId?: string
  sourceArtifactId?: string
  method?: CompressMethod
  targetQuant?: TargetQuant
  calibrationDatasetId?: string
  configJson?: string
  outputArtifactId?: string
  planId?: string
  planRunId?: string
  planStepRunId?: string
  progress: number
  status: CompressStatus
  errorMessage?: string
  createdAt?: string
}

/** 后端原始压缩任务结构。 */
export interface RawCompressionJob {
  id: string | number
  name: string
  sourceModelId?: string | number | null
  sourceArtifactId?: string | number | null
  method?: string
  targetQuant?: string
  calibrationDatasetId?: string | number | null
  configJson?: string
  outputArtifactId?: string | number | null
  planId?: string | number | null
  planRunId?: string | number | null
  planStepRunId?: string | number | null
  progress?: number
  status: string
  errorMessage?: string
  createdAt?: string
}

/** 后端压缩任务 → 前端。 */
export function normalizeCompressionJob(raw: RawCompressionJob): CompressionJob {
  return {
    id: String(raw.id),
    name: raw.name,
    sourceModelId: raw.sourceModelId == null ? undefined : String(raw.sourceModelId),
    sourceArtifactId: raw.sourceArtifactId == null ? undefined : String(raw.sourceArtifactId),
    method: raw.method as CompressMethod | undefined,
    targetQuant: raw.targetQuant as TargetQuant | undefined,
    calibrationDatasetId: raw.calibrationDatasetId == null ? undefined : String(raw.calibrationDatasetId),
    configJson: raw.configJson,
    outputArtifactId: raw.outputArtifactId == null ? undefined : String(raw.outputArtifactId),
    planId: raw.planId == null ? undefined : String(raw.planId),
    planRunId: raw.planRunId == null ? undefined : String(raw.planRunId),
    planStepRunId: raw.planStepRunId == null ? undefined : String(raw.planStepRunId),
    progress: raw.progress ?? 0,
    status: raw.status as CompressStatus,
    errorMessage: raw.errorMessage,
    createdAt: raw.createdAt
  }
}

/** 解析压缩任务 configJson（失败返回空对象）。 */
export function parseCompressConfig(configJson?: string): Record<string, unknown> {
  if (!configJson) return {}
  try {
    const parsed = JSON.parse(configJson)
    return parsed && typeof parsed === 'object' ? (parsed as Record<string, unknown>) : {}
  } catch {
    return {}
  }
}
