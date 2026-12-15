/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import type { AssistantMessage, Conversation } from '@/api/assistant'

/**
 * 智伴会话导出（Markdown）。
 *
 * 拼接标题/时间/消息为 Markdown；提供下载与文件名生成。
 */

/** 导出标题（会话名或兜底）。 */
export function exportTitle(conversation: Conversation | null): string {
  return conversation?.title?.trim() || 'Assistant'
}

/**
 * 会话 → Markdown 文本。
 *
 * @param conversation 会话
 * @param messages     消息（升序）
 * @returns Markdown 文本；无可导出内容返回空串
 */
export function toMarkdown(
  conversation: Conversation | null,
  messages: AssistantMessage[]
): string {
  const usable = messages.filter((m) => (m.content ?? '').trim() || m.errorMessage)
  if (usable.length === 0) return ''
  const lines: string[] = [`# ${exportTitle(conversation)}`, '']
  lines.push(`> AI-MaaS · 智伴 · ${new Date().toLocaleString()}`, '')
  for (const m of usable) {
    lines.push(m.role === 'user' ? '## 用户' : '## 智伴', '')
    lines.push(m.errorMessage ? `⚠️ ${m.errorMessage}` : m.content, '')
    if (m.role === 'assistant' && m.completionTokens) {
      lines.push(`> Tokens: ${m.promptTokens ?? 0} + ${m.completionTokens} · ${m.latencyMs ?? 0} ms`, '')
    }
  }
  return lines.join('\n')
}

/** 生成安全的导出文件名。 */
export function exportFilename(conversation: Conversation | null): string {
  const stamp = new Date()
    .toISOString()
    .slice(0, 16)
    .replace('T', '-')
    .replace(':', '')
  const safe = exportTitle(conversation).replace(/[\\/:*?"<>|\s]+/g, '_').slice(0, 40)
  return `assistant-${safe}-${stamp}.md`
}

/**
 * 下载 Markdown 文件。
 *
 * @param filename 文件名
 * @param content  内容
 */
export function downloadMarkdown(filename: string, content: string): void {
  const blob = new Blob([content], { type: 'text/markdown;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}
