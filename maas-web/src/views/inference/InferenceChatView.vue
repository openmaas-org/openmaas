<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * InferenceChatView 推理对话页
 *
 * 选择 base / LoRA 后发送消息，展示回复、prompt/completion tokens 与耗时。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { PhArrowClockwise, PhArrowDown, PhCaretRight, PhCopy, PhDownloadSimple, PhEye, PhEyeSlash, PhPaperPlaneRight, PhStop, PhTrash } from '@phosphor-icons/vue'
import { ConfirmDialog, StatusTag } from '@/components/common'
import { getInference, listInferences, streamChatInference, streamConsoleChatInference, type ChatMessage } from '@/api/inference'
import { useGpuWake } from '@/composables/useGpuWake'
import { useToast } from '@/composables/useToast'
import { parseInferenceConfig, type InferenceInstance } from '@/api/types'
import { tt } from '@/utils/i18nText'
import { renderMarkdown } from '@/utils/markdown'
import { copyText } from '@/utils/clipboard'

const props = defineProps<{ endpointId: string; console?: boolean }>()
const emit = defineEmits<{
  (e: 'change-endpoint', id: string): void
  (e: 'close'): void
}>()
const toast = useToast()
const { wake } = useGpuWake()

const id = computed(() => props.endpointId)
const endpoint = ref<InferenceInstance | null>(null)
/** 运行中端点列表（轮询刷新）。 */
const running = ref<InferenceInstance[]>([])
const endpointsLoading = ref(false)
let endpointsTimer: ReturnType<typeof setInterval> | undefined
const model = ref('') // ''=base，或 LoRA 名称
const input = ref('')
const sending = ref(false)
/** 对话气泡；thinkingMs 为深度思考耗时（毫秒）。 */
interface ChatBubble {
  role: 'user' | 'assistant'
  content: string
  thinkingStartedAt?: number
  thinkingMs?: number
}

/** 思考内容拆分结果。 */
interface ThinkingSplit {
  hasThinking: boolean
  reasoning: string
  answer: string
  open: boolean
}

const messages = ref<ChatBubble[]>([])
/** 思考过程折叠状态（按消息下标）。 */
const thinkOpen = ref<Record<number, boolean>>({})
const promptTokens = ref(0)
const completionTokens = ref(0)
const elapsedMs = ref(0)
const coldPrompt = ref(false)
/** 端点 API Key：仅保存在 sessionStorage，关闭标签页即失效。 */
const apiKey = ref('')
const abortController = ref<AbortController | null>(null)
/** 临时免密倒计时刷新。 */
const now = ref(Date.now())
let authTimer: ReturnType<typeof setInterval> | undefined
/** API Key 是否可见。 */
const apiKeyVisible = ref(false)
/** 消息容器与自动滚动状态。 */
const messagesBox = ref<HTMLElement | null>(null)
const atBottom = ref(true)

const keyStorage = (): string => `maas.inference.apiKey.${id.value}`
const messagesStorage = (): string => `maas.inference.messages.${id.value}`
let persistTimer: ReturnType<typeof setTimeout> | undefined

/** 持久化当前会话（防抖）。 */
function persistMessages(): void {
  if (persistTimer) clearTimeout(persistTimer)
  persistTimer = setTimeout(() => {
    try {
      sessionStorage.setItem(messagesStorage(), JSON.stringify(messages.value.slice(-100)))
    } catch { /* ignore */ }
  }, 300)
}
watch(messages, persistMessages, { deep: true })
function saveApiKey(): void {
  try {
    if (apiKey.value.trim()) sessionStorage.setItem(keyStorage(), apiKey.value.trim())
    else sessionStorage.removeItem(keyStorage())
  } catch { /* ignore */ }
}
watch(apiKey, saveApiKey)

