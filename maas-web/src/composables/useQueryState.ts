/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import type { Ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

/** 列表状态与 URL query 的值类型。 */
export type QueryValue = string | number | boolean | null | undefined

/**
 * 列表状态 ↔ URL query 双向同步（`route.query` 为单一事实源）。
 *
 * 约定：组件挂载时从 query 初始化各 ref；状态变更后调用 `sync()` 以 `router.replace`
 * 写回 URL。与 `MainLayout` 的视图 key 配合：列表路由需在 `meta` 标记 `queryKey: true`，
 * 使其按 `$route.fullPath` 作 key——query 变化即重挂载，页面从 query 恢复，
 * 从而刷新/返回/前进后退均保持（详情页默认按 path 作 key，不因 query 重挂载）。
 *
 * @param refs     状态 ref 集合（键即 query 名）
 * @param defaults 各键默认值（等于默认值时从 URL 省略）
 * @returns `sync()` 写回 URL
 *
 * @example
 * const { sync } = useQueryState({ tab, page, keyword }, { tab: 'all', page: 1, keyword: '' })
 * function onTab(v: string) { tab.value = v; page.value = 1; sync() }
 */
export function useQueryState(
  refs: Record<string, Ref<any>>,
  defaults: Record<string, QueryValue>
): { sync: () => void } {
  const route = useRoute()
  const router = useRouter()

  for (const key of Object.keys(refs)) {
    const raw = route.query[key]
    if (raw === undefined) continue
    const def = defaults[key]
    if (typeof def === 'number') {
      const n = Number(raw)
      if (!Number.isNaN(n)) refs[key].value = n
    } else if (typeof def === 'boolean') {
      refs[key].value = String(raw) === 'true'
    } else {
      refs[key].value = String(raw)
    }
  }

  function sync(): void {
    const query: Record<string, string> = { ...route.query } as Record<string, string>
    // 仅覆盖本页管理的键：先移除，再按需写回
    for (const key of Object.keys(refs)) delete query[key]
    for (const key of Object.keys(refs)) {
      const value = refs[key].value
      if (value === undefined || value === null || value === '' || value === defaults[key]) continue
      query[key] = String(value)
    }
    void router.replace({ query })
  }

  return { sync }
}
