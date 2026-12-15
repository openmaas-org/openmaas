/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { getToken } from './token'

/**
 * 从 JWT 解析角色（仅用于前端显隐；真正鉴权在网关/服务端）。
 */

/** JWT payload 中的角色 claim。 */
export function getRole(): string | null {
  const token = getToken()
  if (!token) return null
  const parts = token.split('.')
  if (parts.length < 2) return null
  try {
    const payload = JSON.parse(decodeBase64Url(parts[1]))
    return typeof payload.role === 'string' ? payload.role : null
  } catch {
    return null
  }
}

/** 是否平台管理员。 */
export function isPlatformAdmin(): boolean {
  return getRole() === 'PLATFORM_ADMIN'
}

/** 是否可进入管理面板（平台/租户管理员）。 */
export function canManage(): boolean {
  const role = getRole()
  return role === 'PLATFORM_ADMIN' || role === 'TENANT_ADMIN'
}

function decodeBase64Url(input: string): string {
  const base64 = input.replace(/-/g, '+').replace(/_/g, '/')
  const padded = base64 + '='.repeat((4 - (base64.length % 4)) % 4)
  const binary = atob(padded)
  const bytes = Uint8Array.from(binary, (c) => c.charCodeAt(0))
  return new TextDecoder().decode(bytes)
}