const config = computed(() => parseInferenceConfig(endpoint.value?.configJson))
const maxModelLen = computed(() => Number(config.value.max_model_len ?? 16384))
const maxOutputTokens = computed(() => Number(config.value.max_tokens ?? 8192))
/** 临时免密有效时不强制 API Key。 */
const authDisabled = computed(() => {
  const until = endpoint.value?.authDisabledUntil
  return endpoint.value?.authMode === 'none' && !!until && new Date(until).getTime() > now.value
})
const apiKeyRequired = computed(() => !props.console && !authDisabled.value)
/** 实际输出上限：为输入预留上下文，旧 1024 端点自动降到 512。 */
const effectiveMaxTokens = computed(() => Math.max(1,
  Math.min(maxOutputTokens.value, Math.max(256, maxModelLen.value - 512))))

const endpointOptions = computed(() => {
  const list = [...running.value]
  if (endpoint.value && !list.some((item) => String(item.id) === String(endpoint.value?.id))) {
    list.unshift(endpoint.value)
  }
  return list
})
const summary = computed(() => {
  const it = endpoint.value
  if (!it) return ''
  const cfg = parseInferenceConfig(it.configJson)
  return [
    it.endpointUrl || '—',
    tt(`inferenceEngine.${it.engine}`, it.engine),
    it.loraName || tt('inferenceDetail.noLora', '未加载'),
    tt('inference.contextInfo', '上下文 {context} / 输出 {output}', {
      context: Number(cfg.max_model_len ?? 16384),
      output: Number(cfg.max_tokens ?? 8192)
    }),
    props.console ? tt('playground.platformSession', '平台会话') : authDisabled.value ? tt('inferenceDetail.authNone', '临时免密') : 'API Key'
  ].join(' · ')
})
const baseModelName = computed(() => endpoint.value?.name ?? endpoint.value?.id ?? 'base')
const modelOptions = computed(() => {
  const opts = [
    { value: '', label: baseModelName.value },
    { value: endpoint.value?.loraName ?? '', label: endpoint.value?.loraName ?? '' }
  ]
  return opts.filter((o) => o.value !== '' || o.label === baseModelName.value)
})

