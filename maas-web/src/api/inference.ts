/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { getTenant, getToken } from '@/utils/token'
import {
  normalizeInferenceInstance,
  toPage,
  type InferenceEngine,
  type InferenceInstance,
  type InferenceStatus,
  type PageParams,
  type PageResult,
  type RawInferenceInstance,
  type RawPage
} from './types'

/**
 * 推理端点 API —— serving-service
 *
 * 端点 = 基座模型 + 可选 LoRA 制品；创建后下发运行时加载，成功后回写 endpointUrl。
 */

export interface CreateInferenceBody {
  name: string
  baseModelId?: string | number
  artifactId?: string | number
  engine?: InferenceEngine
  precision?: string
  device?: string
  maxLoras?: number
  maxLoraRank?: number
  loraName?: string
  deploymentType?: string
  replicas?: number
  gpuType?: string
  gpuCount?: number
  configJson?: string
}

/** 推理日志行。 */
export interface InferenceLogLine {
  /** 日志行 ID（实时事件去重）。 */
  id?: string
  time?: string
  level?: string
  message?: string
}

/** 对话消息。 */
export interface ChatMessage {
  role: 'system' | 'user' | 'assistant'
  content: string
}

/** 对话结果（OpenAI 兼容）。 */
export interface ChatResult {
  choices?: Array<{ message?: { content?: string }; finish_reason?: string }>
  usage?: { prompt_tokens?: number; completion_tokens?: number; total_tokens?: number }
}

/** 单引擎可创建能力。 */
export interface InferenceEngineCapability {
  engine: InferenceEngine
  enabled: boolean
  artifactTypes: string[]
  formats: string[]
  /** segmented/none */
  streaming: string
  disabledReason?: string
}

/** 推理端点能力快照。 */
export interface InferenceCapabilities {
  engines: InferenceEngineCapability[]
  constraints: {
    replicas: number
    deploymentTypes: string[]
  }
}

/** 查询引擎能力（创建表单单一事实源）。 */
export async function getInferenceCapabilities(): Promise<InferenceCapabilities> {
  return api.get<InferenceCapabilities>('/inference-capabilities')
}

/** 分页查询推理端点。 */
export async function listInferences(
  params: PageParams & { engine?: InferenceEngine; status?: InferenceStatus }
): Promise<PageResult<InferenceInstance>> {
  const raw = await api.get<RawPage<RawInferenceInstance>>('/inference-endpoints', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeInferenceInstance) }
}

/** 推理端点详情。 */
export async function getInference(id: string): Promise<InferenceInstance> {
  const raw = await api.get<RawInferenceInstance>(`/inference-endpoints/${id}`)
  return normalizeInferenceInstance(raw)
}

/** 创建推理端点。 */
export async function createInference(body: CreateInferenceBody): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>('/inference-endpoints', body)
  return normalizeInferenceInstance(raw)
}

/** 启动推理端点。 */
export async function startInference(id: string): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/start`)
  return normalizeInferenceInstance(raw)
}

/** 停止推理端点。 */
export async function stopInference(id: string): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/stop`)
  return normalizeInferenceInstance(raw)
}

/** 查询推理端点日志（DB 回放）。 */
export async function getInferenceLogs(
  id: string,
  params: { limit?: number; level?: string; keyword?: string } = {}
): Promise<InferenceLogLine[]> {
  return api.get<InferenceLogLine[]>(`/inference-endpoints/${id}/logs`, { params })
}

/** 加载/切换 LoRA。 */
export async function loadInferenceLora(
  id: string,
  artifactId: string | number,
  loraName?: string
): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/load-lora`, {
    artifactId,
    loraName
  })
  return normalizeInferenceInstance(raw)
}

/** 卸载 LoRA（回退基座模型）。 */
export async function unloadInferenceLora(id: string): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/unload-lora`)
  return normalizeInferenceInstance(raw)
}

/** 推理对话（转发到运行时；非流式）。 */
export async function chatInference(body: {
  endpointId: string | number
  model?: string
  messages: ChatMessage[]
  maxTokens?: number
  temperature?: number
}, apiKey?: string): Promise<ChatResult> {
  return api.post<ChatResult>('/inference/chat', body,
    { headers: apiKey ? { 'X-API-Key': apiKey } : undefined, skipAuthRefresh: true })
}

/** 流式对话用量。 */
export interface ChatStreamUsage {
  promptTokens: number
  completionTokens: number
  finishReason?: string
}

