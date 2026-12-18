/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import axios from 'axios'
import {
  authStorageKey,
  getTenant,
  getToken,
  getUser,
  isRemembered,
  saveSession
} from '@/utils/token'
import { getRuntimeConfig } from '@/config/runtimeConfig'

/**
 * Refresh Session 客户端：独立于业务 axios 实例，避免 401 拦截器递归。
 *
 * Refresh Token 由网关通过 HttpOnly Cookie 下发；此处只处理 access token。
 * 多标签通过 localStorage 锁 + BroadcastChannel 协调，避免并发轮换 refresh token。
 */
export interface RefreshResult {
  token: string
  tokenType?: string
  expiresIn: number
  tenantId: number
  role?: string
  mustChangePassword?: boolean
}

const baseURL = import.meta.env.VITE_API_BASE || '/api/v1'
const refreshClient = axios.create({ baseURL, timeout: 15000, withCredentials: true })
const LOCK_TTL_MS = 20_000
const TAB_ID = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`
let channel: BroadcastChannel | null = null

function lockKey(): string {
  return authStorageKey('auth.refresh.lock')
}

function authChannel(): BroadcastChannel | null {
  if (channel || typeof BroadcastChannel === 'undefined') return channel
  channel = new BroadcastChannel(`maas-auth-${getRuntimeConfig().instanceId}`)
  return channel
}
let refreshPromise: Promise<RefreshResult> | null = null

/** 从 JWT 读取 exp（毫秒）；解析失败返回 0。 */
export function tokenExpiry(token: string): number {
  try {
    const part = token.split('.')[1]
    if (!part) return 0
    const normalized = part.replace(/-/g, '+').replace(/_/g, '/')
    const payload = JSON.parse(atob(normalized + '='.repeat((4 - (normalized.length % 4)) % 4)))
    return Number(payload.exp) * 1000 || 0
  } catch {
    return 0
  }
}

function applyToken(token: string, expiresAt: number): void {
  saveSession(token, getUser(), getTenant(), isRemembered(), expiresAt)
  window.dispatchEvent(new CustomEvent('maas:token-refreshed', {
    detail: { token, expiresAt }
  }))
}

/** 写入新 access token 并广播，供其他标签页复用。 */
export function storeAccessToken(token: string, expiresIn: number): number {
  const expiresAt = Date.now() + Math.max(1, expiresIn) * 1000
  applyToken(token, expiresAt)
  authChannel()?.postMessage({ type: 'token', token, expiresAt })
  return expiresAt
}

function readLock(): { owner: string; expiresAt: number } | null {
  try {
    const raw = localStorage.getItem(lockKey())
    return raw ? JSON.parse(raw) as { owner: string; expiresAt: number } : null
  } catch {
    return null
  }
}

function acquireLock(): boolean {
  const current = readLock()
  if (current && current.owner !== TAB_ID && current.expiresAt > Date.now()) return false
  try {
    localStorage.setItem(lockKey(), JSON.stringify({
      owner: TAB_ID,
      expiresAt: Date.now() + LOCK_TTL_MS
    }))
    return readLock()?.owner === TAB_ID
  } catch {
    return true
  }
}

function releaseLock(): void {
  try {
    if (readLock()?.owner === TAB_ID) localStorage.removeItem(lockKey())
  } catch {
    // ignore
  }
}

/** 等待其他标签页完成刷新，返回其新 token。 */
function waitForPeerToken(knownToken: string, timeoutMs = 8000): Promise<RefreshResult | null> {
  return new Promise((resolve) => {
    let done = false
    const finish = (value: RefreshResult | null): void => {
      if (done) return
      done = true
      clearTimeout(timer)
      authChannel()?.removeEventListener('message', onMessage)
      window.removeEventListener('storage', onStorage)
      resolve(value)
    }
    const accept = (token: string, expiresAt: number): void => {
      if (!token || token === knownToken || expiresAt <= Date.now()) return
      applyToken(token, expiresAt)
      finish({
        token,
        expiresIn: Math.max(1, Math.round((expiresAt - Date.now()) / 1000)),
        tenantId: Number(getTenant() || 0)
      })
    }
    const onMessage = (event: MessageEvent): void => {
      if (event.data?.type === 'token') accept(event.data.token, Number(event.data.expiresAt))
    }
    const onStorage = (event: StorageEvent): void => {
      if (event.key !== authStorageKey('tokenExp')) return
      const token = getToken()
      const expiresAt = Number(localStorage.getItem(authStorageKey('tokenExp')) || 0)
      accept(token, expiresAt)
    }
    const timer = setTimeout(() => finish(null), timeoutMs)
    authChannel()?.addEventListener('message', onMessage)
    window.addEventListener('storage', onStorage)
  })
}

/** 刷新 access token；跨标签只允许一个刷新者。 */
export async function refreshAccessToken(): Promise<RefreshResult> {
  if (refreshPromise) return refreshPromise
  const knownToken = getToken()
  const lock = readLock()
  if (lock && lock.owner !== TAB_ID && lock.expiresAt > Date.now()) {
    const peer = await waitForPeerToken(knownToken)
    if (peer) return peer
  }
  if (!acquireLock()) {
    const peer = await waitForPeerToken(knownToken, 4000)
    if (peer) return peer
  }
  refreshPromise = refreshClient.post<RefreshResult>('/auth/refresh')
    .then((response) => {
      const data = response.data
      storeAccessToken(data.token, data.expiresIn)
      return data
    })
    .finally(() => {
      refreshPromise = null
      releaseLock()
    })
  return refreshPromise
}

/** 通知服务端撤销 refresh session；失败不阻塞本地退出。 */
export async function revokeRemoteSession(): Promise<void> {
  try {
    await refreshClient.post('/auth/logout')
  } catch {
    // 离线/服务异常时本地仍退出
  }
}

window.addEventListener('beforeunload', releaseLock)
