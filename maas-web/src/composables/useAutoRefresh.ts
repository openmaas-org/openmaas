/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

/**
 * 自动刷新：开关 + 间隔（秒，0=关闭）+ 上次刷新时间；后台静默刷新；页面隐藏暂停。
 *
 * @param opts.key           持久化键（localStorage）
 * @param opts.fetch         数据获取；silent=true 表示后台刷新（不应置骨架屏）
 * @param opts.defaultInterval 默认间隔秒
 * @param opts.defaultEnabled  默认是否开启
 */
export function useAutoRefresh(opts: {
  key: string
  fetch: (silent: boolean, manual?: boolean) => Promise<void>
  defaultInterval?: number
  defaultEnabled?: boolean
  /** 需要更频繁刷新时返回 true（如存在进行中任务）。 */
  fastWhen?: () => boolean
  /** 快速刷新间隔秒，默认 2。 */
  fastInterval?: number
}) {
  const interval = ref<number>(readNum(`${opts.key}.interval`, opts.defaultInterval ?? 10))
  const enabled = ref<boolean>(readBool(`${opts.key}.enabled`, opts.defaultEnabled ?? true))
  const lastAt = ref<number>(0)
  let timer: ReturnType<typeof setTimeout> | null = null

  function persist(): void {
    try {
      localStorage.setItem(`maas.autoRefresh.${opts.key}.interval`, String(interval.value))
      localStorage.setItem(`maas.autoRefresh.${opts.key}.enabled`, enabled.value ? '1' : '0')
    } catch { /* ignore */ }
  }
  function clearTimer(): void {
    if (timer) { clearTimeout(timer); timer = null }
  }
  /** 有效间隔毫秒（进行中任务时取更小值）。 */
  function effectiveMs(): number {
    const base = interval.value * 1000
    if (opts.fastWhen && opts.fastWhen()) {
      const fast = (opts.fastInterval ?? 2) * 1000
      return base > 0 ? Math.min(base, fast) : fast
    }
    return base
  }
  function schedule(): void {
    clearTimer()
    if (!enabled.value || interval.value <= 0) return
    timer = setTimeout(async () => {
      timer = null
      if (!document.hidden) await run(true)
      schedule()
    }, effectiveMs())
  }
  /** 执行一次刷新（silent 后台刷新；记录上次刷新时间）。 */
  async function run(silent: boolean, manual = false): Promise<void> {
    try {
      await opts.fetch(silent, manual)
    } finally {
      lastAt.value = Date.now()
    }
  }

  watch([enabled, interval], () => { persist(); schedule() })
  onMounted(async () => {
    await run(false)
    schedule()
  })
  onBeforeUnmount(clearTimer)

  return { enabled, interval, lastAt, refreshNow: () => run(false, true), reschedule: schedule }
}

/** 读取数字配置。 */
function readNum(key: string, fallback: number): number {
  try {
    const v = localStorage.getItem(`maas.autoRefresh.${key}`)
    return v == null ? fallback : Number(v)
  } catch {
    return fallback
  }
}

/** 读取布尔配置。 */
function readBool(key: string, fallback: boolean): boolean {
  try {
    const v = localStorage.getItem(`maas.autoRefresh.${key}`)
    return v == null ? fallback : v === '1'
  } catch {
    return fallback
  }
}
