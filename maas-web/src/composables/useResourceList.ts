/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 资源列表统一封装（stale-while-revalidate）。
 *
 * 约定：
 * - **有缓存先渲染**（不白屏），再后台刷新；非静默调用显示加载态（手动/首次）；
 * - **加载态用 in-flight 计数管理**：任何并发/竞态都保证最终归零，不会“转圈不响应”；
 * - `seq` 序号丢弃过期响应；缓存读写/应用全部容错，损坏缓存自动忽略并回退网络。
 */
import { useListCache } from './useListCache'

export interface ResourceListOptions<T> {
  /** 缓存命名空间（不同页面/版本唯一；含版本号便于失效旧缓存）。 */
  namespace: string
  /** 缓存键（页签/筛选/分页等组成）。 */
  keyParts: () => string
  /** 拉取一页数据。 */
  fetch: () => Promise<{ items: T[]; total: number }>
  /** 应用数据到页面状态（含额外副作用）。 */
  apply: (items: T[], total: number, silent: boolean) => void
  /** 当前是否已有数据（决定是否骨架屏）。 */
  hasRows: () => boolean
  /** 骨架/加载态开关。 */
  setLoading: (value: boolean) => void
  /** 失败回调（可选）。 */
  onError?: (error: unknown) => void
}

export function useResourceList<T>(options: ResourceListOptions<T>) {
  const cache = useListCache(options.namespace)
  let seq = 0
  let pending = 0

  /**
   * 刷新列表。
   *
   * @param silent 静默刷新（不显示加载态）；默认 false
   */
  async function refresh(silent = false, manual = false): Promise<void> {
    let visible = !silent || manual
    const key = `${options.namespace}|${safeKey()}`
    if (visible) {
      const cached = safeRead(key)
      if (cached) {
        // 先渲染缓存（容错：应用失败则忽略缓存并回退网络）
        try {
          options.apply(cached.items, cached.total, true)
        } catch {
          /* 缓存脏数据：忽略 */
        }
      } else if (!safeHasRows()) {
        visible = true
      }
    }
    pending += 1
    if (visible) options.setLoading(true)
    const current = ++seq
    try {
      const res = await options.fetch()
      if (current === seq) {
        options.apply(res.items, res.total, silent)
        safeWrite(key, res.items, res.total)
      }
    } catch (error) {
      if (current === seq && options.onError) options.onError(error)
    } finally {
      pending = Math.max(0, pending - 1)
      if (pending === 0) options.setLoading(false)   // 任何竞态都保证归零
    }
  }

  function safeKey(): string {
    try {
      return options.keyParts()
    } catch {
      return 'default'
    }
  }

  function safeHasRows(): boolean {
    try {
      return options.hasRows()
    } catch {
      return false
    }
  }

  function safeRead(key: string) {
    try {
      return cache.read<T>(key)
    } catch {
      return null
    }
  }

  function safeWrite(key: string, items: T[], total: number): void {
    try {
      cache.write(key, items, total)
    } catch {
      /* 写缓存失败忽略 */
    }
  }

  return { refresh }
}
