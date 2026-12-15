/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'

/** 站内通知。 */
export interface AppNotification {
  id: string
  type: string
  title: string
  titleKey?: string
  content?: string
  contentKey?: string
  paramsJson?: string
  link?: string
  read: boolean
  createdAt?: string
}

/** 通知列表。 */
export async function listNotifications(unreadOnly = false): Promise<AppNotification[]> {
  return api.get<AppNotification[]>('/notifications', { params: { unreadOnly, limit: 50 } })
}

/** 未读数。 */
export async function unreadNotificationCount(): Promise<number> {
  return api.get<number>('/notifications/unread-count')
}

/** 标记已读。 */
export async function markNotificationRead(id: string): Promise<void> {
  await api.post(`/notifications/${id}/read`)
}

/** 全部已读。 */
export async function markAllNotificationsRead(): Promise<void> {
  await api.post('/notifications/read-all')
}
