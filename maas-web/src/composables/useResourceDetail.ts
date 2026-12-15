/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { onBeforeUnmount, onMounted, ref } from 'vue'

/**
 * 资源详情通用加载：loading/failed + 可选自动刷新。
 *
 * @param opts.load    加载函数（silent=true 表示静默刷新）
 * @param opts.autoMs  自动刷新间隔（毫秒；0/未设则不启用）
 */
export function useResourceDetail(opts: { load: (silent?: boolean) => Promise<void>; autoMs?: number }) {
  const loading = ref(false)
  const failed = ref(false)
  let timer: ReturnType<typeof setInterval> | null = null
  let busy = false

  async function run(silent = false): Promise<void> {
    if (!silent) loading.value = true
    failed.value = false
    try {
      await opts.load(silent)
    } catch {
      failed.value = true
    } finally {
      if (!silent) loading.value = false
    }
  }

  onMounted(() => {
    void run()
    if (opts.autoMs && opts.autoMs > 0) {
      timer = setInterval(() => {
        // 上一轮仍在途则跳过，避免慢接口下请求叠加
        if (busy) return
        busy = true
        void run(true).finally(() => { busy = false })
      }, opts.autoMs)
    }
  })
  onBeforeUnmount(() => { if (timer) clearInterval(timer) })

  return { loading, failed, run }
}
