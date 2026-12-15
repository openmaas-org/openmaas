/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * useEventStream —— 基于 fetch 的 SSE 实时事件订阅（携带 Authorization，token 不进 URL）。
 *
 * 特性：断线指数退避重连、页面隐藏暂停、组件卸载关闭；失败时由调用方保留轮询降级。
 */
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { getTenant, getToken } from '@/utils/token'

/** 领域事件。 */
export interface DomainEvent {
  topic: string
  tenantId?: number
  data: Record<string, unknown>
}

export interface EventStreamOptions {
  /** 是否启用（默认 true） */
  enabled?: () => boolean
}

/**
 * 订阅话题事件。
 *
 * @param topics  话题（如 ['pull-task']）
 * @param onEvent 事件回调
 */
export function useEventStream(
  topics: string[],
  onEvent: (event: DomainEvent) => void,
  options: EventStreamOptions = {}
) {
  const base = import.meta.env.VITE_API_BASE || '/api/v1'
  const connected = ref(false)
  let controller: AbortController | null = null
  let closed = false
  let retry = 0
  let lastId = ''
  let timer: ReturnType<typeof setTimeout> | null = null

  function schedule(): void {
    const delay = Math.min(30000, 1000 * Math.pow(2, Math.min(retry++, 5)))
    timer = setTimeout(() => {
      if (!closed && !document.hidden) void connect()
    }, delay)
  }

  function dispatch(raw: string): void {
    // SSE 帧：多行 "field: value"
    let eventName = ''
    const dataLines: string[] = []
    for (const line of raw.split('\n')) {
      if (line.startsWith('event:')) eventName = line.slice(6).trim()
      else if (line.startsWith('id:')) lastId = line.slice(3).trim()
      else if (line.startsWith('data:')) dataLines.push(line.slice(5).trim())
    }
    if (!dataLines.length) return
    try {
      const parsed = JSON.parse(dataLines.join('\n')) as Record<string, unknown>
      onEvent({ topic: eventName, tenantId: parsed.tenantId as number | undefined, data: parsed })
    } catch {
      /* 忽略非法帧 */
    }
  }

  async function connect(): Promise<void> {
    if (closed || (options.enabled && !options.enabled())) return
    controller = new AbortController()
    const token = getToken()
    try {
      const res = await fetch(`${base}/events/stream?topics=${encodeURIComponent(topics.join(','))}`, {
        headers: {
          Accept: 'text/event-stream',
          Authorization: token ? `Bearer ${token}` : '',
          'X-Tenant-Id': getTenant() || '0',
          ...(lastId ? { 'Last-Event-ID': lastId } : {})
        },
        signal: controller.signal
      })
      if (!res.ok || !res.body) throw new Error(`stream ${res.status}`)
      retry = 0
      connected.value = true
      const reader = res.body.getReader()
      const decoder = new TextDecoder()
      let buffer = ''
      for (;;) {
        const { value, done } = await reader.read()
        if (done) break
        buffer += decoder.decode(value, { stream: true })
        let idx: number
        while ((idx = buffer.indexOf('\n\n')) >= 0) {
          const frame = buffer.slice(0, idx)
          buffer = buffer.slice(idx + 2)
          if (frame.includes('data:')) dispatch(frame)
        }
      }
      if (!closed) schedule()
    } catch {
      connected.value = false
      if (!closed) schedule()
    }
  }

  function close(): void {
    closed = true
    connected.value = false
    if (timer) clearTimeout(timer)
    controller?.abort()
  }

  function onVisibility(): void {
    if (document.hidden) {
      controller?.abort()
    } else if (!closed) {
      retry = 0
      void connect()
    }
  }

  let onLoad: (() => void) | null = null

  onMounted(() => {
    document.addEventListener('visibilitychange', onVisibility)
    // 首屏 load 后再建长连接，避免常驻 SSE 让浏览器标签页一直处于“加载中”。
    if (document.readyState === 'complete') {
      void connect()
    } else {
      onLoad = () => {
        onLoad = null
        void connect()
      }
      window.addEventListener('load', onLoad, { once: true })
    }
  })
  onBeforeUnmount(() => {
    document.removeEventListener('visibilitychange', onVisibility)
    if (onLoad) window.removeEventListener('load', onLoad)
    close()
  })

  return { close, connected }
}
