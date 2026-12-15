/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { listBaseModels } from './baseModels'
import type { ImageGenQueueStatus } from './imagegen'

/**
 * 模型服务目录 API（Phase 1）。
 *
 * 后端 serving-service 聚合推理端点与图片生成队列；本层消费 P0 服务元数据，
 * 并补全基座模型展示名。独立 model_service 存储落地后接口保持不变。
 */

/** 服务能力。 */
export type ModelServiceCapability = 'chat' | 'media_gen' | 'media_analysis' | 'speech' | 'embedding'

/** 服务运行状态。 */
export type ModelServiceStatus =
  | 'draft' | 'starting' | 'ready' | 'degraded' | 'draining' | 'stopped' | 'failed' | 'disabled'

/** 服务成熟度。 */
export type ModelServiceMaturity = 'ga' | 'beta' | 'preview'

/** 执行方式。 */
export type ModelServiceExecutionMode = 'sync' | 'sse' | 'async_job'

/** 参数控件类型。 */
export type ModelServiceControlType = 'number' | 'integer' | 'boolean' | 'string' | 'enum' | 'seed' | 'json'

/** 参数控件。 */
export interface ModelServiceControl {
  key: string
  label: string
  type: ModelServiceControlType
  control: 'slider' | 'number' | 'switch' | 'select' | 'text' | 'textarea' | 'seed' | 'json' | 'custom'
  default?: unknown
  min?: number
  max?: number
  step?: number
  unit?: string
  group?: string
  order?: number
  advanced?: boolean
  locked?: boolean
  options?: Array<{ value: string | number | boolean; label: string }>
}

/** 服务健康。 */
export interface ModelServiceHealth {
  status: 'healthy' | 'unhealthy' | 'unknown'
  checkedAt?: string
  message?: string
}

/** 服务容量快照。 */
export interface ModelServiceCapacity {
  queueDepth?: number
  activeJobs?: number
  concurrency?: number
  estimatedWaitMs?: number
}

/** 服务元数据。 */
export interface ModelService {
  serviceId: string
  revisionId: string
  revisionLabel?: string
  name: string
  displayName: string
  description?: string
  capability: ModelServiceCapability
  inputModalities: string[]
  outputModalities: string[]
  interface: 'openai-chat' | 'openai-images' | 'openai-embeddings' | 'native' | 'custom'
  executionModes: ModelServiceExecutionMode[]
  status: ModelServiceStatus
  maturity: ModelServiceMaturity
  health: ModelServiceHealth
  capacity?: ModelServiceCapacity
  controls: ModelServiceControl[]
  constraints?: { maxInputTokens?: number; maxOutputTokens?: number; maxImages?: number }
  history: { kind: 'conversation' | 'generation_job' | 'analysis_result' | 'speech_job' | 'embedding_test'; contextSupported: boolean }
  artifacts: { supported: boolean; kinds: string[] }
  governance: {
    visibility: 'platform' | 'tenant' | 'restricted'
    quotaDimensions: string[]
    retention: { historyDays: number; artifactDays: number }
    share: { allowed: boolean; requiresAuth: boolean; ttlSeconds: number }
    audit: { enabled: boolean }
  }
  ui: { clientShell: ModelServiceCapability; icon: string; order: number }
  tags: string[]
  metadata: {
    source: 'inference' | 'imagegen' | 'speech'
    speechMode?: 'asr' | 'tts'
    speechLanguage?: string
    speechGroup?: string
    speechOrder?: number
    speechCommercialUse?: boolean
    endpointId?: string
    engine?: string
    baseModelId?: string
    baseModelName?: string
    contextLength?: number
    maxOutputTokens?: number
    requiresApiKey?: boolean
    workerCount?: number
    maxResolution?: number
    queue?: ImageGenQueueStatus
  }
}

/** 查询统一模型服务目录（后端聚合推理端点与图片生成队列）。 */
export async function listModelServices(): Promise<ModelService[]> {
  const [items, bases] = await Promise.all([
    api.get<ModelService[]>('/model-services'),
    listBaseModels({ page: 1, size: 200 }).catch(() => null)
  ])
  const baseNames = new Map((bases?.items ?? []).map((b) => [String(b.id), b.name]))
  return (items ?? []).map((service) => {
    const baseModelId = service.metadata.baseModelId
    const baseModelName = service.metadata.baseModelName
      || (baseModelId ? baseNames.get(String(baseModelId)) : undefined)
    return { ...service, metadata: { ...service.metadata, baseModelName } }
  })
}
