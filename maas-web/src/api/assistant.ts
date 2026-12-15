/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { toPage, type PageResult, type RawPage } from './types'
import { getTenant, getToken } from '@/utils/token'

/**
 * 智伴（在线助手）API —— assistant-service
 *
 * 会话/消息走统一 Result 解包；对话为 SSE（fetch + ReadableStream，手动带鉴权头）。
 */

/** 会话。 */
export interface Conversation {
  id: string
  tenantId?: string
  title: string
  model?: string
  msgCount?: number
  lastMessageAt?: string
  createdAt?: string
  updatedAt?: string
}

/** 消息。 */
export interface AssistantMessage {
  id: string
  conversationId?: string
  role: 'user' | 'assistant' | 'system'
  content: string
  model?: string
  promptTokens?: number
  completionTokens?: number
  latencyMs?: number
  success?: boolean
  errorMessage?: string
  /** 参考来源（知识库命中） */
  references?: ChatReference[]
  createdAt?: string
}

/** 参考来源。 */
export interface ChatReference {
  slug: string
  title: string
}

/** 会话查询参数。 */
export interface ConversationQueryParams {
  page?: number
  size?: number
  keyword?: string
  from?: string
  to?: string
}

/** 分页查询会话。 */
export async function listConversations(
  params: ConversationQueryParams
): Promise<PageResult<Conversation>> {
  const raw = await api.get<RawPage<Conversation>>('/assistant/conversations', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map((c) => ({ ...c, id: String(c.id) })) }
}

/** 新建会话。 */
export async function createConversation(body: {
  title?: string
  model?: string
}): Promise<Conversation> {
  const raw = await api.post<Conversation>('/assistant/conversations', body)
  return { ...raw, id: String(raw.id) }
}

/** 删除会话（软删）。 */
export async function deleteConversation(id: string): Promise<void> {
  await api.delete<null>(`/assistant/conversations/${id}`)
}

/** 加载会话消息（升序）。 */
export async function listMessages(
  id: string,
  beforeId?: string,
  size = 30
): Promise<AssistantMessage[]> {
  const raw = await api.get<AssistantMessage[]>(`/assistant/conversations/${id}/messages`, {
    params: { beforeId, size }
  })
  return (raw ?? []).map((m) => ({
    ...m,
    id: String(m.id),
    conversationId: m.conversationId == null ? undefined : String(m.conversationId)
  }))
}

/** 页面上下文（P1 上下文感知）。 */
export interface AssistantPageContext {
  /** 页面标识，如 gpu/inference/training/training-detail/dataset */
  page: string
  /** 页面事实摘要（键值，发送给助手作为上下文） */
  facts: Record<string, unknown>
}

/** 流式对话事件回调。 */
export interface StreamHandlers {
  onMeta?: (meta: { messageId: string; conversationId: string }) => void
  onDelta?: (content: string) => void
  onDone?: (done: {
    messageId: string
    promptTokens: number
    completionTokens: number
    latencyMs: number
    references?: ChatReference[]
  }) => void
  onError?: (error: { code: string; message: string }) => void
}

/** SSE 返回值（HTTP 非 2xx 时抛错）。 */
export class AssistantStreamError extends Error {
  code: string

  constructor(code: string, message: string) {
    super(message)
    this.code = code
  }
}

/**
 * 发起流式对话（SSE）。
 *
 * 事件：meta / delta / done / error；HTTP 非 2xx 抛 AssistantStreamError。
 */
export async function streamChat(
  id: string,
  content: string,
  handlers: StreamHandlers,
  context?: AssistantPageContext,
  locale?: string,
  signal?: AbortSignal
): Promise<void> {
  const base = import.meta.env.VITE_API_BASE || '/api/v1'
  const response = await fetch(`${base}/assistant/conversations/${id}/messages`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      Authorization: `Bearer ${getToken()}`,
      'X-Tenant-Id': getTenant()
    },
    body: JSON.stringify({
      content,
      page: context?.page,
      context: context?.facts,
      locale
    }),
    signal
  })
  if (!response.ok) {
    let code = String(response.status)
    let message = `请求失败 (${response.status})`
    try {
      const body = await response.json()
      code = String(body.code ?? code)
      message = body.message ?? message
    } catch {
      // 忽略解析失败
    }
    throw new AssistantStreamError(code, message)
  }
  const reader = response.body?.getReader()
  if (!reader) {
    throw new AssistantStreamError('NO_BODY', 'SSE 响应不可读')
  }
  const decoder = new TextDecoder()
  let buffer = ''
  let event = ''
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    const lines = buffer.split('\n')
    buffer = lines.pop() ?? ''
    for (const line of lines) {
      if (line.startsWith('event:')) {
        event = line.slice(6).trim()
      } else if (line.startsWith('data:')) {
        dispatch(event, line.slice(5).trim(), handlers)
      } else if (line.trim() === '') {
        event = ''
      }
    }
  }
}