/** 流式对话回调。 */
export interface ChatStreamHandlers {
  onDelta: (text: string) => void
  signal?: AbortSignal
}

/** 解析 SSE 数据块，返回是否结束。 */
function parseSseBlock(block: string, onDelta: (text: string) => void,
                      usage: ChatStreamUsage): boolean {
  let data = ''
  let eventName = ''
  for (const line of block.split('\n')) {
    if (line.startsWith('data:')) data += line.slice(5).trim()
    if (line.startsWith('event:')) eventName = line.slice(6).trim()
  }
  if (eventName === 'error') throw new Error(data || 'stream error')
  if (!data) return false
  if (data === '[DONE]') return true
  const event = JSON.parse(data) as {
    choices?: Array<{ delta?: { content?: string }; finish_reason?: string | null }>
    usage?: { prompt_tokens?: number; completion_tokens?: number }
    error?: string
  }
  if (event.error) throw new Error(event.error)
  const delta = event.choices?.[0]?.delta?.content || ''
  if (delta) onDelta(delta)
  if (event.choices?.[0]?.finish_reason) usage.finishReason = event.choices[0].finish_reason || undefined
  if (event.usage) {
    usage.promptTokens = Number(event.usage.prompt_tokens) || 0
    usage.completionTokens = Number(event.usage.completion_tokens) || 0
  }
  return false
}

/**
 * 真流式对话请求（fetch + ReadableStream）。
 *
 * @param path     API 路径
 * @param body     对话请求
 * @param extraHeaders 额外请求头（外部 API Key 通道使用）
 * @param handlers 流式回调与取消信号
 * @return 用量
 */
async function streamChatRequest(
  path: string,
  body: {
    endpointId: string | number
    model?: string
    messages: ChatMessage[]
    maxTokens?: number
    temperature?: number
  },
  extraHeaders: Record<string, string>,
  handlers: ChatStreamHandlers
): Promise<ChatStreamUsage> {
  const base = import.meta.env.VITE_API_BASE || '/api/v1'
  const response = await fetch(`${base}${path}`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${getToken()}`,
      'X-Tenant-Id': getTenant(),
      ...extraHeaders
    },
    body: JSON.stringify({ ...body, stream: true }),
    signal: handlers.signal
  })
  if (!response.ok || !response.body) {
    const text = await response.text().catch(() => '')
    throw new Error(text || `HTTP ${response.status}`)
  }
  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  const usage: ChatStreamUsage = { promptTokens: 0, completionTokens: 0 }
  let buffer = ''
  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true }).replace(/\r/g, '')
      let index = buffer.indexOf('\n\n')
      while (index >= 0) {
        const block = buffer.slice(0, index)
        buffer = buffer.slice(index + 2)
        if (parseSseBlock(block, handlers.onDelta, usage)) return usage
        index = buffer.indexOf('\n\n')
      }
    }
  } finally {
    reader.releaseLock()
  }
  return usage
}

/**
 * 推理对话（真流式；外部 API Key 通道）。
 *
 * 使用 POST，因此不用 EventSource；同时携带平台 JWT 与端点 API Key。
 */
export async function streamChatInference(body: {
  endpointId: string | number
  model?: string
  messages: ChatMessage[]
  maxTokens?: number
  temperature?: number
}, apiKey: string, handlers: ChatStreamHandlers): Promise<ChatStreamUsage> {
  return streamChatRequest('/inference/chat', body, apiKey ? { 'X-API-Key': apiKey } : {}, handlers)
}

/**
 * 平台会话对话（真流式；JWT + 权限，不要求端点 API Key）。
 *
 * 仅用于平台内聊天客户端；外部调用方继续使用 `streamChatInference`。
 */
export async function streamConsoleChatInference(body: {
  endpointId: string | number
  model?: string
  messages: ChatMessage[]
  maxTokens?: number
  temperature?: number
}, handlers: ChatStreamHandlers): Promise<ChatStreamUsage> {
  return streamChatRequest('/inference/console/chat', body, {}, handlers)
}

/** 轮换端点 API Key（旧 Key 立即失效，新 Key 仅本次返回）。 */
export async function rotateInferenceApiKey(id: string): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/api-key/rotate`)
  return normalizeInferenceInstance(raw)
}

