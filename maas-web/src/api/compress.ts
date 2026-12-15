/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import {
  normalizeCompressionJob,
  toPage,
  type CompressMethod,
  type CompressStatus,
  type CompressionJob,
  type PageParams,
  type PageResult,
  type RawCompressionJob,
  type RawPage,
  type TargetQuant
} from './types'

/**
 * 模型压缩 API —— compress-service
 *
 * 创建压缩任务（量化/剪枝/蒸馏），有在线 compressor 时异步执行；成功后注册 quantized 制品。
 * 后端无独立 logs 接口；进度/状态见任务详情。
 */

export interface CreateCompressJobBody {
  name: string
  sourceModelId?: string | number
  sourceArtifactId?: string | number
  method?: CompressMethod
  targetQuant?: TargetQuant
  calibrationDatasetId?: string | number
  config?: Record<string, unknown>
  resourceSpec?: Record<string, unknown>
  failFast?: boolean
}

/** 分页查询压缩任务。 */
export async function listCompressJobs(
  params: PageParams & { method?: CompressMethod; status?: CompressStatus; createdFrom?: string; createdTo?: string }
): Promise<PageResult<CompressionJob>> {
  const raw = await api.get<RawPage<RawCompressionJob>>('/compress-jobs', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeCompressionJob) }
}

/** 压缩任务详情。 */
export async function getCompressJob(id: string): Promise<CompressionJob> {
  const raw = await api.get<RawCompressionJob>(`/compress-jobs/${id}`)
  return normalizeCompressionJob(raw)
}

/** 创建压缩任务。 */
export async function createCompressJob(body: CreateCompressJobBody): Promise<CompressionJob> {
  const raw = await api.post<RawCompressionJob>('/compress-jobs', body)
  return normalizeCompressionJob(raw)
}

/** 取消压缩任务。 */
export async function cancelCompressJob(id: string): Promise<CompressionJob> {
  const raw = await api.post<RawCompressionJob>(`/compress-jobs/${id}/cancel`)
  return normalizeCompressionJob(raw)
}