/** 端点地址缩写。 */
function shortEndpoint(url?: string): string {
  return (url || '').replace(/^https?:\/\//, '')
}

/** 端点下拉切换。 */
function onEndpointSelect(event: Event): void {
  changeEndpoint((event.target as HTMLSelectElement).value)
}

async function loadEndpoints(): Promise<void> {
  endpointsLoading.value = true
  try {
    const page = await listInferences({ page: 1, size: 100, status: 'running' })
    running.value = page.items
  } catch {
    running.value = []
  } finally {
    endpointsLoading.value = false
  }
}

async function load(): Promise<void> {
  endpoint.value = await getInference(id.value)
  try {
    apiKey.value = sessionStorage.getItem(keyStorage()) ?? ''
    messages.value = []
    promptTokens.value = 0
    completionTokens.value = 0
    elapsedMs.value = 0
    thinkOpen.value = {}
    const raw = sessionStorage.getItem(messagesStorage())
    if (raw) {
      const restored = JSON.parse(raw) as ChatBubble[]
      messages.value = Array.isArray(restored) ? restored : []
      thinkOpen.value = {}
      await scrollToBottom()
    }
  } catch { /* ignore */ }
}

/** 切换端点：中止当前流并通知宿主更新 query。 */
function changeEndpoint(value: string): void {
  if (value === id.value) return
  abortController.value?.abort()
  emit('change-endpoint', value)
}

watch(id, () => {
  abortController.value?.abort()
  void load()
})

onMounted(() => {
  void load()
  void loadEndpoints()
  authTimer = setInterval(() => { now.value = Date.now() }, 15000)
  endpointsTimer = setInterval(() => void loadEndpoints(), 8000)
})

/** 判断错误是否为 cold（端点已睡眠）。 */
function isColdError(e: unknown): boolean {
  return /cold|休眠/i.test((e as Error)?.message ?? '')
}

/** 拆分深度思考与最终回答（兼容  thinking/<think>）。 */
function splitThinking(content: string): ThinkingSplit {
  const match = /<(think|thinking)>([\s\S]*?)(<\/(?:think|thinking)>|$)/i.exec(content || '')
  if (!match) return { hasThinking: false, reasoning: '', answer: content || '', open: false }
  const reasoning = (match[2] || '').trim()
  const answer = `${content.slice(0, match.index)}${content.slice(match.index + match[0].length)}`.trim()
  return { hasThinking: true, reasoning, answer, open: !/^<\/(?:think|thinking)>/i.test(match[3] || '') }
}

/** 已解析气泡（回答/思考分开，模板不再重复解析）。 */
const parsedMessages = computed(() => messages.value.map((message) => ({
  ...message,
  ...splitThinking(message.content)
})))

/** 思考区标题。 */
function thinkingLabel(message: ChatBubble & ThinkingSplit): string {
  if (message.open) return tt('inference.thinkingInProgress', '正在深度思考…')
  const seconds = message.thinkingMs == null ? 0 : Math.max(1, Math.round(message.thinkingMs / 1000))
  return seconds
    ? tt('inference.thinkingDone', '已深度思考（用时 {seconds} 秒）', { seconds })
    : tt('inference.thinkingDoneNoTime', '已深度思考')
}

/** 展开/折叠思考过程。 */
function toggleThink(index: number): void {
  thinkOpen.value[index] = !thinkOpen.value[index]
}

/** 粗略 token 估算（中文按 2 字符/token，英文偏保守）。 */
function estimateTokens(text: string): number {
  return Math.ceil((text || '').length / 2)
}

/** 构造请求历史；超预算时裁剪最早消息。 */
function buildHistory(): ChatMessage[] {
  const history = messages.value.map((m) => ({
    role: m.role,
    content: m.role === 'assistant' ? splitThinking(m.content).answer : m.content
  }))
  const budget = Math.max(256, maxModelLen.value - effectiveMaxTokens.value)
  let total = history.reduce((sum, m) => sum + estimateTokens(m.content), 0)
  let dropped = 0
  while (history.length > 1 && total > budget) {
    const removed = history.shift()
    total -= estimateTokens(removed?.content ?? '')
    dropped++
  }
  if (dropped > 0) {
    toast.info(tt('inference.contextTrimmed', '已自动裁剪 {count} 条历史消息', { count: dropped }))
  }
  return history
}

/** 判断消息区是否接近底部。 */
function onMessagesScroll(): void {
  const el = messagesBox.value
  if (!el) return
  atBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < 40
}

/** 滚动到底部。 */
async function scrollToBottom(): Promise<void> {
  await nextTick()
  const el = messagesBox.value
  if (el) el.scrollTop = el.scrollHeight
  atBottom.value = true
}

/** 仅在用户未上滚时跟随流式内容。 */
function maybeScroll(): void {
  if (atBottom.value) void scrollToBottom()
}

/** 发送当前消息历史（不追加用户消息）；默认真流式。 */
async function postChat(): Promise<void> {
  if (sending.value) return
  if (apiKeyRequired.value && !apiKey.value.trim()) {
    toast.error(tt('inference.apiKeyRequired', '请先填写端点 API Key'))
    return
  }
  const history = buildHistory()
  if (history.length === 0) {
    toast.error(tt('inference.contextTooLarge', '当前输入已超过上下文预算'))
    return
  }
  messages.value.push({ role: 'assistant', content: '' })
  const assistant = messages.value[messages.value.length - 1]
  sending.value = true
  void scrollToBottom()
  const start = performance.now()
  const controller = new AbortController()
  abortController.value = controller
  try {
    const body = {
      endpointId: id.value,
      model: model.value || undefined,
      messages: history,
      maxTokens: effectiveMaxTokens.value
    }
    const handlers = {
      signal: controller.signal,
      onDelta: (text: string) => {
        assistant.content += text
        if (assistant.thinkingStartedAt == null && /<(think|thinking)>/i.test(assistant.content)) {
          assistant.thinkingStartedAt = performance.now()
        }
        if (assistant.thinkingStartedAt != null && assistant.thinkingMs == null
            && /<\/(?:think|thinking)>/i.test(assistant.content)) {
          assistant.thinkingMs = Math.max(1, Math.round(performance.now() - assistant.thinkingStartedAt))
        }
        maybeScroll()
      }
    }
    const usage = props.console
      ? await streamConsoleChatInference(body, handlers)
      : await streamChatInference(body, apiKey.value.trim(), handlers)
    elapsedMs.value = Math.round(performance.now() - start)
    promptTokens.value = usage.promptTokens
    completionTokens.value = usage.completionTokens
    if (!assistant.content) assistant.content = tt('inference.emptyResponse', '（空响应）')
    if (usage.finishReason === 'length') {
      toast.info(tt('inference.outputTruncated', '输出达到上限，已截断'))
    }
  } catch (e) {
    if ((e as Error).name === 'AbortError') {
      assistant.content += `\n\n${tt('inference.stopped', '已停止')}`
    } else if (isColdError(e)) {
      messages.value.pop()
      coldPrompt.value = true
    } else {
      assistant.content = `⚠️ ${(e as Error).message}`
    }
  } finally {
    if (assistant.thinkingStartedAt != null && assistant.thinkingMs == null) {
      assistant.thinkingMs = Math.max(1, Math.round(performance.now() - assistant.thinkingStartedAt))
    }
    sending.value = false
    abortController.value = null
  }
}

/** 停止当前流式生成。 */
function stopGeneration(): void {
  abortController.value?.abort()
}

/** 复制消息。 */
async function copyMessage(text: string): Promise<void> {
  const ok = await copyText(text)
  if (ok) toast.success(tt('common.copied', '已复制'))
  else toast.error(tt('common.copyFailed', '复制失败'))
}

/** 重新生成最后一条回复。 */
async function regenerate(): Promise<void> {
  if (sending.value) return
  const last = messages.value[messages.value.length - 1]
  if (last?.role !== 'assistant') return
  messages.value.pop()
  await postChat()
}

/** 导出会话为 Markdown。 */
function exportConversation(): void {
  if (!messages.value.length) return
  const title = endpoint.value?.name || 'Inference Chat'
  const lines = [`# ${title}`, '', `> Endpoint: ${id.value}`, `> Tokens: ${promptTokens.value} + ${completionTokens.value} · ${elapsedMs.value} ms`, '']
  for (const message of messages.value) {
    const content = message.role === 'assistant' ? splitThinking(message.content).answer : message.content
    lines.push(message.role === 'user' ? tt('inferenceChat.exportUser', '## 用户') : tt('inferenceChat.exportAssistant', '## 助手'), '', content, '')
  }
  const blob = new Blob([lines.join('\n')], { type: 'text/markdown;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `inference-chat-${id.value}-${new Date().toISOString().slice(0, 16).replace(/[:T]/g, '')}.md`
  link.click()
  URL.revokeObjectURL(url)
}

/** 清空当前会话。 */
function clearConversation(): void {
  if (sending.value) return
  messages.value = []
  thinkOpen.value = {}
  promptTokens.value = 0
  completionTokens.value = 0
  elapsedMs.value = 0
  try { sessionStorage.removeItem(messagesStorage()) } catch { /* ignore */ }
}

async function send(): Promise<void> {
  const text = input.value.trim()
  if (!text || sending.value) return
  messages.value.push({ role: 'user', content: text })
  input.value = ''
  void scrollToBottom()
  await postChat()
}

/** 用户确认唤醒后：唤醒 → 重发原请求。 */
onBeforeUnmount(() => {
  abortController.value?.abort()
  if (persistTimer) clearTimeout(persistTimer)
  if (authTimer) clearInterval(authTimer)
  if (endpointsTimer) clearInterval(endpointsTimer)
})

async function onWakeConfirm(): Promise<void> {
  coldPrompt.value = false
  const ok = await wake(id.value)
  if (ok) {
    toast.success(tt('gpu.action.wakeSuccess', '模型已唤醒'))
    await postChat()
  } else {
    toast.error(tt('gpu.action.wakeTimeout', '唤醒超时，请稍后重试'))
  }
}
</script>

<template>
  <section class="chat">
    <div class="chat__top">
      <div class="chat__top-row">
        <label class="field--inline chat__endpoint">
          <span>{{ tt('inference.endpoint', '端点') }}</span>
          <select class="field__control" :value="id" :disabled="endpointsLoading" @change="onEndpointSelect">
            <option v-for="e in endpointOptions" :key="e.id" :value="e.id">
              {{ e.name }} · {{ shortEndpoint(e.endpointUrl) }}{{ e.status !== 'running' ? ' (' + tt('inferenceStatus.stopped', '已停止') + ')' : '' }}
            </option>
          </select>
        </label>
        <button class="btn btn--ghost btn--icon" type="button" :disabled="endpointsLoading" :title="tt('common.refresh', '刷新')" @click="loadEndpoints">
          <PhArrowClockwise :size="14" />
        </button>
        <StatusTag v-if="endpoint" :status="endpoint.status" type="inference" />
        <label v-if="endpoint?.loraName" class="field--inline">
          <span>{{ tt('inference.baseModel', '模型变体') }}</span>
          <select v-model="model" class="field__control">
            <option v-for="o in modelOptions" :key="o.value" :value="o.value">{{ o.label }}</option>
          </select>
        </label>
        <label v-if="!console && !authDisabled" class="field--inline">
          <span>{{ tt('inference.apiKeyInput', 'API Key') }}</span>
          <span class="key-input">
            <input v-model="apiKey" class="field__control chat__key" :type="apiKeyVisible ? 'text' : 'password'"
              autocomplete="off" :placeholder="tt('inference.apiKeyPlaceholder', '填写端点 API Key')" />
            <button class="key-eye" type="button" :aria-label="tt(apiKeyVisible ? 'inference.hideKey' : 'inference.showKey', apiKeyVisible ? '隐藏' : '显示')"
              :title="tt(apiKeyVisible ? 'inference.hideKey' : 'inference.showKey', apiKeyVisible ? '隐藏' : '显示')" @click="apiKeyVisible = !apiKeyVisible">
              <component :is="apiKeyVisible ? PhEyeSlash : PhEye" :size="14" />
            </button>
          </span>
        </label>
        <span v-else-if="console" class="auth-none">{{ tt('playground.platformSession', '平台会话') }}</span>
        <span v-else class="auth-none">{{ tt('inferenceDetail.authNone', '临时免密') }}</span>
        <button v-if="messages.length" class="btn btn--ghost" type="button" @click="exportConversation">
          <PhDownloadSimple :size="14" /> {{ tt('inference.exportConversation', '导出') }}
        </button>
        <button v-if="messages.length" class="btn btn--ghost btn--icon" type="button"
          :aria-label="tt('inference.clearConversation', '清空对话')" :title="tt('inference.clearConversation', '清空对话')"
          @click="clearConversation">
          <PhTrash :size="14" />
        </button>
      </div>
      <p class="chat__summary">{{ summary }}</p>
    </div>

    <div ref="messagesBox" class="chat__messages" role="log" aria-label="inference chat"
      :aria-busy="sending" @scroll="onMessagesScroll">
      <div class="chat__stream">
        <div v-if="messages.length === 0" class="chat__empty">
          <span class="chat__empty-mark">AI</span>
          <p class="chat__empty-title">{{ tt('inference.chatEmpty', '输入消息开始对话') }}</p>
        </div>
        <div v-for="(m, i) in parsedMessages" :key="i" class="bubble" :class="`bubble--${m.role}`">
          <div class="bubble__head">
            <span class="bubble__avatar">{{ m.role === 'user' ? tt('inferenceChat.you', '你') : 'AI' }}</span>
            <span class="bubble__role">{{ m.role === 'user' ? tt('inference.prompt', '提问') : tt('inference.response', '回复') }}</span>
          </div>
          <template v-if="m.role === 'assistant'">
            <div v-if="m.hasThinking" class="think">
              <button class="think__toggle" type="button" :aria-expanded="!!thinkOpen[i]"
                :title="tt(thinkOpen[i] ? 'inference.thinkingCollapse' : 'inference.thinkingExpand', thinkOpen[i] ? '收起思考过程' : '展开思考过程')"
                @click="toggleThink(i)">
                <PhCaretRight :size="12" class="think__caret" :class="{ 'is-open': !!thinkOpen[i] }" />
                <span>{{ thinkingLabel(m) }}</span>
              </button>
              <div v-if="thinkOpen[i]" class="think__body bubble__markdown" v-html="renderMarkdown(m.reasoning)" />
            </div>
            <div v-if="m.answer" class="bubble__body bubble__text bubble__markdown" v-html="renderMarkdown(m.answer)" />
          </template>
          <p v-else class="bubble__body bubble__text">{{ m.content }}</p>
          <div v-if="m.role === 'assistant'" class="bubble__actions">
            <button class="link" type="button" @click="copyMessage(m.answer || m.reasoning || m.content)">
              <PhCopy :size="12" /> {{ tt('common.copy', '复制') }}
            </button>
            <button v-if="i === parsedMessages.length - 1 && !sending" class="link" type="button" @click="regenerate">
              <PhArrowClockwise :size="12" /> {{ tt('inference.regenerate', '重新生成') }}
            </button>
          </div>
        </div>
        <div v-if="sending" class="chat__sending">
          <span class="chat__typing"><i /><i /><i /></span>
          {{ tt('common.loading', '加载中...') }}
        </div>
      </div>
      <button v-if="!atBottom" class="chat__back" type="button" @click="scrollToBottom">
        <PhArrowDown :size="14" /> {{ tt('inference.backToBottom', '回到底部') }}
      </button>
    </div>

    <footer class="chat__footer">
      <div class="chat__composer">
        <textarea
          v-model="input"
          class="chat__input"
          rows="3"
          :aria-label="tt('inference.promptPlaceholder', '输入消息…')"
          :placeholder="tt('inference.promptPlaceholder', '输入消息…')"
          @keydown.enter.exact.prevent="send"
        />
        <div class="chat__composer-bar">
          <div class="chat__stats">
            <span>{{ tt('inference.tokens', 'Tokens') }}: {{ promptTokens }} + {{ completionTokens }}</span>
            <span>{{ tt('inference.elapsed', '耗时') }}: {{ elapsedMs }} ms</span>
            <span>{{ tt('inference.contextInfo', '上下文 {context} / 输出 {output}', { context: maxModelLen, output: effectiveMaxTokens }) }}</span>
          </div>
          <button v-if="sending" class="btn btn--danger chat__send" type="button" @click="stopGeneration">
            <PhStop :size="16" /> {{ tt('inference.stopGeneration', '停止生成') }}
          </button>
          <button v-else class="btn btn--primary chat__send" type="button" @click="send">
            <PhPaperPlaneRight :size="16" /> {{ tt('common.submit', '发送') }}
          </button>
        </div>
      </div>
    </footer>

    <ConfirmDialog
      v-model:visible="coldPrompt"
      :title="tt('gpu.action.wake', '唤醒')"
      :message="tt('gpu.action.wakeRequired', '该端点已休眠（cold），是否唤醒？')"
      :confirm-text="tt('gpu.action.wake', '唤醒')"
      :cancel-text="tt('gpu.action.cancel', '取消')"
      @confirm="onWakeConfirm"
    />
  </section>
</template>

<style scoped>
.chat {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--bg-subtle, var(--bg-surface));
}
.chat__top {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 14px 20px 12px;
  background: color-mix(in srgb, var(--bg-surface) 94%, transparent);
  border-bottom: 1px solid var(--border);
  backdrop-filter: blur(10px);
}
.chat__top-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px var(--space-2);
}
.chat__endpoint {
  flex: 1 1 280px;
  min-width: 220px;
}
.chat__endpoint .field__control {
  min-width: 0;
  flex: 1;
}
.chat__summary {
  margin: 0;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.btn--icon {
  padding: 0 8px;
}
.field--inline {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.key-input {
  position: relative;
  display: inline-flex;
  align-items: center;
}
.chat__key {
  width: 190px;
  padding-right: 30px;
}
.key-eye {
  position: absolute;
  right: 4px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
}
.key-eye:hover {
  background: var(--bg-subtle, var(--border));
  color: var(--text-primary);
}
.auth-none {
  display: inline-flex;
  align-items: center;
  height: var(--control-height);
  padding: 0 10px;
  border-radius: 999px;
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-size: var(--fs-caption);
  font-weight: 600;
}
.chat__messages {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 26px 24px 30px;
  background: var(--bg-subtle, var(--bg-surface));
}
.chat__stream {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 26px;
  width: 90%;
  min-height: 100%;
  margin: 0 auto;
}
.chat__empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  max-width: 380px;
  margin: auto;
  padding: var(--space-4);
  color: var(--text-tertiary);
  text-align: center;
}
.chat__empty-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 48px;
  height: 48px;
  margin-bottom: 4px;
  border-radius: 16px;
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-family: var(--font-mono);
  font-size: 15px;
  font-weight: 700;
}
.chat__empty-title {
  margin: 0;
  color: var(--text-primary);
  font-size: var(--fs-body, 15px);
  font-weight: 600;
}
.bubble {
  display: flex;
  flex-direction: column;
  gap: 7px;
  align-self: flex-start;
  width: 100%;
  max-width: 100%;
}
.bubble--user {
  align-self: flex-end;
  align-items: flex-end;
  max-width: min(82%, 680px);
}
.bubble__head {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--text-tertiary);
  font-size: var(--fs-caption);
}
.bubble--user .bubble__head {
  flex-direction: row-reverse;
}
.bubble__avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-size: 10px;
  font-weight: 700;
}
.bubble--user .bubble__avatar {
  background: var(--color-primary);
  color: var(--color-text-inverse);
}
.bubble__role {
  letter-spacing: 0.02em;
}
.bubble__body {
  max-width: 100%;
  font-size: var(--fs-body, 14px);
  line-height: 1.75;
  overflow-wrap: anywhere;
  word-break: break-word;
}
.bubble--assistant .bubble__body {
  padding: 0;
  background: transparent;
  border: 0;
  border-radius: 0;
}
.bubble--user .bubble__body {
  padding: 11px 16px;
  border: 1px solid transparent;
  border-radius: 18px 18px 6px 18px;
  background: var(--color-primary-soft);
}
.bubble__text {
  margin: 0;
  white-space: pre-wrap;
}
.think {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 2px 0;
}
.think__toggle {
  display: inline-flex;
  align-items: center;
  align-self: flex-start;
  gap: 6px;
  padding: 5px 11px;
  border: 1px solid var(--border);
  border-radius: 999px;
  background: var(--bg-subtle, var(--bg-surface));
  color: var(--text-tertiary);
  font-size: var(--fs-caption);
  cursor: pointer;
}
.think__toggle:hover {
  color: var(--text-secondary);
  border-color: var(--color-primary);
}
.think__caret {
  transition: transform 0.15s ease;
}
.think__caret.is-open {
  transform: rotate(90deg);
}
.think__body {
  max-height: 260px;
  overflow: auto;
  padding: 10px 14px;
  border-left: 2px solid var(--border);
  border-radius: 0 var(--radius-sm) var(--radius-sm) 0;
  background: var(--bg-subtle, var(--bg-surface));
  color: var(--text-tertiary);
  font-size: var(--fs-small);
  line-height: 1.7;
}
.think__body :deep(p),
.think__body :deep(ul),
.think__body :deep(ol) {
  margin: 0 0 8px;
}
.think__body :deep(*:last-child) {
  margin-bottom: 0;
}
.bubble__actions {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 2px;
  opacity: 0.72;
}
.bubble__actions:hover {
  opacity: 1;
}
.chat__sending {
  display: inline-flex;
  align-items: center;
  align-self: flex-start;
  gap: 10px;
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.chat__typing {
  display: inline-flex;
  gap: 4px;
}
.chat__typing i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--text-tertiary);
  animation: chat-typing 1.2s infinite ease-in-out;
}
.chat__typing i:nth-child(2) { animation-delay: 0.15s; }
.chat__typing i:nth-child(3) { animation-delay: 0.3s; }
@keyframes chat-typing {
  0%, 60%, 100% { opacity: 0.35; transform: translateY(0); }
  30% { opacity: 1; transform: translateY(-2px); }
}
.chat__back {
  position: sticky;
  bottom: var(--space-2);
  align-self: center;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  margin-top: var(--space-2);
  padding: 5px 12px;
  border: 1px solid var(--border);
  border-radius: 999px;
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-small);
  cursor: pointer;
  box-shadow: var(--shadow-sm);
}
.chat__footer {
  flex: 0 0 auto;
  padding: 12px 20px 16px;
  background: var(--bg-surface);
  border-top: 1px solid var(--border);
}
.chat__composer {
  width: 90%;
  margin: 0 auto;
  padding: 12px 14px 10px;
  border: 1px solid var(--border);
  border-radius: 20px;
  background: var(--bg-surface);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.06);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}
