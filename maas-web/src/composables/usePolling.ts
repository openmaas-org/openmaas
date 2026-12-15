/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { onBeforeUnmount, onMounted, ref } from 'vue'

/**
 * 轮询 composable —— 对照数据集规划 第 6 步（复用拉取任务轮询模式）
 *
 * 特性：
 * - 仅在 `shouldPoll()` 为真时轮询；每次 tick 重新判定，条件不满足自动停止；
 * - 页面隐藏（document.hidden）时暂停，恢复可见且仍有进行中任务时自动重启；
 * - 静默更新由调用方的 fetchFn 负责（避免重复骨架屏）。
 *
 * @param fetchFn   轮询执行的数据获取函数
 * @param shouldPoll 是否仍需轮询（每次 tick 与可见性恢复时判定）
 * @param interval  间隔毫秒或返回间隔的函数（支持按状态自适应），默认 3000
 */
export function usePolling(
  fetchFn: () => Promise<void>,
  shouldPoll: () => boolean,
  interval: number | (() => number) = 3000
) {
  let timer: ReturnType<typeof setTimeout> | null = null
  const isActive = ref(false)
  const resolveInterval = (): number => (typeof interval === 'function' ? interval() : interval)

  function schedule(): void {
    timer = setTimeout(async () => {
      timer = null
      if (!shouldPoll()) {
        stop()
        return
      }
      if (!document.hidden) {
        try {
          await fetchFn()
        } catch (e) {
          if (import.meta.env.DEV) console.warn('[Polling] fetch failed:', e)
        }
      }
      if (shouldPoll() && !timer) schedule()
    }, resolveInterval())
  }

  function start(): void {
    if (timer) return
    isActive.value = true
    schedule()
  }

  function stop(): void {
    if (timer) {
      clearTimeout(timer)
      timer = null
    }
    isActive.value = false
  }

  /** 数据获取后据条件决定启停（调用方在 fetch 完成后调用）。 */
  function sync(): void {
    if (shouldPoll()) start()
    else stop()
  }

  function onVisibility(): void {
    if (document.hidden) stop()
    else if (shouldPoll()) start()
  }

  onMounted(() => document.addEventListener('visibilitychange', onVisibility))
  onBeforeUnmount(() => {
    document.removeEventListener('visibilitychange', onVisibility)
    stop()
  })

  return { start, stop, sync, isActive }
}
