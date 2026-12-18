/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { validateToken } from '@/api/auth'
import { refreshAccessToken, revokeRemoteSession } from '@/api/session'
import {
  authStorageKey,
  clearSession,
  getTenant,
  getToken,
  getTokenExpiresAt,
  getUser,
  isRemembered,
  saveSession
} from '@/utils/token'

/**
 * 认证状态：token/用户名/租户，支持“记住我”（localStorage vs sessionStorage）。
 * 首次进入由 App 调用 validate() 强制校验一次旧 token。
 */
export const useAuthStore = defineStore('auth', () => {
  const token = ref<string>(getToken())
  const username = ref<string>(getUser())
  const tenantId = ref<number>(Number(getTenant() || 0))
  const remember = ref<boolean>(isRemembered())
  /** 是否需强制修改初始密码（登录取自网关）。 */
  const mustChangePassword = ref<boolean>(localStorage.getItem(authStorageKey('mustChange')) === '1')
  const expiresAt = ref<number>(getTokenExpiresAt())

  const isAuthenticated = computed(() => !!token.value)

  /** 写入会话（登录成功后调用）。 */
  function setSession(newToken: string, user: string, tenant: number | string = 0,
                      keep = remember.value, mustChange = false, expiresIn = 1800): void {
    token.value = newToken
    username.value = user
    tenantId.value = Number(tenant) || 0
    remember.value = keep
    mustChangePassword.value = mustChange
    expiresAt.value = Date.now() + Math.max(1, expiresIn) * 1000
    localStorage.setItem(authStorageKey('mustChange'), mustChange ? '1' : '0')
    saveSession(newToken, user, tenant, keep, expiresAt.value)
  }

  /** 退出登录；服务端撤销失败不阻塞本地退出。 */
  function logout(): void {
    void revokeRemoteSession()
    token.value = ''
    username.value = ''
    tenantId.value = 0
    mustChangePassword.value = false
    localStorage.removeItem(authStorageKey('mustChange'))
    expiresAt.value = 0
    clearSession()
  }

  /** 刷新 access token；网络异常保留本地会话，等待下次重试。 */
  async function refresh(): Promise<'ok' | 'expired' | 'error'> {
    try {
      const res = await refreshAccessToken()
      token.value = res.token
      username.value = getUser() || username.value
      tenantId.value = Number(getTenant() || tenantId.value)
      mustChangePassword.value = !!res.mustChangePassword
      expiresAt.value = Date.now() + Math.max(1, res.expiresIn) * 1000
      return 'ok'
    } catch (error) {
      const status = (error as { response?: { status?: number } })?.response?.status
      return status === 401 ? 'expired' : 'error'
    }
  }

  /**
   * 首次进入强制校验：校验旧 token，无效则清除并返回 false。
   * 无 token 时视为通过（由路由守卫引导登录）。
   */
  async function validate(): Promise<boolean> {
    if (!token.value) return true
    const ok = await validateToken()
    if (!ok) logout()
    return ok
  }

  return { token, username, tenantId, remember, mustChangePassword, expiresAt, isAuthenticated, setSession, logout, refresh, validate }
})
