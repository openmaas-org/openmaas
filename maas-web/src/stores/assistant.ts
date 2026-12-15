/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import {
  createConversation,
  deleteConversation,
  listConversations,
  listMessages,
  streamChat,
  type AssistantMessage,
  type AssistantPageContext,
  type Conversation
} from '@/api/assistant'
import i18n from '@/i18n'

/**
 * 智伴全局状态：显隐/最小化/位置/未读/会话/消息/流式。
 *
 * 位置与显隐持久化到 localStorage；对话走 assistant-service SSE。
 */

const POS_KEY = 'assistant.pos'
const MIN_KEY = 'assistant.minimized'

/** 读取持久化位置。 */
function loadPos(): { left: number; top: number } | null {
  try {
    const raw = localStorage.getItem(POS_KEY)
    return raw ? (JSON.parse(raw) as { left: number; top: number }) : null
  } catch {
    return null
  }
}

export const useAssistantStore = defineStore('assistant', () => {
  const visible = ref(false)
  const minimized = ref(localStorage.getItem(MIN_KEY) === '1')
  const position = ref<{ left: number; top: number } | null>(loadPos())
  const unread = ref(0)

  const conversations = ref<Conversation[]>([])
  const activeId = ref<string | null>(null)
  const messages = ref<AssistantMessage[]>([])
  const loadingConversations = ref(false)
  const loadingMessages = ref(false)
  const sending = ref(false)
  const error = ref('')
  /** 当前页面上下文（P1）。 */
  const context = ref<AssistantPageContext | null>(null)
  /** 是否已关闭当前页引导横幅。 */
  const guidanceDismissed = ref(false)

  let controller: AbortController | null = null

  const activeConversation = computed(
    () => conversations.value.find((c) => c.id === activeId.value) ?? null
  )

  /** 设置页面上下文（页面挂载/数据变化时）。 */
  function setContext(next: AssistantPageContext): void {
    if (context.value?.page !== next.page) {
      guidanceDismissed.value = false
    }
    context.value = next
  }

  /** 清除页面上下文（仅当仍为自身页面，避免子/父卸载互相覆盖）。 */
  function clearContext(page: string): void {
    if (context.value?.page === page) {
      context.value = null
    }
  }

  /** 关闭当前页引导横幅。 */
  function dismissGuidance(): void {
    guidanceDismissed.value = true
  }

  function savePos(pos: { left: number; top: number }): void {
    position.value = pos
    localStorage.setItem(POS_KEY, JSON.stringify(pos))
  }

  function setMinimized(value: boolean): void {
    minimized.value = value
    localStorage.setItem(MIN_KEY, value ? '1' : '0')
  }

  function open(): void {
    visible.value = true
    setMinimized(false)
    unread.value = 0
    if (conversations.value.length === 0) void loadConversations()
  }

  function close(): void {
    visible.value = false
  }

  function toggle(): void {
    if (visible.value) close()
    else open()
  }

  /** 加载会话列表。 */
  async function loadConversations(keyword?: string): Promise<void> {
    loadingConversations.value = true
    try {
      const res = await listConversations({ page: 1, size: 50, keyword })
      conversations.value = res.items
    } catch (e) {
      error.value = (e as Error).message
    } finally {
      loadingConversations.value = false
    }
  }

  /** 选择会话并加载消息。 */
  async function selectConversation(id: string): Promise<void> {
    activeId.value = id
    loadingMessages.value = true
    error.value = ''
    try {
      messages.value = await listMessages(id, undefined, 50)
    } catch (e) {
      error.value = (e as Error).message
    } finally {
      loadingMessages.value = false
    }
  }

  /** 新建（清空当前，首条消息时真正落库）。 */
  function newConversation(): void {
    activeId.value = null
    messages.value = []
    error.value = ''
  }

  /** 删除会话。 */
  async function removeConversation(id: string): Promise<void> {
    await deleteConversation(id)
    conversations.value = conversations.value.filter((c) => c.id !== id)
    if (activeId.value === id) newConversation()
  }

  /** 发送消息（流式）。 */
  async function send(content: string): Promise<void> {
    const text = content.trim()
    if (!text || sending.value) return
    error.value = ''
    let id = activeId.value
    try {
      if (!id) {
        const created = await createConversation({})
        id = created.id
        activeId.value = id
        conversations.value = [created, ...conversations.value]
      }
    } catch (e) {
      error.value = (e as Error).message
      return
    }
    messages.value.push({ id: `u-${Date.now()}`, role: 'user', content: text, success: true,
      createdAt: new Date().toISOString() })
    const assistant: AssistantMessage = {
      id: `a-${Date.now()}`,
      role: 'assistant',
      content: '',
      success: true,
      createdAt: new Date().toISOString()
    }
    messages.value.push(assistant)
    const target = messages.value[messages.value.length - 1]
    sending.value = true
    controller = new AbortController()
    try {
      await streamChat(
        id,
        text,
        {
          onDelta: (chunk) => {
            target.content += chunk
          },
          onDone: (done) => {
            target.id = done.messageId
            target.promptTokens = done.promptTokens
            target.completionTokens = done.completionTokens
            target.latencyMs = done.latencyMs
            target.references = done.references
            void loadConversations()
          },
          onError: (err) => {
            target.success = false
            target.errorMessage = err.message
            error.value = err.message
          }
        },
        context.value ?? undefined,
        (i18n.global.locale as unknown as { value: string }).value,
        controller.signal
      )
    } catch (e) {
      target.success = false
      target.errorMessage = (e as Error).message
      error.value = (e as Error).message
    } finally {
      sending.value = false
      controller = null
    }
  }

  /** 停止流式输出。 */
  function stop(): void {
    controller?.abort()
    sending.value = false
  }

  return {
    visible,
    minimized,
    position,
    unread,
    conversations,
    activeId,
    messages,
    loadingConversations,
    loadingMessages,
    sending,
    error,
    context,
    guidanceDismissed,
    activeConversation,
    setContext,
    clearContext,
    dismissGuidance,
    savePos,
    setMinimized,
    open,
    close,
    toggle,
    loadConversations,
    selectConversation,
    newConversation,
    removeConversation,
    send,
    stop
  }
})
