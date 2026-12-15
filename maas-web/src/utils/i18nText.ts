/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import i18n from '@/i18n'

/**
 * 国际化取词工具（供非 setup 上下文与组件默认文案使用）
 *
 * 约束：所有文案走 i18n（见规划文档 §7）。在第五步补齐 messages 前，
 * 若 key 尚未注册（te=false），回退到 fallback，避免出现裸 key。
 *
 * @param key      i18n key（如 'status.baseModel.available'）
 * @param fallback key 缺失时的回退文案
 * @param named    命名插值参数
 */
export function tt(key: string, fallback: string, named?: Record<string, unknown>): string {
  try {
    const global = i18n.global as unknown as {
      te: (k: string) => boolean
      t: (k: string, n?: Record<string, unknown>) => string
    }
    if (global.te(key)) {
      return named ? global.t(key, named) : global.t(key)
    }
  } catch {
    // i18n 未就绪时忽略，直接回退
  }
  return interpolate(fallback, named)
}

/** 回退文案的命名插值：将 {name} 替换为 named[name]。 */
function interpolate(template: string, named?: Record<string, unknown>): string {
  if (!named) return template
  return template.replace(/\{(\w+)\}/g, (_, name: string) =>
    name in named ? String(named[name]) : `{${name}}`
  )
}