.chat__composer:focus-within {
  border-color: var(--color-primary);
  box-shadow: 0 8px 28px rgba(79, 124, 255, 0.16);
}
.chat__input {
  width: 100%;
  min-height: calc(3 * 1.6em + 8px);
  max-height: calc(6 * 1.6em + 8px);
  padding: 2px 4px;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--text-primary);
  font: inherit;
  line-height: 1.6;
  resize: vertical;
  overflow-y: auto;
}
.chat__composer-bar {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-3);
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--border);
}
.chat__stats {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 12px;
  color: var(--text-tertiary);
  font-size: var(--fs-caption);
  line-height: 1.5;
}
.chat__send {
  flex: 0 0 auto;
  height: 36px;
  padding: 0 18px;
  border-radius: 999px;
}
.field__control {
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
}
.btn {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  cursor: pointer;
}
.btn--ghost {
  background: var(--bg-surface);
  border-color: var(--border);
  color: var(--text-primary);
}
.btn--primary {
  background: var(--color-primary);
  color: var(--color-text-inverse);
}
.btn--primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.btn--danger {
  background: var(--color-danger);
  color: var(--color-text-inverse);
}
@media (max-width: 640px) {
  .chat__top {
    padding: 12px 14px 10px;
  }
  .chat__messages {
    padding: 18px 14px 22px;
  }
  .chat__footer {
    padding: 10px 12px 12px;
  }
  .chat__composer {
    padding: 10px 12px 9px;
    border-radius: 16px;
  }
  .bubble--user {
    max-width: 90%;
  }
  .chat__stats span:last-child {
    display: none;
  }
}
</style>
