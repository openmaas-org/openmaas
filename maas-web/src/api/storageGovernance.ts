import { api } from './client'

/** 存储分组统计。 */
export interface StorageBucket {
  key: string
  count: number
  bytes: number
}

/** 存储概览。 */
export interface StorageOverview {
  artifactCount: number
  artifactBytes: number
  artifactsByStage: StorageBucket[]
  artifactsBySource: StorageBucket[]
  artifactsByAge: StorageBucket[]
  runCount: number
  runsByStatus: StorageBucket[]
  runsByAge: StorageBucket[]
  logRows: number
  logBytes: number
  deletionEnabled: boolean
}

/** 孤儿前缀。 */
export interface StorageOrphanPrefix {
  prefix: string
  objects: number
  bytes: number
}

/** 孤儿前缀扫描结果。 */
export interface StorageOrphanScan {
  scannedObjects: number
  prefixCount: number
  orphanCount: number
  orphanBytes: number
  orphans: StorageOrphanPrefix[]
  truncated: boolean
}

/** 清理候选。 */
export interface StorageCleanupCandidate {
  type: string
  sourceId?: string | number
  target: string
  bytes: number
  blockers: string[]
  warnings: string[]
}

/** 清理 dry-run 结果。 */
export interface StorageDryRun {
  deletionEnabled: boolean
  note: string
  scanned: number
  candidateCount: number
  candidateBytes: number
  candidates: StorageCleanupCandidate[]
  truncated: boolean
}

/** 清理任务。 */
export interface StorageCleanupJob {
  id: string
  jobId?: string
  artifactId?: string
  prefix?: string
  status: string
  reason?: string
  requestedBy?: string
  requestedAt: string
  purgeAfter: string
  purgedAt?: string
  bytes?: number
  objectCount?: number
  errorMessage?: string
}

/** 查询存储概览。 */
export async function getStorageOverview(): Promise<StorageOverview> {
  return api.get<StorageOverview>('/compression-storage/overview')
}

/** 扫描孤儿 MinIO 前缀。 */
export async function scanStorageOrphans(limit = 200): Promise<StorageOrphanScan> {
  return api.get<StorageOrphanScan>('/compression-storage/orphan-prefixes', { params: { limit } })
}

/** 清理候选 dry-run（不删除）。 */
export async function storageDryRun(days = 30, type = 'all', limit = 100): Promise<StorageDryRun> {
  return api.get<StorageDryRun>('/compression-storage/dry-run', { params: { days, type, limit } })
}


/** 提交失败 run 前缀清理。 */
export async function requestFailedRunCleanup(jobId: string, reason: string): Promise<StorageCleanupJob> {
  return api.post<StorageCleanupJob>(`/compression-storage/cleanup/failed-run/${jobId}`, { reason })
}

/** 查询压缩清理任务。 */
export async function listCompressionCleanupJobs(status?: string): Promise<StorageCleanupJob[]> {
  return api.get<StorageCleanupJob[]>('/compression-storage/cleanup/jobs',
    { params: status && status !== 'all' ? { status } : {} })
}

/** 取消压缩清理任务。 */
export async function cancelCompressionCleanup(id: string): Promise<StorageCleanupJob> {
  return api.post<StorageCleanupJob>(`/compression-storage/cleanup/jobs/${id}/cancel`)
}

/** 提交制品清理请求。 */
export async function requestArtifactCleanup(artifactId: string, reason: string): Promise<StorageCleanupJob> {
  return api.post<StorageCleanupJob>(`/artifacts/${artifactId}/cleanup`, { reason })
}

/** 查询制品清理任务。 */
export async function listArtifactCleanupJobs(status?: string): Promise<StorageCleanupJob[]> {
  return api.get<StorageCleanupJob[]>('/artifacts/cleanup/jobs',
    { params: status && status !== 'all' ? { status } : {} })
}

/** 取消制品清理任务。 */
export async function cancelArtifactCleanup(id: string): Promise<StorageCleanupJob> {
  return api.post<StorageCleanupJob>(`/artifacts/cleanup/${id}/cancel`)
}


/** 批量清理选择项。 */
export interface CleanupSelection {
  type: string
  sourceId: string
}

/** 批量清理预览项。 */
export interface CleanupPreviewItem {
  type: string
  sourceId: string
  target?: string
  bytes: number
  eligible: boolean
  blockers: string[]
}

/** 批量清理预览。 */
export interface CleanupBatchPreview {
  ready: boolean
  totalBytes: number
  items: CleanupPreviewItem[]
}

/** 批量清理执行结果。 */
export interface CleanupBatchResult {
  success: boolean
  message: string
  requested: Array<{ type: string; sourceId: string; cleanupId: string; jobId?: string; target?: string }>
  failures: Array<{ type: string; sourceId?: string; message: string }>
  compensated: string[]
}

/** 批量清理预览（只读）。 */
export async function previewCleanupBatch(candidates: CleanupSelection[]): Promise<CleanupBatchPreview> {
  return api.post<CleanupBatchPreview>('/compression-storage/cleanup/batch-preview', { candidates })
}

/** 按条件批量清理（自动跳过阻断项）。 */
export async function conditionalCleanup(
  type: string, olderThanDays: number, limit: number, reason: string
): Promise<CleanupBatchResult> {
  return api.post<CleanupBatchResult>('/compression-storage/cleanup/conditional', {
    type, olderThanDays, limit, reason
  })
}

/** 批量提交清理。 */
export async function submitCleanupBatch(
  candidates: CleanupSelection[], reason: string, idempotencyKey?: string
): Promise<CleanupBatchResult> {
  return api.post<CleanupBatchResult>('/compression-storage/cleanup/batch', { candidates, reason },
    idempotencyKey ? { headers: { 'Idempotency-Key': idempotencyKey } } : undefined)
}
