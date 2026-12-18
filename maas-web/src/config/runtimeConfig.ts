/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/** 当前平台实例的公共访问配置（由管理面后端按请求 Host 返回）。 */
export interface RuntimeConfig {
  /** 平台实例标识，用于同源多实例场景下的本地存储/会话隔离。 */
  instanceId: string
  /** 网关对外基础地址，如 http://192.0.2.10:18080。 */
  gatewayBaseUrl: string
  /** 网关 API 绝对地址。 */
  apiBaseUrl: string
  /** 网关同源 API 路径，默认 /api/v1。 */
  apiPath: string
  /** 文件服务绝对地址（网关同源）。 */
  fileServiceBaseUrl: string
  /** 同源文件服务路径，默认 /api/v1/files。 */
  fileServicePath: string
  /** WebSocket 基础地址。 */
  wsBaseUrl: string
  /** 流水线 Webhook 基础地址。 */
  webhookBaseUrl: string
}

const CONFIG_PATH = '/api/v1/system/public-config'
let cached: RuntimeConfig | null = null
let loading: Promise<RuntimeConfig> | null = null

function trimSlash(value: string): string {
  return (value || '').trim().replace(/\/+$/, '')
}

function fallbackConfig(): RuntimeConfig {
  const origin = typeof window !== 'undefined' ? window.location.origin : ''
  const configured = trimSlash(import.meta.env.VITE_GATEWAY_URL || '')
  const gateway = configured.startsWith('http') ? configured : trimSlash(origin || 'http://localhost:18080')
  const ws = gateway.startsWith('https://') ? gateway.replace(/^https:/, 'wss:') : gateway.replace(/^http:/, 'ws:')
  return {
    instanceId: 'default',
    gatewayBaseUrl: gateway,
    apiBaseUrl: `${gateway}/api/v1`,
    apiPath: '/api/v1',
    fileServiceBaseUrl: `${gateway}/api/v1/files`,
    fileServicePath: '/api/v1/files',
    wsBaseUrl: ws,
    webhookBaseUrl: `${gateway}/api/v1/pipeline/triggers/webhook`
  }
}

function normalize(raw: Partial<RuntimeConfig>): RuntimeConfig {
  const fallback = fallbackConfig()
  const gateway = trimSlash(raw.gatewayBaseUrl || fallback.gatewayBaseUrl)
  const ws = trimSlash(raw.wsBaseUrl || fallback.wsBaseUrl)
  return {
    instanceId: (raw.instanceId || fallback.instanceId || 'default').trim(),
    gatewayBaseUrl: gateway,
    apiBaseUrl: trimSlash(raw.apiBaseUrl || `${gateway}/api/v1`),
    apiPath: trimSlash(raw.apiPath || fallback.apiPath),
    fileServiceBaseUrl: trimSlash(raw.fileServiceBaseUrl || `${gateway}/api/v1/files`),
    fileServicePath: trimSlash(raw.fileServicePath || fallback.fileServicePath),
    wsBaseUrl: ws,
    webhookBaseUrl: trimSlash(raw.webhookBaseUrl || `${gateway}/api/v1/pipeline/triggers/webhook`)
  }
}

/** 读取已加载配置；未加载时返回基于当前页面/构建环境的回退值。 */
export function getRuntimeConfig(): RuntimeConfig {
  return cached ?? fallbackConfig()
}

/** 启动时从管理面加载公共访问配置；失败时回退，不阻塞应用。 */
export async function loadRuntimeConfig(): Promise<RuntimeConfig> {
  if (cached) return cached
  if (loading) return loading
  loading = (async () => {
    try {
      const controller = new AbortController()
      const timer = window.setTimeout(() => controller.abort(), 3000)
      const response = await fetch(CONFIG_PATH, {
        headers: { Accept: 'application/json' },
        signal: controller.signal
      })
      window.clearTimeout(timer)
      if (!response.ok) throw new Error(`public-config HTTP ${response.status}`)
      const body = await response.json() as { data?: Partial<RuntimeConfig> } | Partial<RuntimeConfig>
      const payload = (body as { data?: Partial<RuntimeConfig> }).data
        ?? (body as Partial<RuntimeConfig>)
      cached = normalize(payload ?? {})
    } catch {
      cached = fallbackConfig()
    }
    return cached
  })()
  return loading
}
