/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { createI18n } from 'vue-i18n'

/**
 * 国际化实例 —— 对照规划文档 §7（多语言；按需异步加载；与 appStore 联动）
 *
 * 语言包为按模块分组的 JSON（common/nav/page/baseModel/pullTask/...）；
 * 切换语言时异步加载并持久化，同时更新 <html lang> 与 <html dir>（RTL 语言）。
 */

export const SUPPORTED_LOCALES = [
  'zh-CN',
  'zh-TW',
  'en-US',
  'fr-FR',
  'ja-JP',
  'ko-KR',
  'es-ES',
  'de-DE',
  'it-IT',
  'pt-BR',
  'nl-NL',
  'pl-PL',
  'ru-RU',
  'tr-TR',
  'vi-VN',
  'th-TH',
  'id-ID',
  'ar-SA'
] as const
export type SupportedLocale = (typeof SUPPORTED_LOCALES)[number]

/** 从右到左（RTL）语言。 */
export const RTL_LOCALES = ['ar-SA', 'he-IL', 'fa-IR'] as const

/** 是否 RTL 语言。 */
export function isRtlLocale(locale: string): boolean {
  return (RTL_LOCALES as readonly string[]).includes(locale)
}

const DEFAULT_LOCALE: SupportedLocale = 'zh-CN'
const FALLBACK_LOCALE: SupportedLocale = 'en-US'
const STORAGE_KEY = 'app-locale'

/** 语言包加载器（动态 import，按需加载）。 */
const loaders: Record<SupportedLocale, () => Promise<{ default: Record<string, unknown> }>> = {
  'zh-CN': () => import('./locales/zh-CN.json'),
  'zh-TW': () => import('./locales/zh-TW.json'),
  'en-US': () => import('./locales/en-US.json'),
  'fr-FR': () => import('./locales/fr-FR.json'),
  'ja-JP': () => import('./locales/ja-JP.json'),
  'ko-KR': () => import('./locales/ko-KR.json'),
  'es-ES': () => import('./locales/es-ES.json'),
  'de-DE': () => import('./locales/de-DE.json'),
  'it-IT': () => import('./locales/it-IT.json'),
  'pt-BR': () => import('./locales/pt-BR.json'),
  'nl-NL': () => import('./locales/nl-NL.json'),
  'pl-PL': () => import('./locales/pl-PL.json'),
  'ru-RU': () => import('./locales/ru-RU.json'),
  'tr-TR': () => import('./locales/tr-TR.json'),
  'vi-VN': () => import('./locales/vi-VN.json'),
  'th-TH': () => import('./locales/th-TH.json'),
  'id-ID': () => import('./locales/id-ID.json'),
  'ar-SA': () => import('./locales/ar-SA.json')
}

const loaded = new Set<SupportedLocale>()

const i18n = createI18n({
  legacy: false,
  globalInjection: true,
  locale: DEFAULT_LOCALE,
  fallbackLocale: FALLBACK_LOCALE,
  messages: {},
  missingWarn: false,
  fallbackWarn: false
})

/** 归一化语言：不支持时回退默认。 */
function normalize(locale: string): SupportedLocale {
  return (SUPPORTED_LOCALES as readonly string[]).includes(locale)
    ? (locale as SupportedLocale)
    : DEFAULT_LOCALE
}

/** 浏览器语言 → 支持的语言（按前缀匹配，zh 区分简繁）。 */
export function localeFromNavigator(navLang: string): SupportedLocale {
  const nav = (navLang || '').toLowerCase()
  if (nav.startsWith('zh')) {
    return nav.includes('tw') || nav.includes('hk') || nav.includes('hant') ? 'zh-TW' : 'zh-CN'
  }
  if (nav.startsWith('pt')) return 'pt-BR'
  if (nav.startsWith('fr')) return 'fr-FR'
  if (nav.startsWith('ja')) return 'ja-JP'
  if (nav.startsWith('ko')) return 'ko-KR'
  if (nav.startsWith('es')) return 'es-ES'
  if (nav.startsWith('de')) return 'de-DE'
  if (nav.startsWith('it')) return 'it-IT'
  if (nav.startsWith('nl')) return 'nl-NL'
  if (nav.startsWith('pl')) return 'pl-PL'
  if (nav.startsWith('ru')) return 'ru-RU'
  if (nav.startsWith('tr')) return 'tr-TR'
  if (nav.startsWith('vi')) return 'vi-VN'
  if (nav.startsWith('th')) return 'th-TH'
  if (nav.startsWith('id')) return 'id-ID'
  if (nav.startsWith('ar')) return 'ar-SA'
  return 'en-US'
}

/** 初始语言：localStorage → 浏览器语言 → zh-CN。 */
export function initialLocale(): string {
  const saved = localStorage.getItem(STORAGE_KEY)
  if (saved) return normalize(saved)
  return localeFromNavigator(navigator.language || '')
}

/** 异步加载某语言包（幂等）。 */
export async function loadLocaleMessages(locale: string): Promise<void> {
  const target = normalize(locale)
  if (loaded.has(target)) return
  const module = await loaders[target]()
  i18n.global.setLocaleMessage(target, module.default)
  loaded.add(target)
}

/**
 * 确保回退语言（en-US）常驻。
 *
 * 非中英语言包允许只覆盖部分 key，缺失 key 由 vue-i18n 回退到 en-US；
 * 因此启动/切换时必须先加载 en-US，否则回退链取不到英文而落到中文内联回退。
 */
async function ensureFallbackLoaded(): Promise<void> {
  await loadLocaleMessages(FALLBACK_LOCALE)
}

/** 切换语言：加载回退与目标 → 应用 → 持久化 → 更新 <html lang> 与 <html dir>。 */
export async function setI18nLocale(locale: string): Promise<void> {
  const target = normalize(locale)
  await ensureFallbackLoaded()
  await loadLocaleMessages(target)
  // legacy:false 下 locale 为 WritableComputedRef
  ;(i18n.global.locale as unknown as { value: string }).value = target
  localStorage.setItem(STORAGE_KEY, target)
  document.documentElement.lang = target
  document.documentElement.dir = isRtlLocale(target) ? 'rtl' : 'ltr'
}

export default i18n
