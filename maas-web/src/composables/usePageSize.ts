/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { ref, watch } from 'vue'

/**
 * 分页每页条数：按列表 key 持久化到 localStorage，默认 10。
 *
 * @param key      列表唯一键（如 nodes / components / images.base）
 * @param fallback 默认条数
 */
export function usePageSize(key: string, fallback = 10) {
  const size = ref<number>(readSize(key, fallback))
  watch(size, (v) => {
    try {
      localStorage.setItem(`maas.pageSize.${key}`, String(v))
    } catch { /* ignore */ }
  })
  return { size }
}

/** 读取页大小。 */
export function readSize(key: string, fallback = 10): number {
  try {
    const v = localStorage.getItem(`maas.pageSize.${key}`)
    const n = v == null ? fallback : Number(v)
    return Number.isFinite(n) && n > 0 ? n : fallback
  } catch {
    return fallback
  }
}

/** 保存页大小。 */
export function saveSize(key: string, value: number): void {
  try {
    localStorage.setItem(`maas.pageSize.${key}`, String(value))
  } catch { /* ignore */ }
}
