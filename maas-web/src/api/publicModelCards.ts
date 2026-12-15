import { api } from './client'

/** 公开卡。 */
export interface PublicModelCard {
  schemaVersion: 1
  publicName: string
  publicVersion: string
  license: string
  baseModel: string
  baseModelLicense: string
  languages: string[]
  taskType: string
  pipelineTag: string
  tags: string[]
  intendedUse: string
  outOfScope: string
  trainingDataSummary: string
  limitations: string
  ethicalConsiderations?: string
  evaluationSummary: string
  citation?: string
  publicContact: string
  commercialUse: boolean
  accessType: 'open' | 'gated'
}

/** 公开发布通道。 */
export interface PublicationLane {
  lane: 'fast' | 'standard' | string
  eligible: boolean
  reasons: string[]
  warnings: string[]
  baseModel?: string
  baseModelLicense?: string
  baseLicenseType?: string
  commercialUse: boolean
  method?: string
  precision?: string
  taskType?: string
  lineage?: string[]
  tags: string[]
  calibrationPublic: boolean
  calibrationSummary?: string
}

/** 查询公开发布通道。 */
export async function getPublicationLane(id: string): Promise<PublicationLane> {
  return api.get<PublicationLane>(`/artifacts/${id}/publication/lane`)
}

/** 公开卡与发布状态。 */
export interface PublicModelCardResult {
  publicCardJson?: string
  publicationStatus: string
  publicationTarget?: string
  submittedBy?: string
  submittedAt?: string
  reviewedBy?: string
  reviewedAt?: string
  reviewNote?: string
  version?: number
  publishedAt?: string
}

/** 公开卡版本。 */
export interface PublicCardVersion {
  versionNo: number
  status: string
  actor?: string
  createdAt: string
  publicCardJson: string
}

/** 公开卡字段差异。 */
export interface PublicCardDiffItem {
  field: string
  before: string
  after: string
}

/** 导出平台模板。 */
export interface PublicationPlatform {
  code: 'huggingface' | 'modelscope' | string
  label: string
  modelIndex: boolean
}

/** 公开预检项。 */
export interface PublicPreflightCheck {
  code: string
  status: 'PASS' | 'WARN' | 'FAIL'
  message: string
}

/** 公开预检结果。 */
export interface PublicPreflightResult {
  ready: boolean
  failCount: number
  warnCount: number
  checks: PublicPreflightCheck[]
}

/** 公开导出结果。 */
export interface PublicExportResult {
  target: string
  readme: string
  metadataJson: string
  publicationId: string
  preflight: PublicPreflightResult
}

/** 快速发布结果。 */
export interface FastPublishResult {
  status: string
  needsApproval: boolean
  message: string
  export?: PublicExportResult
}

/** 快速通道：自动审批并导出，或按租户策略进入待审批。 */
export async function fastPublishPublicModelCard(
  id: string, card: PublicModelCard, target: 'huggingface' | 'modelscope', attestation: boolean
): Promise<FastPublishResult> {
  return api.post<FastPublishResult>(`/artifacts/${id}/public-model-card/fast-publish`, {
    publicModelCardJson: JSON.stringify(card), target, attestation
  })
}

/** 查询公开卡。 */
export async function getPublicModelCard(id: string): Promise<PublicModelCardResult> {
  return api.get<PublicModelCardResult>(`/artifacts/${id}/public-model-card`)
}

/** 保存公开卡草稿。 */
export async function savePublicModelCard(id: string, card: PublicModelCard): Promise<PublicModelCardResult> {
  return api.put<PublicModelCardResult>(`/artifacts/${id}/public-model-card`, {
    publicModelCardJson: JSON.stringify(card)
  })
}

/** 从内部卡生成公开草稿。 */
export async function draftPublicModelCard(id: string): Promise<PublicModelCardResult> {
  return api.post<PublicModelCardResult>(`/artifacts/${id}/public-model-card/draft`)
}

/** 公开预检。 */
export async function preflightPublicModelCard(id: string): Promise<PublicPreflightResult> {
  return api.get<PublicPreflightResult>(`/artifacts/${id}/public-model-card/preflight`)
}

/** 提交公开卡审批。 */
export async function submitPublicModelCard(id: string, acknowledgeWarnings: boolean): Promise<PublicModelCardResult> {
  return api.post<PublicModelCardResult>(`/artifacts/${id}/public-model-card/submit`, { acknowledgeWarnings })
}

/** 审批通过公开卡。 */
export async function approvePublicModelCard(id: string, note: string): Promise<PublicModelCardResult> {
  return api.post<PublicModelCardResult>(`/artifacts/${id}/public-model-card/approve`, { note })
}

/** 驳回公开卡。 */
export async function rejectPublicModelCard(id: string, note: string): Promise<PublicModelCardResult> {
  return api.post<PublicModelCardResult>(`/artifacts/${id}/public-model-card/reject`, { note })
}

/** 标记公开卡已发布。 */
export async function publishPublicModelCard(id: string): Promise<PublicModelCardResult> {
  return api.post<PublicModelCardResult>(`/artifacts/${id}/public-model-card/publish`)
}

/** 公开卡版本历史。 */
export async function listPublicCardVersions(id: string): Promise<PublicCardVersion[]> {
  return api.get<PublicCardVersion[]>(`/artifacts/${id}/public-model-card/versions`)
}

/** 公开卡版本 diff。 */
export async function diffPublicCardVersions(
  id: string, fromVersion?: number, toVersion?: number
): Promise<PublicCardDiffItem[]> {
  return api.get<PublicCardDiffItem[]>(`/artifacts/${id}/public-model-card/diff`, {
    params: { fromVersion, toVersion }
  })
}

/** 回滚公开卡版本。 */
export async function rollbackPublicCard(id: string, version: number): Promise<PublicModelCardResult> {
  return api.post<PublicModelCardResult>(`/artifacts/${id}/public-model-card/rollback`, { version })
}

/** 可用导出平台模板。 */
export async function listPublicationPlatforms(): Promise<PublicationPlatform[]> {
  return api.get<PublicationPlatform[]>('/artifacts/publication-platforms')
}

/** 导出公开包并记录审计快照。 */
export async function exportPublicModelCard(
  id: string,
  target: 'huggingface' | 'modelscope',
  acknowledgeWarnings: boolean
): Promise<PublicExportResult> {
  return api.post<PublicExportResult>(`/artifacts/${id}/public-model-card/export`, {
    target,
    acknowledgeWarnings
  })
}

/** 空公开卡。 */
export function emptyPublicCard(): PublicModelCard {
  return {
    schemaVersion: 1,
    publicName: '',
    publicVersion: 'v1.0.0',
    license: '',
    baseModel: '',
    baseModelLicense: '',
    languages: [],
    taskType: '',
    pipelineTag: '',
    tags: [],
    intendedUse: '',
    outOfScope: '',
    trainingDataSummary: '',
    limitations: '',
    ethicalConsiderations: '',
    evaluationSummary: '',
    citation: '',
    publicContact: '',
    commercialUse: false,
    accessType: 'open'
  }
}

/** 解析公开卡 JSON；非法返回空卡。 */
export function parsePublicCard(raw?: string): PublicModelCard {
  if (!raw) return emptyPublicCard()
  try {
    return { ...emptyPublicCard(), ...(JSON.parse(raw) as Partial<PublicModelCard>), schemaVersion: 1 }
  } catch {
    return emptyPublicCard()
  }
}
