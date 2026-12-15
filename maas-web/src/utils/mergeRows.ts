/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 列表静默合并：按 id 保留行对象引用，避免整表重绘（配合 SSE 局部更新）。
 */
export function mergeById<T>(
  existing: T[],
  incoming: T[],
  getId: (item: T) => string
): T[] {
  const byId = new Map(existing.map((x) => [getId(x), x]))
  return incoming.map((item) => {
    const old = byId.get(getId(item))
    if (old && typeof old === 'object' && typeof item === 'object') {
      Object.assign(old as Record<string, unknown>, item as Record<string, unknown>)
      return old
    }
    return item
  })
}
