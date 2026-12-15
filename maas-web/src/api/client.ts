/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import axios, { type AxiosError, type AxiosRequestConfig } from 'axios'
import type { ApiResponse } from './types'
import { refreshAccessToken } from './session'
import { clearSession, getTenant, getToken } from '@/utils/token'
import { tt } from '@/utils/i18nText'
import i18n from '@/i18n'

declare module 'axios' {
  interface AxiosRequestConfig {
    /** 业务 401（如推理 API Key）不触发平台会话刷新/退出。 */
    skipAuthRefresh?: boolean
    /** 内部标记：401 刷新后只重试一次。 */
    _authRetried?: boolean
  }
}

/**
 * Axios 客户端 —— 对照规划文档 §9.9 / 第六步 API 层
 *
 * - 统一 baseURL=/api/v1（网关），超时 15s；
 * - 请求拦截：注入 Bearer Token 与 X-Tenant-Id（本地存储），DEV 打印 [API] 日志；
 * - 响应拦截：解包 Result.code，code!==0 抛 ApiError（40902 抛 ConflictError），
 *   网络错误抛 ApiError(-1)；HTTP 401 清除本地 token。
 *
 * 说明：本项目登录/鉴权暂未纳入新 UI（规划未含登录页）；token 复用具名键 maas.token，
 * 401 时仅清除凭据并抛错，不做页面跳转。
 */

/** 业务/HTTP 错误的本地化文案：优先按错误码取词，其次保留非中文详情，最后回退通用文案。 */
function localizedError(code: number, backendMessage?: string): string {
  // 简体中文环境优先展示后端的具体业务原因（通常信息量更大）。
  const locale = (i18n.global.locale as unknown as { value?: string }).value || 'zh-CN'
  if (locale === 'zh-CN' && backendMessage) return backendMessage
  const byCode = tt(`errors.code.${code}`, '')
  if (byCode) return byCode
  if (backendMessage && !/[\u4e00-\u9fff]/.test(backendMessage)) return backendMessage
  return tt('errors.unknown', '请求失败，请稍后重试')
}

/** HTTP 状态码本地化文案。 */
function httpErrorMessage(status: number, backendMessage?: string): string {
  const byStatus = tt(`errors.http.${status}`, '')
  if (byStatus) return byStatus
  if (backendMessage && !/[\u4e00-\u9fff]/.test(backendMessage)) return backendMessage
  return tt('errors.httpGeneric', '请求失败（{status}）', { status })
}

/** 未授权：清除凭据并跳转登录页，携带 redirect 以便登录后回到原页面。 */
function isAuthPath(url?: string): boolean {
  return !!url && url.includes('/auth/')
}

function handleUnauthorized(): void {
  clearSession()
  if (window.location.pathname.startsWith('/login')) {
    return
  }
  // 记录当前位置（path+query+hash），登录成功后由 LoginView 读取 redirect 回跳
  const current = `${window.location.pathname}${window.location.search}${window.location.hash}`
  const params = new URLSearchParams({ expired: '1' })
  if (current && current !== '/') params.set('redirect', current)
  window.location.href = `/login?${params.toString()}`
}

const client = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '/api/v1',
  timeout: 15000,
  withCredentials: true,
  headers: { 'Content-Type': 'application/json' }
})

interface RefreshRetry {
  handled: boolean
  expired: boolean
  data?: any
}

/** 尝试刷新并重放原请求；网络异常不清除本地会话。 */
async function retryAfterRefresh(config: AxiosRequestConfig): Promise<RefreshRetry> {
  if (config.skipAuthRefresh || isAuthPath(config.url)) return { handled: false, expired: false }
  if (config._authRetried) return { handled: false, expired: true }
  config._authRetried = true
  try {
    const result = await refreshAccessToken()
    config.headers = { ...(config.headers || {}), Authorization: `Bearer ${result.token}` }
    return { handled: true, expired: false, data: await client.request(config) }
  } catch (error) {
    const status = (error as { response?: { status?: number } })?.response?.status
    return { handled: false, expired: status === 401 }
  }
}

client.interceptors.request.use((config) => {
  const token = getToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  config.headers['X-Tenant-Id'] = getTenant()
  const locale = (i18n.global.locale as unknown as { value?: string }).value
  if (locale) config.headers['Accept-Language'] = locale
  // FormData 必须让浏览器生成 multipart boundary；全局默认 JSON 不能继续沿用。
  if (config.data instanceof FormData) {
    delete config.headers['Content-Type']
  }
  if (import.meta.env.DEV) {
    console.log(
      `[API] ${config.method?.toUpperCase()} ${config.url}`,
      config.params ?? config.data ?? ''
    )
  }
  return config
})

client.interceptors.response.use(
  // 返回已解包的业务数据（axios 类型要求 AxiosResponse，此处按项目约定放宽）
  async (response): Promise<any> => {
    const body = response.data as ApiResponse<unknown> | unknown
    // 统一响应体（含 code）；网关 auth 等接口直接返回对象，无 code 时原样返回
    if (body && typeof body === 'object' && typeof (body as { code?: unknown }).code === 'number') {
      const res = body as ApiResponse<unknown>
      if (res.code !== 0) {
        if (res.code === 40100 || res.code === 401) {
          const retry = await retryAfterRefresh(response.config)
          if (retry.handled) return retry.data
          if (retry.expired) handleUnauthorized()
        }
        if (res.code === 40902) {
          return Promise.reject(new ConflictError(localizedError(res.code, res.message)))
        }
        return Promise.reject(new ApiError(res.code, localizedError(res.code, res.message), res.traceId))
      }
      return res.data
    }
    return body
  },
  async (error: AxiosError<{ message?: string }>) => {
    if (!error.response) {
      const timedOut = error.code === 'ECONNABORTED'
        || /timeout/i.test(error.message || '')
      console.error('[API] Network Error:', error.message)
      return Promise.reject(new ApiError(-1, timedOut
        ? tt('errors.timeout', '请求超时，请稍后重试')
        : tt('errors.network', '网络异常，请检查连接')))
    }
    const status = error.response.status
    const message = httpErrorMessage(status, error.response.data?.message)
    console.error(`[API] HTTP ${status}:`, message)
    if (status === 401) {
      const retry = await retryAfterRefresh(error.config || {})
      if (retry.handled) return retry.data
      if (retry.expired) handleUnauthorized()
    }
    return Promise.reject(new ApiError(status, message))
  }
)

/** 业务错误。 */
export class ApiError extends Error {
  code: number
  traceId?: string
  constructor(code: number, message: string, traceId?: string) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.traceId = traceId
  }
}

/** 冲突错误（如存在进行中任务 40902）。 */
export class ConflictError extends ApiError {
  constructor(message: string) {
    super(40902, message)
    this.name = 'ConflictError'
  }
}

/**
 * 类型化请求助手：响应拦截器已解包为业务数据，这里的返回类型即业务数据 T。
 */
export const api = {
  get: <T>(url: string, config?: AxiosRequestConfig) =>
    client.get(url, config) as unknown as Promise<T>,
  post: <T>(url: string, data?: unknown, config?: AxiosRequestConfig) =>
    client.post(url, data, config) as unknown as Promise<T>,
  put: <T>(url: string, data?: unknown, config?: AxiosRequestConfig) =>
    client.put(url, data, config) as unknown as Promise<T>,
  patch: <T>(url: string, data?: unknown, config?: AxiosRequestConfig) =>
    client.patch(url, data, config) as unknown as Promise<T>,
  delete: <T>(url: string, config?: AxiosRequestConfig) =>
    client.delete(url, config) as unknown as Promise<T>
}

export default client
