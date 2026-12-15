/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import i18n from '@/i18n'

/**
 * 本地化工具 —— 对照规划文档 §7.3（日期/数字/体积本地化）
 *
 * 全部基于 Intl API，随当前语言变化；后端时间为 UTC，按用户时区渲染。
 * 可在 setup 内外使用（直接读取 i18n.global）。
 */

/** 当前语言。 */
function currentLocale(): string {
  const locale = (i18n.global.locale as unknown as { value?: string }).value
  return locale || 'zh-CN'
}

/** 翻译代理（支持命名插值）。 */
export function t(key: string, named?: Record<string, unknown>): string {
  const global = i18n.global as unknown as {
    t: (k: string, n?: Record<string, unknown>) => string
  }
  return named ? global.t(key, named) : global.t(key)
}

/** 日期时间：默认 YYYY-MM-DD HH:mm（随语言本地化）；可含秒/时区。 */
export function formatDate(
  value: string | number | Date | null | undefined,
  options?: { withSeconds?: boolean; withMillis?: boolean; withTimeZone?: boolean; withYear?: boolean }
): string {
  if (value === null || value === undefined || value === '') return '-'
  const date = value instanceof Date ? value : new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  const fmt: Intl.DateTimeFormatOptions = {
    year: options?.withYear === false ? undefined : 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false
  }
  if (options?.withSeconds || options?.withMillis) fmt.second = '2-digit'
  if (options?.withMillis) {
    (fmt as Intl.DateTimeFormatOptions & { fractionalSecondDigits?: number }).fractionalSecondDigits = 3
  }
  if (options?.withTimeZone) fmt.timeZoneName = 'short'
  const base = new Intl.DateTimeFormat(currentLocale(), fmt).format(date)
  // 少数环境不支持 fractionalSecondDigits：手工补毫秒，保证精度
  if (options?.withMillis && !base.includes('.')) {
    return `${base}.${String(date.getMilliseconds()).padStart(3, '0')}`
  }
  return base
}

/** 相对时间：如「3 秒前」「2 minutes ago」。 */
export function formatRelative(value: string | number | Date | null | undefined): string {
  if (value === null || value === undefined || value === '') return '-'
  const date = value instanceof Date ? value : new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  const diffSec = Math.round((date.getTime() - Date.now()) / 1000)
  const rtf = new Intl.RelativeTimeFormat(currentLocale(), { numeric: 'auto' })
  const abs = Math.abs(diffSec)
  if (abs < 60) return rtf.format(diffSec, 'second')
  if (abs < 3600) return rtf.format(Math.round(diffSec / 60), 'minute')
  if (abs < 86400) return rtf.format(Math.round(diffSec / 3600), 'hour')
  return rtf.format(Math.round(diffSec / 86400), 'day')
}

/** 数字：千分位等。 */
export function formatNumber(
  value: number | null | undefined,
  options?: Intl.NumberFormatOptions
): string {
  if (value === null || value === undefined || Number.isNaN(value)) return '-'
  return new Intl.NumberFormat(currentLocale(), options).format(value)
}

const BYTE_UNITS = ['B', 'KB', 'MB', 'GB', 'TB', 'PB']

/** 体积：二进制单位（1024），B 取整，其余保留 1 位小数。 */
export function formatBytes(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || Number.isNaN(bytes)) return '-'
  if (bytes < 1024) return `${Math.round(bytes)} B`
  let value = bytes
  let unit = 0
  while (value >= 1024 && unit < BYTE_UNITS.length - 1) {
    value /= 1024
    unit += 1
  }
  const formatted = new Intl.NumberFormat(currentLocale(), {
    minimumFractionDigits: 1,
    maximumFractionDigits: 1
  }).format(value)
  return `${formatted} ${BYTE_UNITS[unit]}`
}

/** 速率：字节/秒（复用二进制单位，带 /s 后缀）。 */
export function formatRate(bytesPerSec: number | null | undefined): string {
  if (bytesPerSec === null || bytesPerSec === undefined || Number.isNaN(bytesPerSec) || bytesPerSec <= 0) return '-'
  return `${formatBytes(bytesPerSec)}/s`
}

/** 时长：秒转紧凑可读（如 45s、1m20s、2h5m）。 */
export function formatDuration(seconds: number | null | undefined): string {
  if (seconds === null || seconds === undefined || !Number.isFinite(seconds) || seconds < 0) return '-'
  const total = Math.round(seconds)
  if (total < 60) return `${total}s`
  const m = Math.floor(total / 60)
  const rs = total % 60
  if (m < 60) return rs ? `${m}m${rs}s` : `${m}m`
  const h = Math.floor(m / 60)
  const rm = m % 60
  return rm ? `${h}h${rm}m` : `${h}h`
}

/** 组合式 API：一次性获取 t 与格式化函数。 */
export function useLocale() {
  return { t, formatDate, formatRelative, formatNumber, formatBytes, formatRate, formatDuration }
}
