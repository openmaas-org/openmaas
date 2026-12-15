/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 列表缓存（stale-while-revalidate）：内存 + sessionStorage。
 *
 * 约定：进入列表/刷新时**先渲染缓存**（无遮罩、可交互），再后台静默刷新；
 * 仅当无缓存时才显示骨架屏。键由调用方按 页签+筛选+分页 组合。
 */
export interface ListCacheEntry<T> {
  items: T[]
  total: number
  at: number
}

export function useListCache(namespace: string) {
  const mem = new Map<string, ListCacheEntry<unknown>>()
  const storageKey = (key: string): string => `maas.list.${namespace}.${key}`

  function read<T>(key: string): ListCacheEntry<T> | null {
    const hit = mem.get(key) as ListCacheEntry<T> | undefined
    if (hit) return hit
    try {
      const raw = sessionStorage.getItem(storageKey(key))
      if (raw) {
        const parsed = JSON.parse(raw) as ListCacheEntry<T>
        mem.set(key, parsed as ListCacheEntry<unknown>)
        return parsed
      }
    } catch {
      /* 忽略缓存解析错误 */
    }
    return null
  }

  function write<T>(key: string, items: T[], total: number): void {
    const entry: ListCacheEntry<T> = { items, total, at: Date.now() }
    mem.set(key, entry as ListCacheEntry<unknown>)
    try {
      sessionStorage.setItem(storageKey(key), JSON.stringify(entry))
    } catch {
      /* 容量/隐私模式忽略 */
    }
  }

  return { read, write }
}
