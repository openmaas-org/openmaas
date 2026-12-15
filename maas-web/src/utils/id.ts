/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 生成幂等键。
 *
 * `crypto.randomUUID()` 仅在安全上下文（HTTPS/localhost）可用；平台常通过
 * HTTP IP 访问，因此在不可用时回退 `getRandomValues`，最后回退时间+随机数。
 */
export function newIdempotencyKey(prefix = 'ui-'): string {
  const cryptoApi = globalThis.crypto as Crypto | undefined
  if (typeof cryptoApi?.randomUUID === 'function') {
    return `${prefix}${cryptoApi.randomUUID()}`
  }
  if (typeof cryptoApi?.getRandomValues === 'function') {
    const bytes = new Uint8Array(16)
    cryptoApi.getRandomValues(bytes)
    return `${prefix}${Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')}`
  }
  return `${prefix}${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`
}
