/**
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 轻量查询缓存：为「id → 名称」等映射类查询提供 TTL 缓存 + 并发去重（single-flight）。
 *
 * 背景：列表页在每次（含自动/快刷）刷新时重复拉取大页数据做名称映射，
 * 随数据增长线性变差；此处按 key 缓存结果，轮询复用，避免重复请求。
 */

interface Entry {
  value: unknown
  at: number
}

const store = new Map<string, Entry>()
const inflight = new Map<string, Promise<unknown>>()

/**
 * 取缓存值；未命中或过期则以 `fetcher` 拉取并缓存（同 key 并发只发一次请求）。
 *
 * @param key     缓存键（如 `baseModels:200`）
 * @param ttlMs   有效期（毫秒）
 * @param fetcher 拉取函数（失败时不缓存，异常原样抛出）
 * @returns 缓存/拉取结果
 */
export function cachedLookup<T>(key: string, ttlMs: number, fetcher: () => Promise<T>): Promise<T> {
  const now = Date.now()
  const hit = store.get(key)
  if (hit && now - hit.at < ttlMs) {
    return Promise.resolve(hit.value as T)
  }
  const pending = inflight.get(key)
  if (pending) {
    return pending as Promise<T>
  }
  const p = fetcher()
    .then((value) => {
      store.set(key, { value, at: Date.now() })
      return value
    })
    .finally(() => {
      inflight.delete(key)
    })
  inflight.set(key, p)
  return p
}

/** 失效指定 key（数据变更后调用）。 */
export function invalidateLookup(key: string): void {
  store.delete(key)
}
