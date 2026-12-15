/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import {
  normalizeEvalSet,
  normalizeEvalTask,
  toPage,
  type EvalMethod,
  type EvalSet,
  type EvalStatus,
  type EvalTask,
  type EvalType,
  type PageParams,
  type PageResult,
  type RawEvalSet,
  type RawEvalTask,
  type RawPage
} from './types'

/**
 * 模型评测 API —— eval-service
 *
 * 金标集（eval-set，JSONL 存 MinIO）+ 评测任务（eval-task，异步对在线推理 endpoint 打分）。
 * 后端无独立 results/logs 接口：指标内嵌于任务详情 `metricsResultJson`。
 */

export interface CreateEvalSetBody {
  code: string
  name: string
  taskType?: string
  version?: number
  rowCount?: number
  datasetId?: string | number
  storageUri?: string
  checksum?: string
}

export interface CreateEvalTaskBody {
  name: string
  artifactId: string | number
  inferenceInstanceId: string | number
  evalSetId: string | number
  evalType?: EvalType
  method?: EvalMethod
  threshold?: number
}

/** 分页查询金标集。 */
export async function listEvalSets(params: PageParams): Promise<PageResult<EvalSet>> {
  const raw = await api.get<RawPage<RawEvalSet>>('/eval-sets', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeEvalSet) }
}

/** 金标集详情。 */
export async function getEvalSet(id: string): Promise<EvalSet> {
  const raw = await api.get<RawEvalSet>(`/eval-sets/${id}`)
  return normalizeEvalSet(raw)
}

/** 注册金标集。 */
export async function createEvalSet(body: CreateEvalSetBody): Promise<EvalSet> {
  const raw = await api.post<RawEvalSet>('/eval-sets', body)
  return normalizeEvalSet(raw)
}

/** 分页查询评测任务。 */
export async function listEvalTasks(
  params: PageParams & { status?: EvalStatus }
): Promise<PageResult<EvalTask>> {
  const raw = await api.get<RawPage<RawEvalTask>>('/eval-tasks', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeEvalTask) }
}

/** 评测任务详情（含 score/gate/metrics）。 */
export async function getEvalTask(id: string): Promise<EvalTask> {
  const raw = await api.get<RawEvalTask>(`/eval-tasks/${id}`)
  return normalizeEvalTask(raw)
}

/** 创建评测任务（异步执行）。 */
export async function createEvalTask(body: CreateEvalTaskBody): Promise<EvalTask> {
  const raw = await api.post<RawEvalTask>('/eval-tasks', body)
  return normalizeEvalTask(raw)
}
