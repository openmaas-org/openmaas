/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { ref } from 'vue'

/**
 * 主题切换 —— 对照规划文档 §0.2（P2 暗色模式）与 §5.1 配色
 *
 * 支持三种模式：
 * - 'system'：跟随系统 prefers-color-scheme（默认）
 * - 'light' / 'dark'：用户显式选择
 *
 * 实现：在 <html> 上设置 data-theme="light|dark"，
 * 由 styles/themes/light.css、dark.css 覆盖设计令牌。
 * 选择持久化到 localStorage['theme-mode']。
 *
 * 模块级单例：多处调用 useTheme() 共享同一状态。
 */

export type ThemeMode = 'system' | 'light' | 'dark'
export type ResolvedTheme = 'light' | 'dark'

const STORAGE_KEY = 'theme-mode'
const ATTR = 'data-theme'

/** 用户选择的模式 */
const mode = ref<ThemeMode>('system')
/** 实际生效的主题（system 解析后的结果） */
const resolved = ref<ResolvedTheme>('light')
/** 防止重复绑定 matchMedia 监听 */
let initialized = false

/** 解析当前应生效的主题。 */
function resolveTheme(): ResolvedTheme {
  if (mode.value === 'system') {
    return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
  }
  return mode.value
}

/** 应用主题到 DOM 并持久化用户选择。 */
function apply(): void {
  resolved.value = resolveTheme()
  document.documentElement.setAttribute(ATTR, resolved.value)
  localStorage.setItem(STORAGE_KEY, mode.value)
}

/** 系统偏好变化监听：仅在 system 模式下生效。 */
function onSystemChange(): void {
  if (mode.value === 'system') {
    resolved.value = resolveTheme()
    document.documentElement.setAttribute(ATTR, resolved.value)
  }
}

/**
 * 初始化：读取持久化选择、应用主题、监听系统偏好。
 * 应在应用挂载前调用（main.ts），避免首屏闪烁。
 */
function init(): void {
  if (initialized) return
  initialized = true
  const saved = localStorage.getItem(STORAGE_KEY)
  if (saved === 'system' || saved === 'light' || saved === 'dark') {
    mode.value = saved
  }
  apply()
  window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', onSystemChange)
}

/** 切换主题模式并立即应用。 */
function setMode(newMode: ThemeMode): void {
  mode.value = newMode
  apply()
}

/** 组合式 API：返回主题状态与操作。 */
export function useTheme() {
  return { mode, resolved, setMode, init }
}
