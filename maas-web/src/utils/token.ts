/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 凭据存储工具 —— 支持“记住我”
 *
 * 记住我 = true  → localStorage（关闭浏览器后仍保留）
 * 记住我 = false → sessionStorage（关闭标签页即失效）
 *
 * 读取时优先 sessionStorage，再回退 localStorage（兼容旧数据）。
 * key 约定：maas.token / maas.user / maas.tenant / maas.remember
 */

const TOKEN_KEY = 'maas.token'
const USER_KEY = 'maas.user'
const TENANT_KEY = 'maas.tenant'
const REMEMBER_KEY = 'maas.remember'
const EXPIRES_KEY = 'maas.tokenExp'

/** 读取 token（session 优先）。 */
export function getToken(): string {
  return sessionStorage.getItem(TOKEN_KEY) || localStorage.getItem(TOKEN_KEY) || ''
}

/** 读取用户名（session 优先）。 */
export function getUser(): string {
  return sessionStorage.getItem(USER_KEY) || localStorage.getItem(USER_KEY) || ''
}

/** 读取租户 ID（session 优先），默认 0。 */
export function getTenant(): string {
  return sessionStorage.getItem(TENANT_KEY) || localStorage.getItem(TENANT_KEY) || '0'
}

/** 读取 access token 到期时间（epoch millis）。 */
export function getTokenExpiresAt(): number {
  const raw = sessionStorage.getItem(EXPIRES_KEY) || localStorage.getItem(EXPIRES_KEY) || '0'
  const value = Number(raw)
  return Number.isFinite(value) ? value : 0
}

/** 是否勾选“记住我”。 */
export function isRemembered(): boolean {
  return localStorage.getItem(REMEMBER_KEY) === 'true'
}

/** 保存会话：按“记住我”写入对应存储。 */
export function saveSession(
  token: string,
  user: string,
  tenantId: number | string,
  remember: boolean,
  expiresAt = 0
): void {
  clearSession()
  localStorage.setItem(REMEMBER_KEY, String(remember))
  const storage = remember ? localStorage : sessionStorage
  storage.setItem(TOKEN_KEY, token)
  storage.setItem(USER_KEY, user)
  storage.setItem(TENANT_KEY, String(tenantId))
  storage.setItem(EXPIRES_KEY, String(expiresAt))
}

/** 清除会话（保留 remember 偏好）。 */
export function clearSession(): void {
  for (const storage of [sessionStorage, localStorage]) {
    storage.removeItem(TOKEN_KEY)
    storage.removeItem(USER_KEY)
    storage.removeItem(TENANT_KEY)
    storage.removeItem(EXPIRES_KEY)
  }
}
