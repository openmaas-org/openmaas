/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api, ApiError } from './client'

/**
 * 认证 API —— 网关静态账号签发 JWT（POST /api/v1/auth/token）
 *
 * 该接口直接返回对象（非 Result 包装），响应拦截器原样透传。
 */

export interface LoginResult {
  token: string
  tokenType: string
  expiresIn: number
  tenantId: number
  role?: string
  mustChangePassword?: boolean
}

/** 登录换取 JWT；多租户部署可显式传 tenantCode 或 tenantDomain。 */
export async function login(
  username: string,
  password: string,
  remember = true,
  tenantCode?: string,
  tenantDomain?: string
): Promise<LoginResult> {
  const body: Record<string, unknown> = { username, password, remember }
  if (tenantCode?.trim()) body.tenantCode = tenantCode.trim()
  if (tenantDomain?.trim()) body.tenantDomain = tenantDomain.trim()
  return api.post<LoginResult>('/auth/token', body, { withCredentials: true })
}

/**
 * 校验当前 token 是否有效（首次进入强制校验）。
 *
 * 调用受保护接口：401/40100 → 无效；网络等其它错误 → 视为有效（避免误登出）。
 */
export async function validateToken(): Promise<boolean> {
  try {
    await api.get('/base-models', { params: { page: 1, size: 1 } })
    return true
  } catch (e) {
    if (e instanceof ApiError && (e.code === 401 || e.code === 40100)) return false
    return true
  }
}
