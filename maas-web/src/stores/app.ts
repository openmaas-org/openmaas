/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { useTheme, type ThemeMode } from '@/composables/useTheme'
import { localeFromNavigator, setI18nLocale } from '@/i18n'

/**
 * 应用级 UI 状态 —— 对照规划文档 §1.1 左侧单栏、§6.1 响应式、§0.2 主题/语言
 *
 * 侧栏折叠、语言、窗口宽度持久化/共享；主题委托 useTheme（单一事实来源）。
 */

const SIDEBAR_KEY = 'sidebar-collapsed'
const LOCALE_KEY = 'app-locale'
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

/** 语言选项（label 用自身语言显示）。 */
export const LOCALE_OPTIONS = [
  { value: 'zh-CN', label: '简体中文' },
  { value: 'zh-TW', label: '繁體中文' },
  { value: 'en-US', label: 'English' },
  { value: 'fr-FR', label: 'Français' },
  { value: 'ja-JP', label: '日本語' },
  { value: 'ko-KR', label: '한국어' },
  { value: 'es-ES', label: 'Español' },
  { value: 'de-DE', label: 'Deutsch' },
  { value: 'it-IT', label: 'Italiano' },
  { value: 'pt-BR', label: 'Português' },
  { value: 'nl-NL', label: 'Nederlands' },
  { value: 'pl-PL', label: 'Polski' },
  { value: 'ru-RU', label: 'Русский' },
  { value: 'tr-TR', label: 'Türkçe' },
  { value: 'vi-VN', label: 'Tiếng Việt' },
  { value: 'th-TH', label: 'ไทย' },
  { value: 'id-ID', label: 'Bahasa Indonesia' },
  { value: 'ar-SA', label: 'العربية' }
] as const

/** 初始语言：localStorage → 浏览器语言 → en-US。 */
function initialLocale(): string {
  const saved = localStorage.getItem(LOCALE_KEY)
  if (saved && (SUPPORTED_LOCALES as readonly string[]).includes(saved)) return saved
  return localeFromNavigator(navigator.language || '')
}

export const useAppStore = defineStore('app', () => {
  const theme = useTheme()

  /** 侧栏是否折叠（64px） */
  const sidebarCollapsed = ref(localStorage.getItem(SIDEBAR_KEY) === 'true')
  /** 当前语言 */
  const locale = ref(initialLocale())
  /** 窗口宽度（响应式判定） */
  const windowWidth = ref(typeof window !== 'undefined' ? window.innerWidth : 1440)

  /** <1024px 视为移动/窄屏 */
  const isMobile = computed(() => windowWidth.value < 1024)
  /** 主题模式（system/light/dark），委托 useTheme */
  const themeMode = computed<ThemeMode>(() => theme.mode.value)
  /** 实际生效主题 */
  const effectiveTheme = computed(() => theme.resolved.value)

  function setSidebar(collapsed: boolean): void {
    sidebarCollapsed.value = collapsed
    localStorage.setItem(SIDEBAR_KEY, String(collapsed))
  }

  function toggleSidebar(): void {
    setSidebar(!sidebarCollapsed.value)
  }

  function setThemeMode(mode: ThemeMode): void {
    theme.setMode(mode)
  }

  async function setLocale(next: string): Promise<void> {
    // 先加载并应用语言包（含 html lang/dir），再切换 store.locale。
    // store.locale 作为 <router-view> 的 key，改动会重挂载当前页；必须等语言包就绪，
    // 否则组件 setup 期读取的文案会回退到 fallback（英文）。
    await setI18nLocale(next)
    locale.value = next
  }

  /** 窗口尺寸变化：窄屏自动折叠。 */
  function applyResponsive(): void {
    windowWidth.value = window.innerWidth
    if (windowWidth.value < 1024 && !sidebarCollapsed.value) setSidebar(true)
  }

  /** 初始化：主题、响应式、语言落地。 */
  function init(): void {
    theme.init()
    document.documentElement.lang = locale.value
    applyResponsive()
    window.addEventListener('resize', applyResponsive)
  }

  return {
    sidebarCollapsed,
    locale,
    windowWidth,
    isMobile,
    themeMode,
    effectiveTheme,
    setSidebar,
    toggleSidebar,
    setThemeMode,
    setLocale,
    init
  }
})
