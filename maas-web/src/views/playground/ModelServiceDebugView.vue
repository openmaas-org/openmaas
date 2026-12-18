<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 服务级 API 调试台：Chat 同步/SSE、ImageGen 异步任务与 curl/Python 示例。 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  PhArrowDown, PhArrowDownLeft, PhArrowLeft, PhArrowUp, PhArrowUpRight, PhArrowsClockwise, PhChatCircleDots, PhCheckCircle, PhClock, PhCode, PhCopy, PhCube, PhDesktop, PhDownloadSimple, PhFilePlus, PhFingerprint, PhGlobe, PhImage, PhListDashes, PhPaperPlaneRight, PhStop, PhTerminalWindow, PhTrash, PhUploadSimple, PhWarningCircle, PhXCircle
} from '@phosphor-icons/vue'
import { ErrorState, PageHeader } from '@/components/common'
import { listModelServices, type ModelService } from '@/api/modelServices'
import { getBaseModel, listBaseModels, listModelVariants } from '@/api/baseModels'
import type { BaseModel, ModelAssetVariant } from '@/api/types'
import {
  normalizeImageGenTask,
  type CreateImageGenBody, type ImageGenTask, type RawImageGenTask
} from '@/api/imagegen'
import { useToast } from '@/composables/useToast'
import { copyText } from '@/utils/clipboard'
import { newIdempotencyKey } from '@/utils/id'
import { getTenant, getToken } from '@/utils/token'
import { getRuntimeConfig } from '@/config/runtimeConfig'
import { tt } from '@/utils/i18nText'
import { serviceDisplayName } from '@/utils/modelServiceMeta'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const service = ref<ModelService | null>(null)
const loading = ref(true)
const failed = ref(false)
const params = ref<Record<string, unknown>>({})
const serviceId = computed(() => String(route.params.serviceId))
let persistEnabled = false

// -------- Chat --------
type AuthMode = 'platform' | 'apiKey'
const authMode = ref<AuthMode>('platform')
const apiKey = ref('')
const systemPrompt = ref('')
const userPrompt = ref(tt('playground.exampleUserPrompt', '你好，请介绍你自己。'))
const chatStream = ref(true)
const chatLoading = ref(false)
const chatOutput = ref('')
const chatEvents = ref<string[]>([])
const chatUsage = ref('')
const chatLatency = ref(0)
const chatError = ref('')
let chatAbort: AbortController | null = null

// -------- ImageGen --------
const imageBases = ref<BaseModel[]>([])
const imageVariants = ref<ModelAssetVariant[]>([])
const selectedBaseId = ref('')
const selectedBaseModel = ref<BaseModel | null>(null)
const selectedVariantId = ref('')
const imagePrompt = ref(tt('playground.exampleImagePrompt', '一座未来城市，电影感，细节丰富'))
const imageNegative = ref('')
const imageLoading = ref(false)
const imageTask = ref<ImageGenTask | null>(null)
const imageError = ref('')
const imageUrl = ref('')
let imageTimer: ReturnType<typeof setInterval> | null = null
let imageObjectUrl: string | null = null

const config = computed(() => service.value)
const isChat = computed(() => config.value?.capability === 'chat')

/** 调试台默认值：优先快速可取消的小规模参数，而非生产质量默认值。 */
const DEBUG_DEFAULTS: Record<string, unknown> = {
  temperature: 0.7,
  top_p: 0.9,
  max_tokens: 512,
  width: 512,
  height: 512,
  steps: 8,
  cfg: 7,
  scheduler: 'dpmpp-2m-karras'
}

/** 初始化参数默认值。 */
function initParams(item: ModelService): void {
  const next: Record<string, unknown> = {}
  for (const control of item.controls) {
    if (control.default !== undefined) next[control.key] = control.default
  }
  for (const [key, value] of Object.entries(DEBUG_DEFAULTS)) {
    if (key in next) next[key] = value
  }
  params.value = next
}

/** Qwen Image 的快速调试参数与 SDXL 不同。 */
function applyImageDebugDefaults(model: BaseModel): void {
  const qwen = pipelineClass(model).toLowerCase().includes('qwenimage')
  params.value = {
    ...params.value,
    width: 512,
    height: 512,
    steps: qwen ? 4 : 8,
    cfg: qwen ? 4 : 7,
    scheduler: qwen ? 'euler' : 'dpmpp-2m-karras'
  }
}

/** 从平台 tags 提取 diffusers pipeline 类名。 */
function pipelineClass(model: BaseModel): string {
  return (model.tags || []).find((tag) => tag.startsWith('diffusers:'))?.slice(10) || ''
}

/** 读取数值参数。 */
function numberParam(key: string, fallback: number): number {
  const value = Number(params.value[key])
  return Number.isFinite(value) ? value : fallback
}

/** 读取字符串参数。 */
function stringParam(key: string, fallback: string): string {
  const value = params.value[key]
  return typeof value === 'string' && value ? value : fallback
}

