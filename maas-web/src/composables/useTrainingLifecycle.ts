/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import {
  abandonTrainingJob,
  cancelTrainingJob,
  pauseTrainingJob,
  resumeTrainingJob,
  retryTrainingJob,
  reviveTrainingJob
} from '@/api/training'
import type { TrainingJob, TrainingStatus } from '@/api/types'
import { tt } from '@/utils/i18nText'

/** 单个生命周期动作（矩阵驱动，列表/详情共用）。 */
export interface LifecycleAction {
  key: string
  label: string
  danger?: boolean
  title: string
  message: string
  toast: string
}

/** 执行动作。 */
export function runLifecycle(key: string, id: string): Promise<unknown> {
  switch (key) {
    case 'pause': return pauseTrainingJob(id)
    case 'resume': return resumeTrainingJob(id)
    case 'cancel': return cancelTrainingJob(id)
    case 'retry': return retryTrainingJob(id)
    case 'abandon': return abandonTrainingJob(id)
    case 'revive': return reviveTrainingJob(id)
    default: return Promise.resolve()
  }
}

/** 是否可取消（非终态）。 */
export function canCancel(row: TrainingJob): boolean {
  return row.status === 'pending' || row.status === 'queued' || row.status === 'running' || row.status === 'paused'
}

/** 按状态给出可用生命周期动作（不含详情）。 */
export function lifecycleActions(row: TrainingJob): LifecycleAction[] {
  const name = row.name
  const mk = (key: string): LifecycleAction | null => {
    switch (key) {
      case 'pause':
        return { key, label: tt('trainingDetail.pause', '暂停'), title: tt('trainingDetail.pauseTitle', '暂停训练任务'),
          message: tt('trainingDetail.pauseConfirm', '确定暂停训练任务「{name}」？', { name }), toast: tt('trainingDetail.paused', '任务已暂停') }
      case 'resume':
        return { key, label: tt('trainingDetail.resume', '续跑'), title: tt('trainingDetail.resumeTitle', '续跑训练任务'),
          message: tt('trainingDetail.resumeConfirm', '确定续跑训练任务「{name}」？', { name }), toast: tt('trainingDetail.resumed', '已续跑任务') }
      case 'cancel':
        return { key, label: tt('baseModel.cancel', '取消'), danger: true, title: tt('training.cancelTitle', '取消训练任务'),
          message: tt('training.cancelConfirm', '确定取消训练任务「{name}」？', { name }), toast: tt('training.cancelled', '任务已取消') }
      case 'retry':
        return { key, label: tt('trainingDetail.retry', '重试'), title: tt('trainingDetail.retryTitle', '重试训练任务'),
          message: tt('trainingDetail.retryConfirm', '确定重试训练任务「{name}」？', { name }), toast: tt('trainingDetail.retried', '已重新入队') }
      case 'abandon':
        return { key, label: tt('trainingDetail.abandon', '放弃'), danger: true, title: tt('trainingDetail.abandonTitle', '放弃训练任务'),
          message: tt('trainingDetail.abandonConfirm', '确定放弃训练任务「{name}」？', { name }), toast: tt('trainingDetail.abandoned', '已放弃任务') }
      case 'revive':
        return { key, label: tt('trainingDetail.revive', '复活'), title: tt('trainingDetail.reviveTitle', '复活训练任务'),
          message: tt('trainingDetail.reviveConfirm', '确定复活训练任务「{name}」？', { name }), toast: tt('trainingDetail.revived', '已复活任务') }
      default:
        return null
    }
  }
  const keys: string[] =
    row.status === 'running' ? ['pause', 'cancel']
      : row.status === 'paused' ? ['resume', 'cancel']
        : row.status === 'failed' ? ['retry', 'abandon']
          : row.status === 'abandoned' ? ['revive']
            : canCancel(row) ? ['cancel'] : []
  return keys.map(mk).filter((a): a is LifecycleAction => a !== null)
}

/** 下拉菜单项（生命周期动作 + 详情）。 */
export function rowActionItems(row: TrainingJob): Array<{ key: string; label: string; danger?: boolean }> {
  return [
    ...lifecycleActions(row).map((a) => ({ key: a.key, label: a.label, danger: a.danger })),
    { key: 'detail', label: tt('common.detail', '详情') }
  ]
}

/** 批量动作 → 适用状态。 */
export const BATCH_STATUSES: Record<string, TrainingStatus[]> = {
  resume: ['paused'],
  retry: ['failed'],
  revive: ['abandoned'],
  cancel: ['pending', 'queued', 'running', 'paused'],
  abandon: ['failed']
}
