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
 * key 约定：maas.token / maas.user / maas.tenant / maas.remember；
 * 多实例同源部署时按 runtimeConfig.instanceId 加命名空间。
 */
import { getRuntimeConfig } from '@/config/runtimeConfig'

/** 当前实例的认证存储键。 */
export function authStorageKey(name: string): string {
  const instanceId = getRuntimeConfig().instanceId
  return instanceId && instanceId !== 'default' ? `maas.${instanceId}.${name}` : `maas.${name}`
}

const TOKEN_KEY = 'token'
const USER_KEY = 'user'
const TENANT_KEY = 'tenant'
const REMEMBER_KEY = 'remember'
const EXPIRES_KEY = 'tokenExp'

/** 读取 token（session 优先）。 */
export function getToken(): string {
  const key = authStorageKey(TOKEN_KEY)
  return sessionStorage.getItem(key) || localStorage.getItem(key) || ''
}

/** 读取用户名（session 优先）。 */
export function getUser(): string {
  const key = authStorageKey(USER_KEY)
  return sessionStorage.getItem(key) || localStorage.getItem(key) || ''
}

/** 读取租户 ID（session 优先），默认 0。 */
export function getTenant(): string {
  const key = authStorageKey(TENANT_KEY)
  return sessionStorage.getItem(key) || localStorage.getItem(key) || '0'
}

/** 读取 access token 到期时间（epoch millis）。 */
export function getTokenExpiresAt(): number {
  const key = authStorageKey(EXPIRES_KEY)
  const raw = sessionStorage.getItem(key) || localStorage.getItem(key) || '0'
  const value = Number(raw)
  return Number.isFinite(value) ? value : 0
}

/** 是否勾选“记住我”。 */
export function isRemembered(): boolean {
  return localStorage.getItem(authStorageKey(REMEMBER_KEY)) === 'true'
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
  const tokenKey = authStorageKey(TOKEN_KEY)
  const userKey = authStorageKey(USER_KEY)
  const tenantKey = authStorageKey(TENANT_KEY)
  const expiresKey = authStorageKey(EXPIRES_KEY)
  localStorage.setItem(authStorageKey(REMEMBER_KEY), String(remember))
  const storage = remember ? localStorage : sessionStorage
  storage.setItem(tokenKey, token)
  storage.setItem(userKey, user)
  storage.setItem(tenantKey, String(tenantId))
  storage.setItem(expiresKey, String(expiresAt))
}

/** 清除会话（保留 remember 偏好）。 */
export function clearSession(): void {
  const keys = [TOKEN_KEY, USER_KEY, TENANT_KEY, EXPIRES_KEY].map(authStorageKey)
  for (const storage of [sessionStorage, localStorage]) {
    for (const key of keys) storage.removeItem(key)
  }
}
