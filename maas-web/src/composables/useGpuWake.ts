/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { onBeforeUnmount, ref } from 'vue'
import { getInference, wakeInference } from '@/api/inference'

/**
 * useGpuWake cold 唤醒异步流程（M2）
 *
 * `wake()` 触发唤醒（后端 202）后每 5s 轮询 `GET /inference-endpoints/{id}`，
 * 直到 `running` 或超时 120s；返回是否成功。组件卸载时清理定时器。
 */
export function useGpuWake(intervalMs = 5000, timeoutMs = 120000) {
  const wakingIds = ref<string[]>([])
  let disposed = false

  onBeforeUnmount(() => {
    disposed = true
  })

  function isWaking(id: string): boolean {
    return wakingIds.value.includes(id)
  }

  function mark(id: string, on: boolean): void {
    wakingIds.value = on ? [...new Set([...wakingIds.value, id])] : wakingIds.value.filter((x) => x !== id)
  }

  function sleep(ms: number): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, ms))
  }

  /** 触发唤醒并轮询至 running；超时/失败返回 false。 */
  async function wake(id: string): Promise<boolean> {
    if (isWaking(id)) return false
    mark(id, true)
    try {
      await wakeInference(id)
      const start = Date.now()
      while (!disposed && Date.now() - start < timeoutMs) {
        await sleep(intervalMs)
        const it = await getInference(id).catch(() => null)
        if (it?.status === 'running') return true
        if (it?.status === 'failed') return false
      }
      return false
    } finally {
      mark(id, false)
    }
  }

  return { wakingIds, isWaking, wake }
}
