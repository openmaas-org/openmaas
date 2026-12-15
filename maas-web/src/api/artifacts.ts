/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { toPage, type PageParams, type PageResult, type RawPage } from './types'

/**
 * 模型制品 API —— artifact-service
 *
 * 制品由训练/压缩/导入产生；支持分页查询、详情、阶段晋级（DEV→STAGING→PROD）。
 */

export type ArtifactType = 'adapter' | 'fused' | 'quantized' | 'pruned' | 'merged' | 'base_copy'
export type ArtifactStage = 'DEV' | 'STAGING' | 'PROD'
export type ArtifactStatus = 'registered' | 'available' | 'deprecated' | 'deleted'
export type ArtifactSourceType = 'training' | 'compression' | 'import'

export interface Artifact {
  id: string
  name: string
  artifactType: ArtifactType
  sourceType?: ArtifactSourceType
  sourceJobId?: string
  baseModelId?: string
  parentArtifactId?: string
  storageUri: string
  format?: string
  sizeBytes?: number
  checksum?: string
  sourceHash?: string
  stage: ArtifactStage
  status: ArtifactStatus
  metricsJson?: string
  evalSummaryJson?: string
  modelCardJson?: string
  modelCardComplete?: boolean
  releaseReady?: boolean
  releaseBlockers?: string[]
  mode?: string
  precision?: string
  files?: string[]
  description?: string
  createdAt?: string
  updatedAt?: string
}

interface RawArtifact {
  id: string | number
  name: string
  artifactType: string
  sourceType?: string
  sourceJobId?: string | number
  baseModelId?: string | number
  parentArtifactId?: string | number
  storageUri: string
  format?: string
  sizeBytes?: number | string
  checksum?: string
  sourceHash?: string
  stage?: string
  status: string
  metricsJson?: string
  evalSummaryJson?: string
  modelCardJson?: string
  modelCardComplete?: boolean
  releaseReady?: boolean
  releaseBlockers?: string[]
  mode?: string
  precision?: string
  filesJson?: string
  description?: string
  createdAt?: string
  updatedAt?: string
}

/** 解析 filesJson 为文件名数组（失败返回空数组）。 */
function parseFiles(json?: string): string[] {
  if (!json) return []
  try {
    const parsed = JSON.parse(json)
    return Array.isArray(parsed) ? parsed.map((x) => String(x)) : []
  } catch {
    return []
  }
}

/** 后端制品 → 前端。 */
export function normalizeArtifact(raw: RawArtifact): Artifact {
  return {
    id: String(raw.id),
    name: raw.name,
    artifactType: raw.artifactType as ArtifactType,
    sourceType: raw.sourceType as ArtifactSourceType | undefined,
    sourceJobId: raw.sourceJobId == null ? undefined : String(raw.sourceJobId),
    baseModelId: raw.baseModelId == null ? undefined : String(raw.baseModelId),
    parentArtifactId: raw.parentArtifactId == null ? undefined : String(raw.parentArtifactId),
    storageUri: raw.storageUri,
    format: raw.format,
    sizeBytes: raw.sizeBytes == null ? undefined : Number(raw.sizeBytes),
    checksum: raw.checksum,
    sourceHash: raw.sourceHash,
    stage: (raw.stage ?? 'DEV') as ArtifactStage,
    status: raw.status as ArtifactStatus,
    metricsJson: raw.metricsJson,
    evalSummaryJson: raw.evalSummaryJson,
    modelCardJson: raw.modelCardJson,
    modelCardComplete: Boolean(raw.modelCardComplete),
    releaseReady: Boolean(raw.releaseReady),
    releaseBlockers: raw.releaseBlockers ?? [],
    mode: raw.mode,
    precision: raw.precision,
    files: parseFiles(raw.filesJson),
    description: raw.description,
    createdAt: raw.createdAt,
    updatedAt: raw.updatedAt
  }
}

/** 分页查询制品。 */
export async function listArtifacts(
  params: PageParams & { artifactType?: ArtifactType; stage?: ArtifactStage; status?: ArtifactStatus; baseModelId?: string | number; missing?: 'eval' | 'modelCard' | 'any' }
): Promise<PageResult<Artifact>> {
  const raw = await api.get<RawPage<RawArtifact>>('/artifacts', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeArtifact) }
}

/** 制品详情。 */
export async function getArtifact(id: string): Promise<Artifact> {
  const raw = await api.get<RawArtifact>(`/artifacts/${id}`)
  return normalizeArtifact(raw)
}

/** 制品治理摘要。 */
export interface ArtifactGovernance {
  evaluationPresent: boolean
  modelCardComplete: boolean
  releaseReady: boolean
  blockers: string[]
}

/** 查询制品治理摘要。 */
export async function getArtifactGovernance(id: string): Promise<ArtifactGovernance> {
  return api.get<ArtifactGovernance>(`/artifacts/${id}/governance`)
}

/** 制品文件条目（name 为相对存储前缀的路径，可能含子目录）。 */
export interface ArtifactFileEntry {
  name: string
  size: number
  /** 对象最后修改时间（ISO 字符串，可能为空） */
  lastModified?: string
}

/** 制品文件清单（含大小/修改时间）。 */
export async function listArtifactFiles(id: string): Promise<ArtifactFileEntry[]> {
  const raw = await api.get<Array<{ name: string; size: number | string; lastModified?: string }>>(
    `/artifacts/${id}/files`
  )
  return (raw ?? []).map((f) => ({
    name: f.name,
    size: Number(f.size) || 0,
    lastModified: f.lastModified
  }))
}

/** 阶段晋级（DEV→STAGING→PROD）。 */
export async function promoteArtifact(id: string, stage: ArtifactStage): Promise<Artifact> {
  const raw = await api.post<RawArtifact>(`/artifacts/${id}/promote`, { stage })
  return normalizeArtifact(raw)
}

/** Model Card v1。 */
export interface ModelCard {
  schemaVersion: 1
  intendedUse: string
  outOfScope: string
  trainingData: string
  limitations: string
  license: string
  ethicalConsiderations?: string
  contact?: string
}

/** 制品操作审计。 */
export interface ArtifactAudit {
  id: string
  action: string
  fromStage?: string
  toStage?: string
  fromStatus?: string
  toStatus?: string
  actor?: string
  detailJson?: string
  createdAt: string
}

/** 查询制品操作审计（倒序）。 */
export async function listArtifactAudits(id: string, limit = 50): Promise<ArtifactAudit[]> {
  return api.get<ArtifactAudit[]>(`/artifacts/${id}/audit`, { params: { limit } })
}

/** Model Card 确定性草稿。 */
export interface ModelCardDraftResult {
  modelCardJson: string
  missingFields: string[]
}

/** 生成 Model Card 草稿（不落库）。 */
export async function draftModelCard(id: string): Promise<ModelCardDraftResult> {
  return api.post<ModelCardDraftResult>(`/artifacts/${id}/model-card/draft`)
}

/** Model Card 查询/保存响应。 */
export interface ModelCardResult {
  modelCardJson?: string
  complete: boolean
  blockers: string[]
}

/** 查询 Model Card。 */
export async function getModelCard(id: string): Promise<ModelCardResult> {
  return api.get<ModelCardResult>(`/artifacts/${id}/model-card`)
}

/** 保存 Model Card（PROD 只读）。 */
export async function saveModelCard(id: string, card: ModelCard): Promise<ModelCardResult> {
  return api.put<ModelCardResult>(`/artifacts/${id}/model-card`, {
    modelCardJson: JSON.stringify(card)
  })
}
