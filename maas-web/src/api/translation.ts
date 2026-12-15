/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'

/** 翻译质量/资源模式。 */
export type TranslationMode = 'auto' | 'fast' | 'standard' | 'high'

/** 翻译路线：直连、经英语中转或同语言。 */
export type TranslationRoute = 'direct' | 'pivot' | 'identity'

/** 单个模式下可用的引擎。 */
export interface TranslationModeInfo {
  /** 直连引擎名，或 pivot:engineA+engineB。 */
  engine: string
  qualityStatus: 'enabled' | 'degraded' | 'disabled'
}

/** 翻译服务可用目标方向。 */
export interface TranslationTarget {
  target: string
  /** 直连引擎名，或 pivot:engineA+engineB。 */
  engine: string
  qualityStatus: 'enabled' | 'degraded' | 'disabled'
  group: string
  /** 路线；旧服务可能不返回，前端按 direct 兼容。 */
  route?: TranslationRoute
  /** 中转语言；直连为 null。 */
  via?: string | null
  modes: Partial<Record<Exclude<TranslationMode, 'auto'>, TranslationModeInfo>> & {
    auto?: TranslationModeInfo
  }
}

/** 源语言检测结果。 */
export interface TranslationDetection {
  language: string | null
  confidence: number
  reliable: boolean
  method: string
}

/** 可选术语表 profile。 */
export interface TranslationGlossary {
  id: string
  name: string
  termCount: number
}

/** 翻译服务语言项。 */
export interface TranslationLanguage {
  code: string
  name: string
  group: string
  targets: TranslationTarget[]
}

/** 单次 fallback 尝试。 */
export interface TranslationFallbackAttempt {
  engine: string
  route: string
  hop: number
  status: string
  errorCode?: string | null
  durationMs: number
}

/** 译文问题类型。 */
export type TranslationIssue = 'meaning' | 'terminology' | 'grammar' | 'format' | 'other'

/** 质量反馈；不包含原文/译文。 */
export interface TranslationFeedback {
  requestId?: string
  sourceLang: string
  targetLang: string
  route?: TranslationRoute
  via?: string | null
  modeRequested: TranslationMode
  modeEffective: TranslationMode
  engine: string
  qualityStatus: 'enabled' | 'degraded' | 'disabled'
  fallbackUsed: boolean
  glossary?: string
  issue: TranslationIssue
  note?: string
}

/** 翻译响应。 */
export interface TranslationResult {
  translatedText: string
  sourceLang: string
  targetLang: string
  engine: string
  qualityStatus: 'enabled' | 'degraded' | 'disabled'
  modeRequested: TranslationMode
  modeEffective: TranslationMode
  fallbackUsed: boolean
  fallbackReason?: string | null
  charCount: number
  processingTimeMs: number
  requestId?: string
  route?: TranslationRoute
  via?: string | null
  glossary?: string
  fallbackChain?: TranslationFallbackAttempt[]
}

/** 查询当前服务已启用的语言/方向。 */
export async function listTranslationLanguages(): Promise<TranslationLanguage[]> {
  const data = await api.get<{ languages: TranslationLanguage[] }>(
    '/translation/languages'
  )
  return data.languages || []
}

/** 查询服务启用的术语表 profile。 */
export async function listTranslationGlossaries(): Promise<{
  glossaries: TranslationGlossary[]
  default: string
}> {
  return api.get<{ glossaries: TranslationGlossary[]; default: string }>(
    '/translation/glossaries'
  )
}

/** 轻量检测源语言；低置信度时 language 为空。 */
export async function detectTranslationLanguage(text: string): Promise<TranslationDetection> {
  return api.post<TranslationDetection>('/translation/detect', { text }, { timeout: 10000 })
}

/** 提交译文质量反馈；后端只保存元数据。 */
export async function submitTranslationFeedback(
  payload: TranslationFeedback
): Promise<{ feedbackId: string }> {
  return api.post<{ feedbackId: string }>('/translation/feedback', payload, { timeout: 10000 })
}


/** 异步翻译 job 状态。 */
export type TranslationJobStatus =
  | 'QUEUED' | 'WAITING_GPU' | 'RUNNING' | 'FALLBACK'
  | 'SUCCEEDED' | 'FAILED' | 'CANCELLED'

/** 异步翻译 job。 */
export interface TranslationJob {
  jobId: string
  status: TranslationJobStatus
  createdAt?: string
  startedAt?: string
  finishedAt?: string
  progress?: number
  result?: TranslationResult | null
  error?: { code?: string; message?: string; status?: number } | null
}

/** 提交异步翻译 job。 */
export async function createTranslationJob(
  payload: {
    text: string
    sourceLang: string
    targetLang: string
    mode?: TranslationMode
    allowFallback?: boolean
    allowPivot?: boolean
    glossary?: string
  },
  idempotencyKey?: string
): Promise<{ jobId: string; status: TranslationJobStatus; pollUrl: string }> {
  return api.post('/translation/jobs', payload, {
    timeout: 15000,
    headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  })
}

/** 查询异步翻译 job。 */
export async function getTranslationJob(jobId: string): Promise<TranslationJob> {
  return api.get<TranslationJob>(`/translation/jobs/${jobId}`, { timeout: 15000 })
}

/** 取消异步翻译 job。 */
export async function cancelTranslationJob(jobId: string): Promise<TranslationJob> {
  return api.delete<TranslationJob>(`/translation/jobs/${jobId}`, { timeout: 15000 })
}

/** 同步翻译纯文本。 */
export async function translateText(
  text: string,
  sourceLang: string,
  targetLang: string,
  mode: TranslationMode = 'auto',
  allowFallback = false,
  allowPivot = true,
  glossary = '',
  signal?: AbortSignal
): Promise<TranslationResult> {
  return api.post<TranslationResult>('/translation/translate', {
    text,
    sourceLang,
    targetLang,
    mode,
    allowFallback,
    allowPivot,
    glossary: glossary || undefined
  }, { timeout: 90000, signal })
}