/** 分发单个 SSE 事件（内容为 JSON）。 */
function dispatch(event: string, data: string, handlers: StreamHandlers): void {
  if (!data) return
  let payload: unknown
  try {
    payload = JSON.parse(data)
  } catch {
    return
  }
  if (event === 'meta') {
    handlers.onMeta?.(payload as { messageId: string; conversationId: string })
  } else if (event === 'delta') {
    handlers.onDelta?.((payload as { content: string }).content ?? '')
  } else if (event === 'done') {
    handlers.onDone?.(payload as {
      messageId: string
      promptTokens: number
      completionTokens: number
      latencyMs: number
      references?: ChatReference[]
    })
  } else if (event === 'error') {
    handlers.onError?.(payload as { code: string; message: string })
  }
}

/** 模型配置视图。 */
export interface AssistantModelConfig {
  provider: string
  baseUrl: string
  apiKeyMasked: string
  hasApiKey: boolean
  model: string
  temperature?: number
  maxTokens?: number
  source: string
  secretConfigured?: boolean
}

/** 查询生效模型配置。 */
export async function getModelConfig(provider?: string): Promise<AssistantModelConfig> {
  return api.get<AssistantModelConfig>('/assistant/model-config', { params: { provider } })
}

/** 保存模型配置请求（apiKey 留空=保留原密钥）。 */
export interface ModelConfigUpdate {
  provider?: string
  baseUrl: string
  apiKey?: string
  model: string
  temperature?: number
  maxTokens?: number
}

/** 保存当前租户的模型配置。 */
export async function updateModelConfig(body: ModelConfigUpdate): Promise<AssistantModelConfig> {
  return api.put<AssistantModelConfig>('/assistant/model-config', body)
}
/** 规约智伴结果。 */
export interface SpecAssistResult {
  action: string
  text: string
  references: Array<{ slug: string; title: string }>
}

/** 规约智伴：生成/修复/解释。 */
export async function specAssist(body: {
  action: 'generate' | 'fix' | 'explain'
  requirement?: string
  spec?: string
  errors?: string[]
  locale?: string
}): Promise<SpecAssistResult> {
  return api.post<SpecAssistResult>('/assistant/spec-assist', body)
}
/**
 * 镜像规约对话式编辑（SSE）。
 *
 * 事件：meta/delta/done/error；HTTP 非 2xx 抛 AssistantStreamError。
 */
export async function streamSpecChat(
  body: { conversationId: string; message: string; spec: string; locale?: string },
  handlers: StreamHandlers,
  signal?: AbortSignal
): Promise<void> {
  const base = import.meta.env.VITE_API_BASE || '/api/v1'
  const response = await fetch(`${base}/assistant/spec-chat`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      Authorization: `Bearer ${getToken()}`,
      'X-Tenant-Id': getTenant()
    },
    body: JSON.stringify(body),
    signal
  })
  if (!response.ok) {
    let code = String(response.status)
    let message = `请求失败 (${response.status})`
    try { const b = await response.json(); code = String(b.code ?? code); message = b.message ?? message } catch { /* ignore */ }
    throw new AssistantStreamError(code, message)
  }
  const reader = response.body?.getReader()
  if (!reader) throw new AssistantStreamError('NO_BODY', 'SSE 响应不可读')
  const decoder = new TextDecoder()
  let buffer = ''
  let event = ''
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    const lines = buffer.split('\n')
    buffer = lines.pop() ?? ''
    for (const line of lines) {
      if (line.startsWith('event:')) event = line.slice(6).trim()
      else if (line.startsWith('data:')) dispatch(event, line.slice(5).trim(), handlers)
      else if (line.trim() === '') event = ''
    }
  }
}