onMounted(async () => {
  try {
    const list = await listModelServices()
    const hit = list.find((item) => item.serviceId === serviceId.value) ?? null
    if (!hit) {
      toast.error(tt('playground.serviceNotFound', '服务不存在或当前租户不可见'))
      await router.replace('/playground')
      return
    }
    service.value = hit
    initParams(hit)
    const saved = readSession()
    restoreSession(saved)
    if (hit.capability === 'media_gen') {
      await loadImageBases()
      if (saved?.selectedBaseId && imageBases.value.some((item) => item.id === saved.selectedBaseId)) {
        selectedBaseId.value = saved.selectedBaseId
        await onBaseChange()
        if (saved.selectedVariantId && imageVariants.value.some((item) => item.id === saved.selectedVariantId)) {
          selectedVariantId.value = saved.selectedVariantId
        }
      }
      // 基模切换会应用调试默认值，最后再用会话参数覆盖
      if (saved?.params) params.value = { ...params.value, ...saved.params }
      const queryJob = typeof route.query.jobId === 'string' ? route.query.jobId : ''
      const jobId = queryJob || saved?.jobId
      if (jobId) {
        imageLoading.value = true
        startImagePolling(jobId)
      }
    }
    if (saved) toast.info(tt('playground.sessionRestored', '已恢复上次调试会话'))
    persistEnabled = true
    syncQuery()
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
})

onBeforeUnmount(() => {
  saveSession()
  chatAbort?.abort()
  stopImagePolling()
  if (imageObjectUrl) URL.revokeObjectURL(imageObjectUrl)
})

/** 复制文本。 */
async function copy(text: string, label: string): Promise<void> {
  const ok = await copyText(text)
  if (ok) toast.success(tt('common.copied', '已复制{label}', { label }))
  else toast.error(tt('common.copyFailed', '复制失败'))
}

/** 解析 HTTP 错误，优先展示平台错误码。 */
function parseErrorText(text: string, status: number): string {
  try {
    const body = JSON.parse(text) as { code?: number; message?: string; traceId?: string }
    if (body.code != null || body.message) {
      return [body.code != null ? `[${body.code}]` : '', body.message || text].filter(Boolean).join(' ')
    }
  } catch { /* 非 JSON */ }
  return text || `HTTP ${status}`
}

/** Chat 请求体。 */
function chatBody(): Record<string, unknown> {
  const messages: Array<{ role: string; content: string }> = []
  if (systemPrompt.value.trim()) messages.push({ role: 'system', content: systemPrompt.value.trim() })
  messages.push({ role: 'user', content: userPrompt.value.trim() })
  return {
    endpointId: config.value?.metadata.endpointId,
    messages,
    temperature: numberParam('temperature', 0.7),
    topP: numberParam('top_p', 0.9),
    maxTokens: numberParam('max_tokens', 2048),
    seed: params.value.seed == null || params.value.seed === '' ? undefined : Number(params.value.seed),
    stream: chatStream.value
  }
}

/** 发送 Chat（同步或 SSE）。 */
async function sendChat(): Promise<void> {
  if (!userPrompt.value.trim() || chatLoading.value) return
  if (authMode.value === 'apiKey' && !apiKey.value.trim()) {
    chatError.value = tt('playground.apiKeyRequired', '请填写端点 API Key')
    return
  }
  chatAbort?.abort()
  chatAbort = new AbortController()
  chatLoading.value = true
  chatError.value = ''
  chatOutput.value = ''
  chatEvents.value = []
  chatUsage.value = ''
  chatLatency.value = 0
  const started = performance.now()
  const path = authMode.value === 'platform' ? '/inference/console/chat' : '/inference/chat'
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${getToken()}`,
    'X-Tenant-Id': getTenant()
  }
  if (authMode.value === 'apiKey') headers['X-API-Key'] = apiKey.value.trim()
  const bodyText = JSON.stringify(chatBody())
  let entry: DebugTraceEntry | null = null
  try {
    entry = beginTrace('POST', `${publicApiBase.value}${path}`,
      chatStream.value ? 'chat.sse' : 'chat', headers, bodyText)
    const response = await fetch(`${API_BASE}${path}`, {
      method: 'POST', headers, body: bodyText, signal: chatAbort.signal
    })
    if (!response.ok) {
      const text = await response.text()
      finishTrace(entry, response, text)
      throw new Error(parseErrorText(text, response.status))
    }
    if (!chatStream.value) {
      const text = await response.text()
      finishTrace(entry, response, text)
      const data = JSON.parse(text) as {
        choices?: Array<{ message?: { content?: string } }>
        usage?: { prompt_tokens?: number; completion_tokens?: number; total_tokens?: number }
      }
      chatOutput.value = data.choices?.[0]?.message?.content || JSON.stringify(data, null, 2)
      chatUsage.value = usageText(data.usage)
      chatLatency.value = Math.round(performance.now() - started)
      return
    }
    // 流式响应不能再调用 response.text()，否则 body 会被锁定，readSse 无法 getReader。
    if (!response.body) {
      finishTrace(entry, response)
      throw new Error(tt('playground.noStream', '响应不包含流'))
    }
    attachTraceResponse(entry, response)
    await readSse(response.body, started, entry)
  } catch (e) {
    const message = (e as Error).name === 'AbortError'
      ? tt('playground.cancelled', '已取消')
      : (e as Error).message
    if (entry) failTrace(entry, message)
    chatError.value = message
  } finally {
    chatLoading.value = false
    chatAbort = null
  }
}

/** 读取 SSE 流并聚合文本/用量。 */
async function readSse(stream: ReadableStream<Uint8Array>, started: number, trace?: DebugTraceEntry): Promise<void> {
  const reader = stream.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let done = false
  try {
    while (!done) {
      const { done: ended, value } = await reader.read()
      if (ended) break
      buffer += decoder.decode(value, { stream: true }).replace(/\r/g, '')
      let index = buffer.indexOf('\n\n')
      while (index >= 0) {
        const block = buffer.slice(0, index)
        buffer = buffer.slice(index + 2)
        const dataLines: string[] = []
        let event = ''
        for (const line of block.split('\n')) {
          if (line.startsWith('data:')) dataLines.push(line.slice(5).trim())
          if (line.startsWith('event:')) event = line.slice(6).trim()
        }
        const data = dataLines.join('\n')
        if (data) {
          chatEvents.value.push(data)
          if (data === '[DONE]') { done = true; break }
          try {
            const obj = JSON.parse(data) as {
              choices?: Array<{ delta?: { content?: string }; message?: { content?: string } }>
              usage?: { prompt_tokens?: number; completion_tokens?: number; total_tokens?: number }
              error?: string
            }
            if (obj.error) throw new Error(obj.error)
            const delta = obj.choices?.[0]?.delta?.content || obj.choices?.[0]?.message?.content || ''
            if (delta) chatOutput.value += delta
            if (obj.usage) chatUsage.value = usageText(obj.usage)
          } catch (e) {
            if (event === 'error') throw e
          }
        }
        index = buffer.indexOf('\n\n')
      }
    }
  } finally {
    chatLatency.value = Math.round(performance.now() - started)
    if (trace) {
      trace.durationMs = Math.max(0, Date.now() - trace.at)
      // 中止/异常时也保留已接收的 SSE 内容。
      trace.responseBody = clip(chatEvents.value.join('\n\n'))
    }
    reader.releaseLock()
  }
}

/** 用量文本。 */
function usageText(usage?: { prompt_tokens?: number; completion_tokens?: number; total_tokens?: number }): string {
  if (!usage) return ''
  const total = usage.total_tokens ?? ((usage.prompt_tokens || 0) + (usage.completion_tokens || 0))
  return `prompt=${usage.prompt_tokens ?? 0}, completion=${usage.completion_tokens ?? 0}, total=${total}`
}

/** 停止 Chat。 */
function stopChat(): void {
  chatAbort?.abort()
}

// -------- ImageGen --------

/** 加载可调度图生模型。 */
async function loadImageBases(): Promise<void> {
  try {
    const page = await listBaseModels({ page: 1, size: 100, taskType: 'text-to-image' })
    imageBases.value = page.items
      .filter((model) => (model.assetSummary?.schedulable ?? 0) > 0
        || pipelineClass(model).toLowerCase().includes('qwenimage'))
      .sort((a, b) => baseRank(a) - baseRank(b) || a.name.localeCompare(b.name))
    if (imageBases.value.length) {
      selectedBaseId.value = imageBases.value[0].id
      await onBaseChange()
    }
  } catch {
    imageBases.value = []
  }
}

/** 真实模型优先于 internal-testing/tiny-random 测试模型。 */
function baseRank(model: BaseModel): number {
  let rank = 0
  if (/tiny-random|internal-testing/i.test(model.name)) rank += 10
  if ((model.assetSummary?.schedulable ?? 0) <= 0) rank += 5
  return rank
}

/** 切换基模并加载可调度变体。 */
async function onBaseChange(): Promise<void> {
  imageVariants.value = []
  selectedVariantId.value = ''
  selectedBaseModel.value = null
  if (!selectedBaseId.value) return
  try {
    const [model, variants] = await Promise.all([
      getBaseModel(selectedBaseId.value),
      listModelVariants(selectedBaseId.value)
    ])
    selectedBaseModel.value = model
    imageVariants.value = variants.filter((variant) => variant.schedulable && variant.assetKind === 'base')
    // Qwen-Image 以完整 pipeline 目录分发，没有独立 base 变体；补一个只用于调试请求的虚拟变体。
    if (!imageVariants.value.length && pipelineClass(model).toLowerCase().includes('qwenimage')) {
      imageVariants.value = [{
        id: `pipeline-${model.id}`,
        baseModelId: model.id,
        revision: 'main',
        variant: 'pipeline',
        displayName: tt('playground.sample.qwenImage', 'Qwen-Image · 完整 pipeline'),
        assetKind: 'base',
        recommended: true,
        schedulable: true,
        awaitingAck: false,
        status: 'ready',
        downloadUri: model.modelUri,
        entryDigest: model.checksum,
        sizeBytes: model.sizeBytes
      } as ModelAssetVariant]
    }
    const preferred = imageVariants.value.find((variant) => variant.recommended) || imageVariants.value[0]
    if (preferred) {
      selectedVariantId.value = preferred.id
    } else {
      imageError.value = tt('playground.noSchedulableVariant', '该基模没有可调度变体')
    }
    applyImageDebugDefaults(model)
    if (model.name) {
      imagePrompt.value = imagePrompt.value || ''
    }
  } catch (e) {
    imageError.value = (e as Error).message
  }
}

/** 保证 digest 带 sha256: 前缀。 */
function digest(value?: string | null): string | undefined {
  if (!value) return undefined
  return value.startsWith('sha256:') ? value : `sha256:${value}`
}

/** 构造 ImageGen 请求体。 */
function imageBody(): CreateImageGenBody {
  const variant = imageVariants.value.find((item) => item.id === selectedVariantId.value)
  const hasResolvedVariant = Boolean(variant?.downloadUri && variant?.entryDigest)
  const numericVariant = hasResolvedVariant && /^\d+$/.test(variant?.id || '')
  const fallbackUri = variant?.downloadUri || variant?.storagePrefix || selectedBaseModel.value?.modelUri
  const fallbackDigest = digest(variant?.entryDigest || selectedBaseModel.value?.checksum)
  return {
    modelId: selectedBaseModel.value?.name || service.value?.name || 'imagegen',
    baseModelId: selectedBaseId.value || undefined,
    variantId: numericVariant ? selectedVariantId.value : undefined,
    baseModelUri: numericVariant ? undefined : fallbackUri,
    baseDigest: numericVariant ? undefined : fallbackDigest,
    prompt: imagePrompt.value.trim(),
    negativePrompt: imageNegative.value.trim() || undefined,
    width: numberParam('width', 1024),
    height: numberParam('height', 1024),
    steps: numberParam('steps', 30),
    cfg: numberParam('cfg', 7),
    seed: params.value.seed == null || params.value.seed === '' ? undefined : Number(params.value.seed),
    scheduler: stringParam('scheduler', 'dpmpp-2m-karras')
  }
}

/** 图片接口原始请求：记录完整网络过程，并返回 Result.data。 */
async function imageJson<T>(path: string, method: string, body: unknown | undefined,
                            kind: string, idempotencyKey?: string): Promise<T> {
  const headers: Record<string, string> = {
    Authorization: `Bearer ${getToken()}`,
    'X-Tenant-Id': getTenant()
  }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey
  const bodyText = body === undefined ? undefined : JSON.stringify(body)
  const entry = beginTrace(method, `${publicApiBase.value}${path}`, kind, headers, bodyText)
  try {
    const response = await fetch(`${API_BASE}${path}`, { method, headers, body: bodyText })
    const text = await response.text()
    finishTrace(entry, response, text)
    if (!response.ok) throw new Error(parseErrorText(text, response.status))
    return (JSON.parse(text) as { data: T }).data
  } catch (e) {
    failTrace(entry, (e as Error).message)
    throw e
  }
}

/** 读取图片 Blob，并记录网络过程。 */
async function imageBlob(id: string): Promise<Blob> {
  const headers: Record<string, string> = {
    Authorization: `Bearer ${getToken()}`,
    'X-Tenant-Id': getTenant()
  }
  const path = `/imagegen/tasks/${id}/image`
  const entry = beginTrace('GET', `${publicApiBase.value}${path}`, 'imagegen.image', headers)
  try {
    const response = await fetch(`${API_BASE}${path}`, { headers })
    const blob = await response.blob()
    finishTrace(entry, response, `[${blob.type || 'image'} ${blob.size} bytes]`)
    if (!response.ok) throw new Error(`HTTP ${response.status}`)
    return blob
  } catch (e) {
    failTrace(entry, (e as Error).message)
    throw e
  }
}

/** 提交生图任务并轮询。 */
async function submitImage(): Promise<void> {
  if (!imagePrompt.value.trim() || imageLoading.value) return
  if (!selectedBaseId.value || !selectedVariantId.value) {
    imageError.value = tt('playground.selectBaseAndVariant', '请选择基模和可调度变体')
    return
  }
  imageLoading.value = true
  imageError.value = ''
  imageTask.value = null
  clearImage()
  try {
    const task = normalizeImageGenTask(await imageJson<RawImageGenTask>(
      '/imagegen/generations', 'POST', imageBody(), 'imagegen.submit', newIdempotencyKey()))
    imageTask.value = task
    startImagePolling(task.id)
  } catch (e) {
    imageError.value = (e as Error).message
    imageLoading.value = false
  }
}

/** 轮询任务直到终态。 */
function startImagePolling(id: string): void {
  stopImagePolling()
  imageTimer = setInterval(() => { void pollImage(id) }, 2000)
  void pollImage(id)
}

/** 查询任务状态。 */
async function pollImage(id: string): Promise<void> {
  try {
    const task = normalizeImageGenTask(await imageJson<RawImageGenTask>(
      `/imagegen/tasks/${id}`, 'GET', undefined, 'imagegen.poll'))
    imageTask.value = task
    if (['succeeded', 'failed', 'cancelled'].includes(task.status)) {
      stopImagePolling()
      imageLoading.value = false
      if (task.status === 'succeeded') await loadImage(task.id)
      if (task.status === 'failed') imageError.value = task.errorMessage || task.errorCode || tt('playground.generateFailed', '生成失败')
    }
  } catch (e) {
    imageError.value = (e as Error).message
    stopImagePolling()
    imageLoading.value = false
  }
}

/** 读取成功图片。 */
async function loadImage(id: string): Promise<void> {
  try {
    const blob = await imageBlob(id)
    clearImage()
    imageObjectUrl = URL.createObjectURL(blob)
    imageUrl.value = imageObjectUrl
  } catch {
    // 产物可能延迟可读，下一轮或手动刷新
  }
}

/** 取消任务。 */
async function cancelImage(): Promise<void> {
  if (!imageTask.value) return
  try {
    imageTask.value = normalizeImageGenTask(await imageJson<RawImageGenTask>(
      `/imagegen/tasks/${imageTask.value.id}/cancel`, 'POST', undefined, 'imagegen.cancel'))
    stopImagePolling()
    imageLoading.value = false
  } catch (e) {
    imageError.value = (e as Error).message
  }
}

/** 清理图片 URL 与轮询。 */
function clearImage(): void {
  if (imageObjectUrl) URL.revokeObjectURL(imageObjectUrl)
  imageObjectUrl = null
  imageUrl.value = ''
}

function stopImagePolling(): void {
  if (imageTimer) { clearInterval(imageTimer); imageTimer = null }
}

// -------- Examples --------

type RunEnv = 'host' | 'container'
type ExampleLang = 'curl' | 'python'
const runEnv = ref<RunEnv>('host')
const hostGateway = ref(getRuntimeConfig().gatewayBaseUrl)
const exampleLang = ref<ExampleLang>('curl')

const baseUrl = computed(() => runEnv.value === 'host'
  ? hostGateway.value.replace(/\/$/, '')
  : 'http://maas-gateway:8080')

const needsToken = computed(() => (isChat.value ? authMode.value === 'platform' : true))

const API_BASE = import.meta.env.VITE_API_BASE || '/api/v1'
const publicApiBase = computed(() => `${hostGateway.value.replace(/\/$/, '')}/api/v1`)

interface DebugTraceEntry {
  id: number
  at: number
  method: string
  url: string
  kind: string
  requestHeaders: Record<string, string>
  requestBody?: string
  status?: number
  statusText?: string
  responseHeaders?: Record<string, string>
  responseBody?: string
  durationMs?: number
  traceId?: string
  error?: string
}

const MAX_TRACES = 100
const traces = ref<DebugTraceEntry[]>([])
const traceVisible = ref(false)
const activeTrace = ref<number | null>(null)
let traceSeq = 0

const lastTrace = computed(() => traces.value[traces.value.length - 1] || null)
const activeTraceEntry = computed(() => traces.value.find((entry) => entry.id === activeTrace.value) || null)
const traceRows = computed(() => traces.value.slice().reverse())

/** 脱敏请求头。 */
function maskHeaders(headers: Record<string, string>): Record<string, string> {
  const masked: Record<string, string> = {}
  for (const [key, value] of Object.entries(headers)) {
    masked[key] = /authorization|api-key|cookie/i.test(key) ? '••••••' : value
  }
  return masked
}

/** 开始记录一次请求。 */
function beginTrace(method: string, url: string, kind: string,
                    headers: Record<string, string>, body?: string): DebugTraceEntry {
  const entry: DebugTraceEntry = {
    id: ++traceSeq,
    at: Date.now(),
    method,
    url,
    kind,
    requestHeaders: maskHeaders(headers),
    requestBody: body
  }
  traces.value.push(entry)
  if (traces.value.length > MAX_TRACES) {
    traces.value.splice(0, traces.value.length - MAX_TRACES)
  }
  return entry
}

/** 写入响应摘要。 */
function attachTraceResponse(entry: DebugTraceEntry, response: Response): void {
  entry.status = response.status
  entry.statusText = response.statusText
  const headers: Record<string, string> = {}
  response.headers.forEach((value, key) => {
    if (/content-type|content-length|trace|cache-control/i.test(key)) headers[key] = value
  })
  entry.responseHeaders = headers
  entry.traceId = response.headers.get('x-trace-id') || response.headers.get('traceid') || undefined
}

/** 结束记录并写入响应体。 */
function finishTrace(entry: DebugTraceEntry, response: Response, body?: string): void {
  attachTraceResponse(entry, response)
  entry.durationMs = Math.max(0, Date.now() - entry.at)
  entry.responseBody = body == null ? undefined : clip(body)
  if (!entry.traceId && body) {
    try {
      const parsed = JSON.parse(body) as { traceId?: string }
      entry.traceId = parsed.traceId
    } catch { /* 非 JSON */ }
  }
}

/** 记录失败。 */
function failTrace(entry: DebugTraceEntry, message: string): void {
  entry.error = message
  if (entry.durationMs == null) entry.durationMs = Math.max(0, Date.now() - entry.at)
}

/** 限制日志长度，避免大响应卡顿。 */
function clip(text: string, max = 20000): string {
  return text.length > max ? `${text.slice(0, max)}\n${tt('playground.truncated', '…（已截断）')}` : text
}

/** 响应体格式化。 */
function prettyBody(body?: string): string {
  if (!body) return '—'
  try { return JSON.stringify(JSON.parse(body), null, 2) } catch { return body }
}

/** 请求头格式化。 */
function formatHeaders(headers?: Record<string, string>): string {
  if (!headers || !Object.keys(headers).length) return '—'
  return Object.entries(headers).map(([key, value]) => `${key}: ${value}`).join('\n')
}

/** 网络动作名称。 */
function kindLabel(kind: string): string {
  const labels: Record<string, string> = {
    chat: 'chat',
    'chat.sse': 'chat SSE',
    'imagegen.submit': tt('playground.netKind.imagegen.submit', '生图提交'),
    'imagegen.poll': tt('playground.netKind.imagegen.poll', '生图轮询'),
    'imagegen.cancel': tt('playground.netKind.imagegen.cancel', '生图取消'),
    'imagegen.image': tt('playground.netKind.imagegen.image', '读取图片')
  }
  return labels[kind] || kind
}

/** HTTP 方法图标。 */
function methodIcon(method: string) {
  return method === 'POST' ? PhArrowUp : PhArrowDown
}

/** 网络动作图标。 */
function kindIcon(kind: string) {
  if (kind === 'chat' || kind === 'chat.sse') return PhChatCircleDots
  if (kind === 'imagegen.submit') return PhUploadSimple
  if (kind === 'imagegen.poll') return PhArrowsClockwise
  if (kind === 'imagegen.cancel') return PhStop
  if (kind === 'imagegen.image') return PhImage
  return PhGlobe
}

/** 状态图标。 */
function statusIcon(entry: DebugTraceEntry) {
  if (entry.error || (entry.status != null && entry.status >= 400)) return PhXCircle
  if (entry.status != null) return PhCheckCircle
  return PhClock
}

/** 清空网络记录。 */
function clearTraces(): void {
  traces.value = []
  activeTrace.value = null
}

const authHeader = computed(() => needsToken.value
  ? `-H "Authorization: Bearer $MAAS_TOKEN"`
  : `-H "X-API-Key: $ENDPOINT_API_KEY"`)

const curlSetup = computed(() => {
  const lines = [`export MAAS_URL="\${MAAS_URL:-${baseUrl.value}}"`]
  if (needsToken.value) {
    lines.push(
      'export MAAS_USER="${MAAS_USER:-admin}"',
      'export MAAS_PASS="${MAAS_PASS:-<password>}"',
      'if [ -z "${MAAS_TOKEN:-}" ]; then',
      '  export MAAS_TOKEN=$(curl -sS -X POST "$MAAS_URL/api/v1/auth/token" \\',
      '    -H "Content-Type: application/json" \\',
      '    -d "{\\"username\\":\\"$MAAS_USER\\",\\"password\\":\\"$MAAS_PASS\\"}" \\',
      `    | grep -o '"token":"[^"]*"' | cut -d'"' -f4)`,
      `  [ -n "$MAAS_TOKEN" ] || { echo '${tt('playground.script.loginFailed', '登录失败')}'; exit 1; }`,
      'fi'
    )
  } else {
    lines.push('export ENDPOINT_API_KEY="${ENDPOINT_API_KEY:-<endpoint-api-key>}"')
  }
  if (!isChat.value) {
    lines.push('export IDEMPOTENCY_KEY="${IDEMPOTENCY_KEY:-debug-$(date +%s%N)}"')
  }
  return lines.join('\n')
})

const curlBody = (body: unknown): string => `  -d @- <<'JSON'\n${JSON.stringify(body, null, 2)}\nJSON`

const chatCurl = computed(() => {
  const path = authMode.value === 'platform'
    ? '$MAAS_URL/api/v1/inference/console/chat'
    : '$MAAS_URL/api/v1/inference/chat'
  const streamFlag = chatStream.value ? ' -N' : ''
  return `${curlSetup.value}\n\ncurl${streamFlag} -X POST "${path}" \\
  ${authHeader.value} \\
  -H "Content-Type: application/json" \\
${curlBody(chatBody())}`
})

const imageCurl = computed(() => `${curlSetup.value}\n\ncurl -X POST "$MAAS_URL/api/v1/imagegen/generations" \\
  -H "Authorization: Bearer $MAAS_TOKEN" \\
  -H "Idempotency-Key: $IDEMPOTENCY_KEY" \\
  -H "Content-Type: application/json" \\
${curlBody(imageBody())}`)

const pythonPrelude = computed(() => {
  const base = `import json, os, time, uuid, requests\n\nBASE_URL = os.getenv("MAAS_URL", "${baseUrl.value}")\n`
  if (needsToken.value) {
    return base + `USERNAME = os.getenv("MAAS_USER", "admin")
PASSWORD = os.getenv("MAAS_PASS", "<password>")
TOKEN = os.getenv("MAAS_TOKEN")
if not TOKEN:
    resp = requests.post(BASE_URL + "/api/v1/auth/token", json={"username": USERNAME, "password": PASSWORD})
    resp.raise_for_status()
    TOKEN = resp.json()["token"]
headers = {"Authorization": f"Bearer {TOKEN}"}
`
  }
  return base + `API_KEY = os.getenv("ENDPOINT_API_KEY", "<endpoint-api-key>")
headers = {"X-API-Key": API_KEY}
`
})

const pythonJson = (body: unknown): string => {
  return `json.loads(${JSON.stringify(JSON.stringify(body, null, 2))})`
}

const chatPython = computed(() => {
  const path = authMode.value === 'platform'
    ? '/api/v1/inference/console/chat'
    : '/api/v1/inference/chat'
  const call = chatStream.value
    ? `with requests.post(BASE_URL + "${path}", headers=headers, json=body, stream=True) as r:
    r.raise_for_status()
    for line in r.iter_lines(decode_unicode=True):
        if line and line.startswith("data:"):
            data = line[5:].strip()
            if data == "[DONE]":
                break
            event = json.loads(data)
            print(event.get("choices", [{}])[0].get("delta", {}).get("content", ""), end="")`
    : `r = requests.post(BASE_URL + "${path}", headers=headers, json=body)
r.raise_for_status()
print(r.json()["data"]["choices"][0]["message"]["content"])`
  return `${pythonPrelude.value}
body = ${pythonJson(chatBody())}

${call}`
})

const imagePython = computed(() => `${pythonPrelude.value}
body = ${pythonJson(imageBody())}
headers["Idempotency-Key"] = os.getenv("IDEMPOTENCY_KEY") or f"debug-{uuid.uuid4()}"

task = requests.post(BASE_URL + "/api/v1/imagegen/generations", headers=headers, json=body).json()["data"]
task_id = task["id"]
print("task", task_id)
while True:
    task = requests.get(BASE_URL + f"/api/v1/imagegen/tasks/{task_id}", headers=headers).json()["data"]
    if task["status"] in ("succeeded", "failed", "cancelled"):
        break
    time.sleep(2)
print(task)`)

const currentScript = computed(() => {
  if (exampleLang.value === 'curl') return isChat.value ? chatCurl.value : imageCurl.value
  return isChat.value ? chatPython.value : imagePython.value
})

const scriptFilename = computed(() => {
  const type = isChat.value ? 'chat' : 'imagegen'
  return `maas-${type}-debug.${exampleLang.value === 'curl' ? 'sh' : 'py'}`
})

const writePath = computed(() => exampleLang.value === 'curl' ? '/tmp/api_debug.sh' : '/tmp/api_debug.py')

const writeCommand = computed(() => {
  const fence = exampleLang.value === 'curl' ? 'SCRIPT' : 'PY'
  const run = exampleLang.value === 'curl' ? `bash ${writePath.value}` : `python3 ${writePath.value}`
  return `cat > ${writePath.value} <<'${fence}'
${currentScript.value}
${fence}
${run}`
})

/** 下载完整脚本。 */
function downloadScript(): void {
  const blob = new Blob([currentScript.value], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = scriptFilename.value
  link.click()
  URL.revokeObjectURL(url)
}

interface DebugSessionV1 {
  v: 1
  params: Record<string, unknown>
  systemPrompt: string
  userPrompt: string
  chatStream: boolean
  chatOutput: string
  chatEvents: string[]
  chatUsage: string
  chatLatency: number
  chatError: string
  authMode: AuthMode
  imagePrompt: string
  imageNegative: string
  selectedBaseId: string
  selectedVariantId: string
  jobId?: string
  traces: DebugTraceEntry[]
  traceVisible: boolean
  runEnv: RunEnv
  hostGateway: string
  exampleLang: ExampleLang
}

function storageKey(): string {
  return `maas.debug.${serviceId.value}`
}

/** 读取本次标签页的调试会话。 */
function readSession(): DebugSessionV1 | null {
  try {
    const raw = sessionStorage.getItem(storageKey())
    if (!raw) return null
    const parsed = JSON.parse(raw) as DebugSessionV1
    return parsed?.v === 1 ? parsed : null
  } catch {
    return null
  }
}

/** 恢复会话中的表单、输出和网络记录；任务由 jobId 单独恢复。 */
function restoreSession(data: DebugSessionV1 | null): void {
  if (!data) return
  if (data.params) params.value = { ...params.value, ...data.params }
  systemPrompt.value = data.systemPrompt || ''
  userPrompt.value = data.userPrompt || userPrompt.value
  chatStream.value = data.chatStream !== false
  chatOutput.value = data.chatOutput || ''
  chatEvents.value = Array.isArray(data.chatEvents) ? data.chatEvents.slice(-200) : []
  chatUsage.value = data.chatUsage || ''
  chatLatency.value = Number(data.chatLatency) || 0
  chatError.value = data.chatError || ''
  authMode.value = data.authMode === 'apiKey' ? 'apiKey' : 'platform'
  imagePrompt.value = data.imagePrompt || imagePrompt.value
  imageNegative.value = data.imageNegative || ''
  selectedBaseId.value = data.selectedBaseId || ''
  selectedVariantId.value = data.selectedVariantId || ''
  traces.value = Array.isArray(data.traces) ? data.traces.slice(-50).map((t) => ({
    ...t,
    requestBody: t.requestBody ? clip(t.requestBody, 4000) : undefined,
    responseBody: t.responseBody ? clip(t.responseBody, 4000) : undefined
  })) : []
  traceSeq = traces.value.reduce((max, entry) => Math.max(max, entry.id || 0), 0)
  traceVisible.value = route.query.detail === '1' || Boolean(data.traceVisible)
  runEnv.value = data.runEnv === 'container' ? 'container' : 'host'
  if (data.hostGateway) hostGateway.value = data.hostGateway
  exampleLang.value = data.exampleLang === 'python' ? 'python' : 'curl'
}

/** 持久化调试会话；不保存 API Key/密码/Token。 */
function saveSession(): void {
  if (!persistEnabled || !service.value) return
  try {
    const payload: DebugSessionV1 = {
      v: 1,
      params: params.value,
      systemPrompt: systemPrompt.value,
      userPrompt: userPrompt.value,
      chatStream: chatStream.value,
      chatOutput: chatOutput.value,
      chatEvents: chatEvents.value.slice(-200),
      chatUsage: chatUsage.value,
      chatLatency: chatLatency.value,
      chatError: chatError.value,
      authMode: authMode.value,
      imagePrompt: imagePrompt.value,
      imageNegative: imageNegative.value,
      selectedBaseId: selectedBaseId.value,
      selectedVariantId: selectedVariantId.value,
      jobId: imageTask.value?.id,
      traces: traces.value.slice(-50).map((entry) => ({
        ...entry,
        requestBody: entry.requestBody ? clip(entry.requestBody, 4000) : undefined,
        responseBody: entry.responseBody ? clip(entry.responseBody, 4000) : undefined
      })),
      traceVisible: traceVisible.value,
      runEnv: runEnv.value,
      hostGateway: hostGateway.value,
      exampleLang: exampleLang.value
    }
    sessionStorage.setItem(storageKey(), JSON.stringify(payload))
  } catch {
    // sessionStorage 满或不可用时忽略
  }
}

let persistTimer: ReturnType<typeof setTimeout> | null = null
function schedulePersist(): void {
  if (!persistEnabled) return
  if (persistTimer) clearTimeout(persistTimer)
  persistTimer = setTimeout(saveSession, 250)
}

/** 同步 jobId/detail 到 URL，支持刷新和分享。 */
function syncQuery(): void {
  if (!persistEnabled) return
  const query = { ...route.query }
  if (imageTask.value?.id) query.jobId = imageTask.value.id
  else delete query.jobId
  if (traceVisible.value) query.detail = '1'
  else delete query.detail
  const current = JSON.stringify({ jobId: route.query.jobId, detail: route.query.detail })
  const next = JSON.stringify({ jobId: query.jobId, detail: query.detail })
  if (current !== next) void router.replace({ path: route.path, query })
}

watch([
  params, systemPrompt, userPrompt, chatStream, chatOutput, chatEvents, chatUsage, chatLatency,
  authMode, imagePrompt, imageNegative, selectedBaseId, selectedVariantId, imageTask,
  traces, traceVisible, runEnv, hostGateway, exampleLang
], () => {
  schedulePersist()
  syncQuery()
}, { deep: true })

const parameterControls = computed(() => {
  if (!service.value) return []
  if (isChat.value) return service.value.controls.filter((c) => ['temperature', 'top_p', 'max_tokens', 'seed'].includes(c.key))
  return service.value.controls.filter((c) => ['width', 'height', 'steps', 'cfg', 'seed', 'scheduler'].includes(c.key))
})

function controlOptions(control: { options?: Array<{ value: unknown; label: string }> }): Array<{ value: unknown; label: string }> {
  return control.options || []
}
</script>

<template>
  <div>
    <PageHeader :title="`${service ? serviceDisplayName(service) : tt('playground.debug', 'API 调试')} · API Debug`"
      :subtitle="service ? `${service.capability} · ${service.serviceId}` : ''">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/playground')">
          <PhArrowLeft :size="15" />{{ tt('playground.backToCatalog', '返回模型体验') }}
        </button>
        <button class="btn" type="button" @click="router.push(`/playground/service/${serviceId}`)">
          <PhTerminalWindow :size="15" />{{ tt('playground.serviceDetail', '服务详情') }}
        </button>
      </template>
    </PageHeader>

    <ErrorState v-if="failed" :message="tt('common.loadFailed', '数据加载失败')" @retry="() => router.go(0)" />
    <p v-else-if="loading" class="muted">{{ tt('common.loading', '加载中...') }}</p>

    <template v-else-if="service">
      <div class="debug-grid">
        <section class="panel">
          <h3 class="panel__title"><PhChatCircleDots v-if="isChat" :size="18" /><PhImage v-else :size="18" />
            {{ tt('playground.requestBuilder', '请求参数') }}
          </h3>

          <template v-if="isChat">
            <label class="field">
              <span>{{ tt('playground.authMode', '认证方式') }}</span>
              <select v-model="authMode" class="control">
                <option value="platform">{{ tt('playground.platformSession', '平台会话（JWT）') }}</option>
                <option value="apiKey">{{ tt('playground.endpointApiKey', '端点 API Key') }}</option>
              </select>
            </label>
            <label v-if="authMode === 'apiKey'" class="field">
              <span>API Key</span>
              <input v-model="apiKey" type="password" class="control" placeholder="X-API-Key" />
            </label>
            <label class="field">
              <span>{{ tt('playground.systemPrompt', 'System Prompt') }}</span>
              <textarea v-model="systemPrompt" class="control" rows="2" :placeholder="tt('playground.optional', '可选')" />
            </label>
            <label class="field">
              <span>User Prompt</span>
              <textarea v-model="userPrompt" class="control" rows="5" />
            </label>
            <div class="param-grid">
              <label v-for="control in parameterControls" :key="control.key" class="field">
                <span>{{ control.key }}</span>
                <select v-if="control.type === 'enum' || control.options" v-model="params[control.key]" class="control">
                  <option v-for="option in controlOptions(control)" :key="String(option.value)" :value="option.value">{{ option.label }}</option>
                </select>
                <input v-else v-model="params[control.key]" type="number" class="control" :step="control.step || 'any'" />
              </label>
            </div>
            <label class="check"><input v-model="chatStream" type="checkbox" />{{ tt('playground.streamSse', 'SSE 流式') }}</label>
            <div class="actions">
              <button class="btn btn--primary" type="button" :disabled="chatLoading || !userPrompt.trim()" @click="sendChat">
                <PhPaperPlaneRight :size="15" />{{ tt('playground.send', '发送') }}
              </button>
              <button v-if="chatLoading" class="btn btn--danger" type="button" @click="stopChat">
                <PhStop :size="15" />{{ tt('playground.cancel', '取消') }}
              </button>
            </div>
          </template>

          <template v-else>
            <label class="field">
              <span>{{ tt('playground.baseModel', '基模') }}</span>
              <select v-model="selectedBaseId" class="control" @change="onBaseChange">
                <option v-for="model in imageBases" :key="model.id" :value="model.id">{{ model.name }}</option>
              </select>
            </label>
            <label class="field">
              <span>{{ tt('playground.variant', '可调度变体') }}</span>
              <select v-model="selectedVariantId" class="control">
                <option v-for="variant in imageVariants" :key="variant.id" :value="variant.id">{{ variant.displayName || variant.variant }}</option>
              </select>
            </label>
            <label class="field">
              <span>Prompt</span>
              <textarea v-model="imagePrompt" class="control" rows="5" />
            </label>
            <label class="field">
              <span>{{ tt('playground.negativePrompt', 'Negative Prompt') }}</span>
              <textarea v-model="imageNegative" class="control" rows="2" />
            </label>
            <div class="param-grid">
              <label v-for="control in parameterControls" :key="control.key" class="field">
                <span>{{ control.key }}</span>
                <select v-if="control.type === 'enum' || control.options" v-model="params[control.key]" class="control">
                  <option v-for="option in controlOptions(control)" :key="String(option.value)" :value="option.value">{{ option.label }}</option>
                </select>
                <input v-else v-model="params[control.key]" type="number" class="control" :step="control.step || 'any'" />
              </label>
            </div>
            <div class="actions">
              <button class="btn btn--primary" type="button" :disabled="imageLoading || !imagePrompt.trim()" @click="submitImage">
                <PhPaperPlaneRight :size="15" />{{ tt('playground.submitJob', '提交任务') }}
              </button>
              <button v-if="imageLoading" class="btn btn--danger" type="button" @click="cancelImage">
                <PhStop :size="15" />{{ tt('playground.cancel', '取消') }}
              </button>
            </div>
          </template>
        </section>

        <section class="panel">
          <div class="panel__head">
            <h3 class="panel__title">{{ tt('playground.result', '响应结果') }}</h3>
            <span class="spacer" />
            <button class="link" type="button" @click="traceVisible = !traceVisible">
              <PhListDashes :size="13" />{{ traceVisible ? tt('playground.hideDetail', '收起详细') : tt('playground.showDetail', '详细模式') }}
            </button>
          </div>
          <p v-if="lastTrace" class="trace-summary">
            <component :is="methodIcon(lastTrace.method)" :size="14" />
            <strong>{{ lastTrace.method }}</strong>
            <code :title="lastTrace.url">{{ lastTrace.url }}</code>
            <component :is="statusIcon(lastTrace)" :size="14"
              :class="lastTrace.status && lastTrace.status < 400 ? 'ok' : 'bad'" />
            <span>{{ lastTrace.status ?? '—' }}</span>
            <span>{{ lastTrace.durationMs ?? 0 }} ms</span>
          </p>
          <template v-if="isChat">
            <p v-if="chatError" class="error"><PhWarningCircle :size="15" />{{ chatError }}</p>
            <pre v-if="chatOutput" class="output">{{ chatOutput }}</pre>
            <p v-else-if="!chatLoading" class="muted">{{ tt('playground.noResponse', '发送请求后在此查看响应') }}</p>
            <p v-if="chatLoading" class="muted">{{ tt('playground.waiting', '等待响应…') }}</p>
            <div v-if="chatUsage || chatLatency" class="meta">
              <span v-if="chatUsage">{{ chatUsage }}</span>
              <span v-if="chatLatency">{{ chatLatency }} ms</span>
            </div>
            <details v-if="chatEvents.length" class="events">
              <summary>{{ tt('playground.rawEvents', '原始 SSE 事件') }}（{{ chatEvents.length }}）</summary>
              <pre>{{ chatEvents.join('\n') }}</pre>
            </details>
          </template>

          <template v-else>
            <p v-if="imageError" class="error"><PhWarningCircle :size="15" />{{ imageError }}</p>
            <div v-if="imageTask" class="job">
              <p><strong>ID</strong> <span class="mono">{{ imageTask.id }}</span></p>
              <p><strong>{{ tt('common.status', '状态') }}</strong> {{ imageTask.status }}</p>
              <p v-if="imageTask.errorMessage" class="error">{{ imageTask.errorCode }} {{ imageTask.errorMessage }}</p>
              <div v-if="imageUrl" class="image-wrap"><img :src="imageUrl" alt="generated" /></div>
              <details class="events">
                <summary>{{ tt('playground.rawTask', '任务 JSON') }}</summary>
                <pre>{{ JSON.stringify(imageTask, null, 2) }}</pre>
              </details>
            </div>
            <p v-else-if="!imageLoading" class="muted">{{ tt('playground.noResponse', '提交任务后在此查看响应') }}</p>
          </template>
        </section>

        <section v-if="traceVisible" class="panel panel--wide trace-panel">
          <div class="panel__head">
            <h3 class="panel__title"><PhGlobe :size="18" />{{ tt('playground.network', '网络') }}</h3>
            <span class="spacer" />
            <span class="trace-count">{{ traces.length }} {{ tt('playground.requests', '条请求') }}</span>
            <button class="link" type="button" :disabled="!traces.length" @click="clearTraces">
              <PhTrash :size="13" />{{ tt('playground.clear', '清空') }}
            </button>
          </div>
          <p v-if="!traces.length" class="muted">{{ tt('playground.noRequests', '暂无请求记录') }}</p>
          <template v-else>
            <div class="trace-table-wrap">
              <table class="trace-table">
                <thead>
                  <tr>
                    <th>{{ tt('playground.time', '时间') }}</th>
                    <th>{{ tt('playground.method', '方法') }}</th>
                    <th>{{ tt('playground.kind', '类型') }}</th>
                    <th>URL</th>
                    <th>{{ tt('common.status', '状态') }}</th>
                    <th>{{ tt('playground.duration', '耗时') }}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="entry in traceRows" :key="entry.id"
                    :class="{ 'is-active': activeTrace === entry.id }" @click="activeTrace = entry.id">
                    <td>{{ new Date(entry.at).toLocaleTimeString() }}</td>
                    <td class="mono"><component :is="methodIcon(entry.method)" :size="13" />{{ entry.method }}</td>
                    <td><component :is="kindIcon(entry.kind)" :size="13" />{{ kindLabel(entry.kind) }}</td>
                    <td class="trace-url" :title="entry.url">{{ entry.url }}</td>
                    <td :class="entry.status && entry.status < 400 ? 'ok' : (entry.status ? 'bad' : '')">
                      <component :is="statusIcon(entry)" :size="13" />{{ entry.status ?? '—' }}
                    </td>
                    <td>{{ entry.durationMs ?? 0 }} ms</td>
                  </tr>
                </tbody>
              </table>
            </div>

            <div v-if="activeTraceEntry" class="trace-detail">
              <div class="trace-detail__head">
                <code>{{ activeTraceEntry.method }} {{ activeTraceEntry.url }}</code>
                <button class="link" type="button" @click="copy(activeTraceEntry.url, 'URL')">
                  <PhCopy :size="13" />{{ tt('playground.copyUrl', '复制 URL') }}
                </button>
              </div>
              <p v-if="activeTraceEntry.error" class="error">{{ activeTraceEntry.error }}</p>
              <p v-if="activeTraceEntry.traceId" class="muted mono"><PhFingerprint :size="13" /> traceId: {{ activeTraceEntry.traceId }}</p>
              <div class="trace-grid">
                <div>
                  <h4><PhArrowUpRight :size="14" />{{ tt('playground.requestHeaders', '请求头') }}</h4>
                  <pre>{{ formatHeaders(activeTraceEntry.requestHeaders) }}</pre>
                </div>
                <div>
                  <h4><PhArrowDownLeft :size="14" />{{ tt('playground.responseHeaders', '响应头') }}</h4>
                  <pre>{{ formatHeaders(activeTraceEntry.responseHeaders) }}</pre>
                </div>
              </div>
              <h4><PhCode :size="14" />{{ tt('playground.requestBody', '请求体') }}</h4>
              <pre>{{ prettyBody(activeTraceEntry.requestBody) }}</pre>
              <h4><PhCode :size="14" />{{ tt('playground.responseBody', '响应体') }}</h4>
              <pre>{{ prettyBody(activeTraceEntry.responseBody) }}</pre>
            </div>
          </template>
        </section>

        <section class="panel panel--wide">
          <div class="panel__head">
            <h3 class="panel__title"><PhTerminalWindow :size="18" />{{ tt('playground.examples', '完整可运行示例') }}</h3>
            <span class="spacer" />
            <label class="gateway-field">
              <span>{{ tt('playground.gateway', '网关地址') }}</span>
              <input v-if="runEnv === 'host'" v-model="hostGateway" class="gateway-input" />
              <code v-else class="gateway-input">http://maas-gateway:8080</code>
            </label>
            <div class="segmented" role="group" :aria-label="tt('playground.runEnv', '运行环境')">
              <button type="button" :class="{ on: runEnv === 'host' }" @click="runEnv = 'host'">
                <PhDesktop :size="13" />{{ tt('playground.host', '宿主机') }}
              </button>
              <button type="button" :class="{ on: runEnv === 'container' }" @click="runEnv = 'container'">
                <PhCube :size="13" />{{ tt('playground.container', '容器内') }}
              </button>
            </div>
            <div class="segmented" role="group">
              <button type="button" :class="{ on: exampleLang === 'curl' }" @click="exampleLang = 'curl'">
                <PhTerminalWindow :size="13" />curl
              </button>
              <button type="button" :class="{ on: exampleLang === 'python' }" @click="exampleLang = 'python'">
                <PhCode :size="13" />Python
              </button>
            </div>
            <button class="icon-btn" type="button" :title="tt('common.copy', '复制')" :aria-label="tt('common.copy', '复制')"
              @click="copy(currentScript, exampleLang)">
              <PhCopy :size="14" />
            </button>
            <button class="link" type="button" :title="tt('playground.writeTmp', '复制写入 /tmp 命令')"
              :aria-label="tt('playground.writeTmp', '复制写入 /tmp 命令')" @click="copy(writeCommand, '/tmp')">
              <PhFilePlus :size="13" />{{ tt('playground.writeTmpShort', '写入 /tmp') }}
            </button>
            <button class="icon-btn" type="button" :title="tt('playground.downloadScript', '下载脚本')"
              :aria-label="tt('playground.downloadScript', '下载脚本')" @click="downloadScript">
              <PhDownloadSimple :size="14" />
            </button>
          </div>
          <pre class="code">{{ currentScript }}</pre>
          <p class="hint">
            {{ tt('playground.scriptHint', '完整脚本包含 MAAS_URL、登录/Token、请求；局域网调试请填写控制面宿主机 IP，容器内使用 maas-gateway:8080。') }}
            {{ tt('playground.secretHint', '请勿把真实密码或 Token 提交到仓库或截图。') }}
          </p>
        </section>
      </div>
    </template>
  </div>
</template>

<style scoped>
.debug-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: var(--space-4); align-items: start; }
.panel { padding: var(--space-4); background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); }
.panel--wide { grid-column: 1 / -1; }
.panel__head { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-3); margin-bottom: var(--space-3); }
.spacer { flex: 1; }
.gateway-field { display: inline-flex; align-items: center; gap: 6px; color: var(--text-secondary); font-size: var(--fs-small); }
.gateway-input { width: 210px; height: 28px; padding: 0 8px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); font-family: var(--font-mono); font-size: var(--fs-small); }
.gateway-input:disabled { color: var(--text-tertiary); background: var(--bg-subtle); }
code.gateway-input { display: inline-flex; align-items: center; }
.segmented { display: inline-flex; border: 1px solid var(--border); border-radius: var(--radius-md); overflow: hidden; }
.segmented button { display: inline-flex; align-items: center; gap: 4px; height: 28px; padding: 0 8px; border: 0; background: var(--bg-surface); color: var(--text-secondary); font-size: var(--fs-small); cursor: pointer; }
.segmented button + button { border-left: 1px solid var(--border); }
.segmented button.on { color: var(--color-primary); background: var(--color-primary-soft, rgba(79,124,255,0.08)); }
.icon-btn { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-secondary); cursor: pointer; }
.icon-btn:hover { color: var(--text-primary); background: var(--bg-hover); }
.panel__head .panel__title { margin: 0; }
.panel__title { display: flex; align-items: center; gap: var(--space-2); margin: 0 0 var(--space-3); font-size: var(--fs-body); }
.field { display: flex; flex-direction: column; gap: 4px; margin-bottom: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.control { width: 100%; min-height: var(--control-height); padding: 4px var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); font: inherit; }
.param-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-2); }
.check { display: inline-flex; align-items: center; gap: 6px; margin: var(--space-2) 0; font-size: var(--fs-small); color: var(--text-secondary); }
.actions { display: flex; gap: var(--space-2); margin-top: var(--space-3); }
.trace-summary { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-2); margin: 0 0 var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.trace-summary .ok { color: var(--color-success); }
.trace-summary .bad { color: var(--color-danger); }
.trace-summary code { max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-family: var(--font-mono); color: var(--text-primary); }
.trace-count { color: var(--text-tertiary); font-size: var(--fs-small); }
.trace-table-wrap { max-height: 300px; overflow: auto; border: 1px solid var(--border); border-radius: var(--radius-md); }
.trace-table { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.trace-table th, .trace-table td { padding: 6px 8px; border-bottom: 1px solid var(--border); text-align: left; white-space: nowrap; }
.trace-table th { position: sticky; top: 0; z-index: 1; background: var(--bg-header); color: var(--text-secondary); font-weight: 500; }
.trace-table tbody tr { cursor: pointer; }
.trace-table tbody tr:hover, .trace-table tbody tr.is-active { background: var(--bg-hover); }
.trace-table td svg { vertical-align: text-bottom; margin-right: 4px; }
.trace-table .ok { color: var(--color-success); }
.trace-table .bad { color: var(--color-danger); }
.trace-url { max-width: 520px; overflow: hidden; text-overflow: ellipsis; }
.trace-detail { margin-top: var(--space-3); padding-top: var(--space-3); border-top: 1px solid var(--border); }
.trace-detail__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-2); }
.trace-detail__head code { word-break: break-all; }
.trace-detail h4 { display: flex; align-items: center; gap: 4px; margin: var(--space-2) 0 4px; color: var(--text-secondary); font-size: var(--fs-small); }
.trace-detail pre { margin: 0; max-height: 220px; overflow: auto; padding: var(--space-2); background: var(--bg-subtle); border-radius: var(--radius-md); font-size: var(--fs-small); font-family: var(--font-mono); white-space: pre-wrap; word-break: break-all; }
.trace-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-3); }
.output { margin: 0; min-height: 180px; max-height: 520px; overflow: auto; padding: var(--space-3); background: var(--bg-subtle); border-radius: var(--radius-md); white-space: pre-wrap; word-break: break-word; }
.meta { display: flex; gap: var(--space-3); margin-top: var(--space-2); color: var(--text-tertiary); font-size: var(--fs-small); }
.error { display: flex; align-items: flex-start; gap: 6px; margin: 0 0 var(--space-2); color: var(--color-danger); font-size: var(--fs-small); word-break: break-all; }
.muted { color: var(--text-secondary); }
.job p { margin: 0 0 var(--space-1); font-size: var(--fs-small); }
.mono { font-family: var(--font-mono); }
.image-wrap { margin-top: var(--space-3); text-align: center; }
.image-wrap img { max-width: 100%; max-height: 420px; border-radius: var(--radius-md); }
.events { margin-top: var(--space-3); font-size: var(--fs-small); color: var(--text-secondary); }
.events pre { max-height: 260px; overflow: auto; background: var(--bg-subtle); padding: var(--space-2); border-radius: var(--radius-md); white-space: pre-wrap; }
.code-title { margin: var(--space-3) 0 var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.code { margin: 0; max-height: 360px; overflow: auto; padding: var(--space-3); background: var(--bg-subtle); border: 1px solid var(--border); border-radius: var(--radius-md); font-family: var(--font-mono); font-size: var(--fs-small); white-space: pre-wrap; }
@media (max-width: 1100px) { .debug-grid { grid-template-columns: 1fr; } }
</style>
