/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 拉取相关文案：错误码/错误消息可读化、状态本地化。
 */
import { tt } from '@/utils/i18nText'

/** 常见错误码 → i18n key。 */
const CODE_KEYS: Record<string, string> = {
  '4300': 'errors.pull.downloadFailed',
  '4301': 'errors.pull.formatUnsupported',
  '4302': 'errors.pull.checksum',
  '4101': 'errors.pull.notFound',
  '4103': 'errors.pull.cancelled',
  '5000': 'errors.internal'
}

const PATTERNS: Array<[RegExp, string, string]> = [
  [/puller rejected/i, 'errors.pull.rejected', '拉取节点拒绝任务'],
  [/already running/i, 'errors.pull.alreadyRunning', '任务已在拉取节点运行'],
  [/timeout|timed out/i, 'errors.pull.timeout', '下载超时'],
  [/connection|refused|network|unreachable|ssl/i, 'errors.pull.network', '网络连接失败'],
  [/401|403|forbidden|unauthorized|gated|license|token/i, 'errors.pull.authRequired', '模型需要授权：请配置 Token 并接受模型许可'],
  [/checksum|sha256|mismatch/i, 'errors.pull.checksum', '校验不一致'],
  [/not found|404|no such/i, 'errors.pull.notFound', '源仓库或文件不存在']
]

/** 错误消息/错误码 → 可读文案（无法匹配则原样返回）。 */
export function readableError(raw?: string | null): string {
  if (!raw) return ''
  const text = String(raw).trim()
  const codeMatch = text.match(/^(?:code[=:]?\s*)?(\d{4,5})\b/i)
  if (codeMatch && CODE_KEYS[codeMatch[1]]) {
    // 4300 仍可能是 gated/private 403：优先提示授权，而不是泛化为“下载失败”
    if (codeMatch[1] === '4300' && /401|403|forbidden|unauthorized|gated|license|token/i.test(text)) {
      return tt('errors.pull.authRequired', text)
    }
    return tt(CODE_KEYS[codeMatch[1]], text)
  }
  for (const [re, key, def] of PATTERNS) {
    if (re.test(text)) return tt(key, def)
  }
  return text
}

/** 拉取状态 → 本地化文案。 */
export function pullStatusLabel(status?: string | null): string {
  switch (status) {
    case 'pending': return tt('pullTask.status.pending', '等待中')
    case 'running': return tt('pullTask.status.running', '下载中')
    case 'paused': return tt('pullTask.status.paused', '已暂停')
    case 'succeeded': return tt('pullTask.status.succeeded', '成功')
    case 'failed': return tt('pullTask.status.failed', '失败')
    case 'cancelled': return tt('pullTask.status.cancelled', '已取消')
    case 'abandoned': return tt('pullTask.status.abandoned', '已放弃')
    default: return status || ''
  }
}
