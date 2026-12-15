/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import {
  normalizePullTask,
  toPage,
  type PageParams,
  type PageResult,
  type PullTask,
  type RawPage,
  type RawPullTask
} from './types'

/**
 * 拉取任务 API —— 对照规划文档 §9.9
 *
 * 注意（后端缺口）：base-model-service 目前仅提供
 * `GET /model-pull-tasks/{taskId}` 与 `POST /model-pull-tasks/{taskId}/cancel`，
 * **没有全局任务列表接口**。`listPullTasks` 指向规划中的 `GET /model-pull-tasks`，
 * 在补后端前会 404；调用方需容错（如仪表盘），拉取任务列表页将展示空/错误态。
 */

/** 分页查询拉取任务（支持 page/size/keyword/status/source）。 */
export async function listPullTasks(
  params: PageParams & { status?: string; source?: string }
): Promise<PageResult<PullTask>> {
  const raw = await api.get<RawPage<RawPullTask>>('/model-pull-tasks', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizePullTask) }
}

/** 查询拉取任务详情。 */
export async function getPullTask(id: string): Promise<PullTask> {
  const raw = await api.get<RawPullTask>(`/model-pull-tasks/${id}`)
  return normalizePullTask(raw)
}

/** 拉取任务事件（时间线）。 */
export interface PullTaskEvent {
  event: string
  fromWire?: string
  toWire?: string
  operator?: string
  detail?: string
  createdAt?: string
}

/** 查询拉取任务事件。 */
export async function listPullTaskEvents(id: string): Promise<PullTaskEvent[]> {
  const raw = await api.get<
    Array<{ event: string; fromwire?: string; towire?: string; operator?: string; detail?: string; createdat?: string }>
  >(`/model-pull-tasks/${id}/events`)
  return (raw ?? []).map((e) => ({
    event: e.event,
    fromWire: e.fromwire,
    toWire: e.towire,
    operator: e.operator,
    detail: e.detail,
    createdAt: e.createdat
  }))
}

/** 取消拉取任务。 */
export async function cancelPullTask(id: string): Promise<void> {
  await api.post<null>(`/model-pull-tasks/${id}/cancel`)
}

/** 暂停拉取任务（保留断点）。 */
export async function pausePullTask(id: string): Promise<void> {
  await api.post<null>(`/model-pull-tasks/${id}/pause`)
}

/** 恢复拉取任务（staging 续传）。 */
export async function resumePullTask(id: string): Promise<void> {
  await api.post<null>(`/model-pull-tasks/${id}/resume`)
}

/** 重试拉取任务（复用同任务）。 */
export async function retryPullTask(id: string): Promise<void> {
  await api.post<null>(`/model-pull-tasks/${id}/retry`)
}

/** 删除拉取任务（逻辑删除）。 */
export async function deletePullTask(id: string): Promise<void> {
  await api.delete(`/model-pull-tasks/${id}`)
}
