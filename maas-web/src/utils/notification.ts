/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/** 站内通知文案本地化：优先用后端下发的 titleKey/contentKey 与参数。 */
import i18n from '@/i18n'
import { tt } from '@/utils/i18nText'
import type { AppNotification } from '@/api/notifications'

/** 解析参数 JSON。 */
function paramsOf(item: AppNotification): Record<string, unknown> | undefined {
  if (!item.paramsJson) return undefined
  try {
    const parsed = JSON.parse(item.paramsJson) as unknown
    return parsed && typeof parsed === 'object' ? parsed as Record<string, unknown> : undefined
  } catch {
    return undefined
  }
}

/** 当前是否为简体中文。 */
function isZh(): boolean {
  return ((i18n.global.locale as unknown as { value?: string }).value || 'zh-CN') === 'zh-CN'
}

/** 通知标题（本地化）。 */
export function notificationTitle(item: AppNotification): string {
  const named = paramsOf(item)
  if (item.titleKey) return tt(item.titleKey, item.title, named)
  return item.title
}

/** 通知内容（本地化；zh-CN 保留后端原文细节）。 */
export function notificationContent(item: AppNotification): string {
  if (isZh() && item.content) return item.content
  const named = paramsOf(item)
  if (item.contentKey) return tt(item.contentKey, item.content || '', named)
  const text = item.content || ''
  return /[\u4e00-\u9fff]/.test(text) ? '' : text
}
