/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import type { PullTaskStatus } from '@/api/types'

/** 进行中（可暂停/取消）。 */
export function isPullActive(status?: PullTaskStatus): boolean {
  return status === 'pending' || status === 'running'
}

/** 可取消：pending/running/paused。 */
export function canCancelPull(status?: PullTaskStatus): boolean {
  return status === 'pending' || status === 'running' || status === 'paused'
}

/** 可暂停：pending/running。 */
export function canPausePull(status?: PullTaskStatus): boolean {
  return status === 'pending' || status === 'running'
}

/** 可恢复：paused。 */
export function canResumePull(status?: PullTaskStatus): boolean {
  return status === 'paused'
}

/** 可重试：仅 failed（非终态，复用原任务续传）。
 *  取消/放弃为终态（内核不允许同任务回溯），通过「重新运行」新建任务恢复。 */
export function canRetryPull(status?: PullTaskStatus): boolean {
  return status === 'failed'
}

/** 可重新运行：cancelled/abandoned（终态）→ 新建任务重新拉取（复用 staging 续传）。 */
export function canRepoPull(status?: PullTaskStatus): boolean {
  return status === 'cancelled' || status === 'abandoned'
}

/** 失败（非终态，通常自动重试中）。 */
export function isPullFailed(status?: PullTaskStatus): boolean {
  return status === 'failed'
}

/** 需要加速刷新：pending/running/failed（failed 可能被自动重试）。 */
export function needsFastRefresh(status?: PullTaskStatus): boolean {
  return status === 'pending' || status === 'running' || status === 'failed'
}

/** 终态：succeeded/cancelled/abandoned。 */
export function isPullTerminal(status?: PullTaskStatus): boolean {
  return status === 'succeeded' || status === 'cancelled' || status === 'abandoned'
}
