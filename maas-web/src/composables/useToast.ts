/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { ref } from 'vue'

/**
 * 全局 Toast 管理器 —— 对照规划文档 §2.0 操作反馈、§8 组件清单（NotificationCenter 基础）
 *
 * 单例：任意位置调用 useToast() 共享同一队列。
 */

export type ToastType = 'success' | 'error' | 'info'

export interface Toast {
  id: string
  type: ToastType
  message: string
  /** 自动关闭毫秒数，默认 4000 */
  duration: number
}

const DEFAULT_DURATION = 4000

/** 全局队列（模块级单例） */
const toasts = ref<Toast[]>([])

/** 生成唯一 id：优先 crypto.randomUUID，降级时间戳 + 随机数。 */
function nextId(): string {
  const c = globalThis.crypto as Crypto | undefined
  if (c && typeof c.randomUUID === 'function') return c.randomUUID()
  return `toast-${Date.now()}-${Math.random().toString(16).slice(2)}`
}

/** 新增一条 toast 并安排自动关闭。 */
function add(type: ToastType, message: string, duration = DEFAULT_DURATION): string {
  const id = nextId()
  toasts.value.push({ id, type, message, duration })
  window.setTimeout(() => remove(id), duration)
  return id
}

/** 移除指定 toast。 */
function remove(id: string): void {
  toasts.value = toasts.value.filter((t) => t.id !== id)
}

/** 组合式 API：返回队列与操作。 */
export function useToast() {
  return {
    toasts,
    add,
    remove,
    success: (message: string, duration?: number) => add('success', message, duration),
    error: (message: string, duration?: number) => add('error', message, duration),
    info: (message: string, duration?: number) => add('info', message, duration)
  }
}
