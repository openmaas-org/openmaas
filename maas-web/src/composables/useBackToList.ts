/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { useRoute, useRouter } from 'vue-router'

/**
 * 详情页「返回列表」：优先浏览器后退（history 天然带回列表 URL 与 query），
 * 无历史（如直接打开详情）时回退到带当前 query 的 `router.replace`，避免丢失列表上下文（含 tab）。
 *
 * @param fallback 列表路径（如 `/images`、`/training`）
 * @returns 返回函数
 */
export function useBackToList(fallback: string): () => void {
  const router = useRouter()
  const route = useRoute()
  return () => {
    const state = window.history.state as { back?: string | null } | null
    if (state && state.back != null) {
      router.back()
      return
    }
    void router.replace({ path: fallback, query: route.query })
  }
}
