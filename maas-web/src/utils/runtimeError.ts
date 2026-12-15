/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 运行时错误本地化：解析 `<code>: <detail>`，按 WS 错误码取词；
 * 未知码回退到常见原因匹配，避免非中英语种直接显示中文细节。
 */
import i18n from '@/i18n'
import { tt } from '@/utils/i18nText'

/** WS 运行时错误码 → i18n key（与 docs/protocol/ws-message-schema.json 同源）。 */
const CODE_KEYS: Record<string, string> = {
  '1000': 'errors.runtime.ok',
  '4001': 'errors.runtime.authFailed',
  '4002': 'errors.runtime.tokenExpired',
  '4003': 'errors.runtime.typeMismatch',
  '4004': 'errors.runtime.nodeConnected',
  '4100': 'errors.runtime.invalidPayload',
  '4101': 'errors.runtime.taskNotFound',
  '4102': 'errors.runtime.taskRunning',
  '4103': 'errors.runtime.taskCancelled',
  '4200': 'errors.runtime.oom',
  '4201': 'errors.runtime.gpuUnavailable',
  '4202': 'errors.runtime.memoryInsufficient',
  '4300': 'errors.runtime.modelDownloadFailed',
  '4301': 'errors.runtime.modelFormatUnsupported',
  '4302': 'errors.runtime.checksumMismatch',
  '4400': 'errors.runtime.trainingFailed',
  '4401': 'errors.runtime.dataInvalid',
  '4402': 'errors.runtime.envUnsupported',
  '4500': 'errors.runtime.inferenceLoadFailed',
  '4501': 'errors.runtime.nsfwBlocked',
  '5000': 'errors.runtime.internal',
}

/** 常见原因 → i18n key。 */
const PATTERNS: Array<[RegExp, string]> = [
  [/out of memory|\boom\b|cuda.*memory|显存不足/i, 'errors.runtime.oom'],
  [/no module named|importerror|请安装|环境不支持/i, 'errors.runtime.envUnsupported'],
  [/数据集|jsonl|split|样本|字段|缺少数据|数据为空/i, 'errors.runtime.dataInvalid'],
  [/timeout|timed out|超时/i, 'errors.runtime.timeout'],
  [/connection|network|refused|unreachable/i, 'errors.runtime.network'],
  [/transformers|tokenizer|architecture|不支持该.*模型/i, 'errors.runtime.imageCompat']
]

/** 当前语言。 */
function currentLocale(): string {
  return (i18n.global.locale as unknown as { value?: string }).value || 'zh-CN'
}

/** 运行时错误 → 本地化文案。 */
export function readableRuntimeError(raw?: string | null): string {
  if (!raw) return ''
  const text = String(raw).trim()
  const match = text.match(/^(\d{4,5})\s*[:：]\s*([\s\S]*)$/)
  const code = match?.[1]
  const detail = (match?.[2] ?? text).trim()

  // 简体中文保留后端具体原因，信息量更大。
  if (currentLocale() === 'zh-CN') return detail || text

  const pattern = PATTERNS.find(([re]) => re.test(detail) || re.test(text))?.[1]
  if (pattern) return tt(pattern, '')

  const key = code ? CODE_KEYS[code] : ''
  if (key) return tt(key, '')

  if (detail && !/[\u4e00-\u9fff]/.test(detail)) return detail
  return tt('errors.runtime.failed', '运行失败，请查看日志')
}
