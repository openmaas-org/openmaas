/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import type { Dataset } from '@/api/types'

/** 外部来源（可导入）：HuggingFace / ModelScope。 */
export function isExternalSource(d: Dataset): boolean {
  return d.source === 'huggingface' || d.source === 'modelscope'
}

/** 本地来源（可上传）。 */
export function isLocalSource(d: Dataset): boolean {
  return d.source === 'local'
}

/** 最近导入任务是否进行中。 */
function importActive(d: Dataset): boolean {
  const s = d.latestImportTask?.status
  return s === 'pending' || s === 'running'
}

/** 最近导入任务可恢复（失败/放弃/取消）：可重新运行。 */
function importFailed(d: Dataset): boolean {
  const s = d.latestImportTask?.status
  return s === 'failed' || s === 'abandoned' || s === 'cancelled'
}

/** 可暂停导入：存在进行中导入任务。 */
export function canPauseImport(d: Dataset): boolean {
  return importActive(d)
}

/** 可恢复导入：最近导入任务处于暂停。 */
export function canResumeImport(d: Dataset): boolean {
  return d.latestImportTask?.status === 'paused'
}

/** 可导入新版本：外部来源且当前无进行中导入。 */
export function canImport(d: Dataset): boolean {
  return isExternalSource(d) && !importActive(d) && d.status !== 'archived'
}

/** 可取消导入：存在进行中导入或状态为导入中。 */
export function canCancelImport(d: Dataset): boolean {
  return importActive(d) || d.status === 'syncing'
}

/** 可重试/重新运行导入：最近一次失败/放弃/取消，且为外部来源。 */
export function canRetryImport(d: Dataset): boolean {
  return isExternalSource(d) && importFailed(d) && d.status !== 'archived'
}

/** 可校验：已有存储产物（非纯注册态）。 */
export function canValidate(d: Dataset): boolean {
  return d.status === 'ready' || Boolean(d.storageUri)
}

/** 可上传（本地来源）。 */
export function canUpload(d: Dataset): boolean {
  return isLocalSource(d) && d.status !== 'archived'
}

/** 可追加文件：本地/上传来源且未归档（追加到当前版本根）。 */
export function canAppendFiles(d: Dataset): boolean {
  return isLocalSource(d) && d.status !== 'archived'
}

/** 可新建版本：未归档即可。 */
export function canNewVersion(d: Dataset): boolean {
  return d.status !== 'archived'
}

/** 可预览：已有可用产物。 */
export function canPreview(d: Dataset): boolean {
  return d.status === 'ready'
}
