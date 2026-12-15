/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/** 基础镜像来源（与后端/构建器一致的启发式推断）。 */
export type BaseImageOrigin = 'local' | 'public'

/**
 * 推断 baseImageOrigin（未声明时）：
 * - 无 `/` 且含 `.`/`:` → public（如 `python:3.12-slim`、`docker.io/x`）；
 * - 有 `/` 且首段含 `.`/`:`/localhost → public；
 * - 其余（如 `public/base/...`、`maas/...`）→ local。
 */
export function inferBaseImageOrigin(ref?: string): BaseImageOrigin {
  if (!ref) return 'local'
  const slash = ref.indexOf('/')
  const first = slash < 0 ? ref : ref.slice(0, slash)
  const hostLike = first.includes('.') || first.includes(':') || first === 'localhost'
  return hostLike ? 'public' : 'local'
}

/** 解析规约 JSON 中的 baseImageOrigin（缺失则推断）。 */
export function resolveBaseImageOrigin(spec: Record<string, unknown> | null | undefined): BaseImageOrigin {
  const explicit = spec && typeof spec.baseImageOrigin === 'string' ? String(spec.baseImageOrigin) : ''
  if (explicit === 'local' || explicit === 'public') return explicit
  return inferBaseImageOrigin(spec && typeof spec.baseImage === 'string' ? String(spec.baseImage) : undefined)
}