/** 开启临时免密调试。 */
export async function disableInferenceAuth(id: string, minutes = 30): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/auth/disable`, undefined,
    { params: { minutes } })
  return normalizeInferenceInstance(raw)
}

/** 恢复 API Key 鉴权。 */
export async function enableInferenceAuth(id: string): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/auth/enable`)
  return normalizeInferenceInstance(raw)
}

/** 撤销端点 API Key（端点继续运行，调用返回 401）。 */
export async function revokeInferenceApiKey(id: string): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/api-key/revoke`)
  return normalizeInferenceInstance(raw)
}

/** 端点请求统计（内存窗口，重启后重置）。 */
export interface InferenceStats {
  window: string
  requests: number
  errors: number
  errorRate: number
  p50LatencyMs: number
  p95LatencyMs: number
  p50TtftMs: number
  p95TtftMs: number
  promptTokens: number
  completionTokens: number
  currentConcurrency: number
  maxConcurrency: number
  coldWakes: number
  tokensPerSecond: number
}

/** 查询端点请求统计。 */
export async function getInferenceStats(id: string, window = '1h'): Promise<InferenceStats> {
  return api.get<InferenceStats>(`/inference-endpoints/${id}/stats`, { params: { window } })
}

/** 统计趋势点。 */
export interface InferenceStatsPoint {
  time: string
  requests: number
  errors: number
  p50LatencyMs: number
  p95LatencyMs: number
  p50TtftMs: number
  p95TtftMs: number
  promptTokens: number
  completionTokens: number
}

/** 统计趋势。 */
export interface InferenceStatsSeries {
  window: string
  bucketSeconds: number
  points: InferenceStatsPoint[]
}

/** 查询端点请求统计趋势。 */
export async function getInferenceStatsSeries(id: string, window = '1h'): Promise<InferenceStatsSeries> {
  return api.get<InferenceStatsSeries>(`/inference-endpoints/${id}/stats/series`, { params: { window } })
}

/** 端点版本历史。 */
export interface InferenceVersion {
  id: string
  artifactId?: string
  baseModelId?: string
  engine?: string
  loraName?: string
  action: string
  operator?: string
  createdAt?: string
}

interface RawInferenceVersion {
  id: string | number
  artifactId?: string | number | null
  baseModelId?: string | number | null
  engine?: string
  loraName?: string
  action: string
  operator?: string
  createdAt?: string
}

/** 查询端点版本历史。 */
export async function getInferenceVersions(id: string): Promise<InferenceVersion[]> {
  const rows = await api.get<RawInferenceVersion[]>(`/inference-endpoints/${id}/versions`)
  return (rows ?? []).map((v) => ({
    id: String(v.id),
    artifactId: v.artifactId == null ? undefined : String(v.artifactId),
    baseModelId: v.baseModelId == null ? undefined : String(v.baseModelId),
    engine: v.engine,
    loraName: v.loraName,
    action: v.action,
    operator: v.operator,
    createdAt: v.createdAt
  }))
}

/** 切换端点版本（仅 stopped/failed；切换后需 start）。 */
export async function rollbackInference(id: string, artifactId: string | number): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/rollback`, { artifactId })
  return normalizeInferenceInstance(raw)
}

/** 删除推理端点（仅 stopped/failed）。 */
export async function deleteInference(id: string): Promise<void> {
  await api.delete<null>(`/inference-instances/${id}`)
}

/** 唤醒 cold 端点（异步：后端 202，状态另查）。 */
export async function wakeInference(id: string): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/wake`)
  return normalizeInferenceInstance(raw)
}

/** 释放端点显存（停止运行时，保留记录）。 */
export async function releaseInference(id: string): Promise<InferenceInstance> {
  const raw = await api.post<RawInferenceInstance>(`/inference-endpoints/${id}/release`)
  return normalizeInferenceInstance(raw)
}

/** 更新端点（PATCH，仅提交可编辑字段）。 */
export interface UpdateInferenceBody {
  name?: string
  replicas?: number
  gpuCount?: number
  deploymentType?: string
  engine?: InferenceEngine
  precision?: string
  device?: string
  maxLoras?: number
  maxLoraRank?: number
  configJson?: string
}

/** 编辑推理端点（PATCH）。 */
export async function updateInference(id: string, body: UpdateInferenceBody): Promise<InferenceInstance> {
  const raw = await api.patch<RawInferenceInstance>(`/inference-endpoints/${id}`, body)
  return normalizeInferenceInstance(raw)
}
