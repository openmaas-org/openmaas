/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { watch, type Ref } from 'vue'

/**
 * 表单草稿：按 key 持久化到 sessionStorage，关闭/刷新后可恢复，提交成功后清除。
 *
 * @param key   草稿键（唯一）
 * @param state 表单响应式对象
 */
type BoolRef = { readonly value: boolean }

export function useDraftForm<T extends object>(key: string, state: Ref<T>, enabled?: BoolRef) {
  const storageKey = `maas.draft.${key}`
  /** 清空后抑制一次深层 watch 的自动回写（避免清空即被默认值重新写入）。 */
  let paused = false
  function save(): void {
    try { sessionStorage.setItem(storageKey, JSON.stringify(state.value)) } catch { /* ignore */ }
  }
  function restore(): boolean {
    try {
      const raw = sessionStorage.getItem(storageKey)
      if (raw) { state.value = { ...state.value, ...JSON.parse(raw) }; return true }
    } catch { /* ignore */ }
    return false
  }
  function clear(): void {
    paused = true
    setTimeout(() => { paused = false }, 0)
    try { sessionStorage.removeItem(storageKey) } catch { /* ignore */ }
  }
  watch(state, () => {
    if (paused) return
    if (!enabled || enabled.value) save()
  }, { deep: true })
  return { restore, clear, save }
}

/**
 * 多字段表单草稿：适用于由多个独立 ref 组成的表单。
 *
 * @param key     草稿键（唯一）
 * @param fields 字段名 → ref 映射
 * @param enabled 可选开关（false 时不保存，用于编辑模式禁用）
 */
export function useDraftFields<T extends Record<string, Ref<unknown>>>(
  key: string, fields: T, enabled?: BoolRef
) {
  const storageKey = `maas.draft.${key}`
  function save(): void {
    const data: Record<string, unknown> = {}
    for (const k in fields) data[k] = fields[k].value
    try { sessionStorage.setItem(storageKey, JSON.stringify(data)) } catch { /* ignore */ }
  }
  function restore(): void {
    try {
      const raw = sessionStorage.getItem(storageKey)
      if (!raw) return
      const data = JSON.parse(raw) as Record<string, unknown>
      for (const k in fields) { if (k in data) fields[k].value = data[k] }
    } catch { /* ignore */ }
  }
  function clear(): void {
    try { sessionStorage.removeItem(storageKey) } catch { /* ignore */ }
  }
  watch(Object.values(fields), () => { if (!enabled || enabled.value) save() }, { deep: true })
  return { restore, clear, save }
}
