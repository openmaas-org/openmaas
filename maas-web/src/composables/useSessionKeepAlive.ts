/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { authStorageKey } from '@/utils/token'

const ACTIVE_WINDOW_MS = 5 * 60 * 1000
const REFRESH_AHEAD_MS = 5 * 60 * 1000
const MIN_DELAY_MS = 30 * 1000
/** 有操作时刷新会话的最小间隔，避免每次点击都轮换 refresh token。 */
const ACTIVITY_REFRESH_INTERVAL_MS = 5 * 60 * 1000

/**
 * 会话保活：活动时提前刷新 access token，空闲超过窗口后交给服务端会话过期。
 *
 * 仅在前台页面运行；后台标签页不主动续期，避免“开着页面永不退出”。
 */
export function useSessionKeepAlive(): void {
  const auth = useAuthStore()
  const lastActivityAt = ref(Date.now())
  let refreshTimer: ReturnType<typeof setTimeout> | undefined
  let refreshing = false
  let lastRefreshAt = Date.now()

  function isActive(): boolean {
    return Date.now() - lastActivityAt.value <= ACTIVE_WINDOW_MS
  }

  function redirectToLogin(): void {
    if (window.location.pathname.startsWith('/login')) return
    const current = `${window.location.pathname}${window.location.search}${window.location.hash}`
    const target = current && current !== '/' ? `?redirect=${encodeURIComponent(current)}` : ''
    window.location.href = `/login${target}`
  }

  async function ensureFresh(force = false): Promise<void> {
    if (!auth.token || refreshing || document.visibilityState === 'hidden') return
    if (!force && !isActive()) return
    const remaining = auth.expiresAt - Date.now()
    if (!force && remaining > REFRESH_AHEAD_MS) return
    refreshing = true
    try {
      const result = await auth.refresh()
      if (result === 'expired') {
        auth.logout()
        redirectToLogin()
      } else if (result === 'ok') {
        lastRefreshAt = Date.now()
      }
    } finally {
      refreshing = false
      schedule()
    }
  }

  function schedule(): void {
    if (refreshTimer) clearTimeout(refreshTimer)
    refreshTimer = undefined
    if (!auth.token) return
    const remaining = auth.expiresAt ? auth.expiresAt - Date.now() : 0
    const delay = Math.max(MIN_DELAY_MS, Math.min(remaining - REFRESH_AHEAD_MS, 60 * 60 * 1000))
    refreshTimer = setTimeout(() => { void ensureFresh() }, delay)
  }

  function markActivity(): void {
    lastActivityAt.value = Date.now()
    if (document.visibilityState !== 'visible') return
    // 前台任意操作（含滚动/触摸）都会续期；5 分钟内最多触发一次刷新。
    if (Date.now() - lastRefreshAt >= ACTIVITY_REFRESH_INTERVAL_MS) {
      void ensureFresh(true)
      return
    }
    if (auth.expiresAt && auth.expiresAt - Date.now() <= REFRESH_AHEAD_MS) {
      void ensureFresh()
    }
  }

  function onVisibility(): void {
    if (document.visibilityState === 'visible') {
      lastActivityAt.value = Date.now()
      void ensureFresh(Date.now() - lastRefreshAt >= ACTIVITY_REFRESH_INTERVAL_MS)
      schedule()
    }
  }

  /** 拦截器完成刷新后同步 Pinia 中的 token 与到期时间。 */
  function onTokenRefreshed(event: Event): void {
    const detail = (event as CustomEvent<{ token: string; expiresAt: number }>).detail
    if (!detail?.token) return
    auth.token = detail.token
    auth.expiresAt = detail.expiresAt
    lastRefreshAt = Date.now()
    schedule()
  }

  /** 记住我场景下同步其他标签页的登录/退出。 */
  function onStorage(event: StorageEvent): void {
    const tokenKey = authStorageKey('token')
    const expiresKey = authStorageKey('tokenExp')
    if (event.key !== tokenKey && event.key !== expiresKey) return
    if (!auth.token) return
    auth.token = localStorage.getItem(tokenKey) || ''
    auth.expiresAt = Number(localStorage.getItem(expiresKey) || 0)
    schedule()
  }

  watch(() => [auth.token, auth.expiresAt], schedule, { immediate: true })
  onMounted(() => {
    window.addEventListener('pointerdown', markActivity, { passive: true })
    window.addEventListener('keydown', markActivity)
    window.addEventListener('touchstart', markActivity, { passive: true })
    window.addEventListener('scroll', markActivity, { passive: true })
    document.addEventListener('visibilitychange', onVisibility)
    window.addEventListener('maas:token-refreshed', onTokenRefreshed)
    window.addEventListener('storage', onStorage)
    schedule()
  })
  onBeforeUnmount(() => {
    if (refreshTimer) clearTimeout(refreshTimer)
    window.removeEventListener('pointerdown', markActivity)
    window.removeEventListener('keydown', markActivity)
    window.removeEventListener('touchstart', markActivity)
    window.removeEventListener('scroll', markActivity)
    document.removeEventListener('visibilitychange', onVisibility)
    window.removeEventListener('maas:token-refreshed', onTokenRefreshed)
    window.removeEventListener('storage', onStorage)
  })
}
