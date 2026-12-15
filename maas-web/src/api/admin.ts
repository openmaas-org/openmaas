/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { toPage, type PageResult, type RawPage, type PageParams } from './types'

/**
 * 平台管理面板 API（admin-service，经网关 /api/v1/admin）。
 */

/** 租户。 */
export interface AdminTenant {
  id: string
  code: string
  domain?: string
  name: string
  description?: string
  status: string
  quotaJson?: string
  defaultRole?: string
  createdAt?: string
  updatedAt?: string
}

/** 用户。 */
export interface AdminUser {
  id: string
  tenantId: string
  username: string
  displayName?: string
  email?: string
  description?: string
  status: string
  isPlatformAdmin?: boolean
  mustChangePassword?: boolean
  lastLoginAt?: string
  createdAt?: string
  roles?: string[]
}

/** 角色。 */
export interface AdminRole {
  id: string
  tenantId: string
  code: string
  name: string
  description?: string
  isSystem?: boolean
  permissions?: string
  createdAt?: string
  updatedAt?: string
}

/** 审计日志。 */
export interface AdminAuditLog {
  id: string
  tenantId: string
  userId?: string
  username?: string
  action: string
  resource?: string
  resourceId?: string
  detailJson?: string
  ip?: string
  createdAt?: string
}

/** 助手模型配置（管理端视图）。 */
export interface AdminAssistantConfig {
  tenantId?: string
  provider: string
  baseUrl: string
  apiKeyMasked: string
  hasApiKey: boolean
  model: string
  temperature?: number
  maxTokens?: number
  source: string
  secretConfigured?: boolean
}

export async function listTenants(
  params: PageParams & { status?: string }
): Promise<PageResult<AdminTenant>> {
  const raw = await api.get<RawPage<AdminTenant>>('/admin/tenants', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map((t) => ({ ...t, id: String(t.id) })) }
}

export async function createTenant(body: {
  code: string
  domain?: string
  name: string
  description?: string
  quotaJson?: string
  defaultRole?: string
}): Promise<AdminTenant> {
  return api.post<AdminTenant>('/admin/tenants', body)
}

export async function getTenant(id: string): Promise<AdminTenant> {
  const raw = await api.get<AdminTenant>(`/admin/tenants/${id}`)
  return { ...raw, id: String(raw.id) }
}

export async function setTenantStatus(id: string, status: string): Promise<AdminTenant> {
  return api.put<AdminTenant>(`/admin/tenants/${id}/status`, undefined, { params: { status } })
}

export async function deleteTenant(id: string): Promise<void> {
  await api.delete<null>(`/admin/tenants/${id}`)
}

export async function updateTenant(
  id: string,
  body: { name?: string; domain?: string; status?: string; quotaJson?: string; description?: string; defaultRole?: string }
): Promise<AdminTenant> {
  return api.put<AdminTenant>(`/admin/tenants/${id}`, body)
}

export async function getUser(id: string): Promise<AdminUser> {
  const raw = await api.get<AdminUser>(`/admin/users/${id}`)
  return { ...raw, id: String(raw.id) }
}

/** 修改当前用户密码。 */
export async function changeMyPassword(oldPassword: string, newPassword: string): Promise<void> {
  await api.post<null>('/admin/me/password', { oldPassword, newPassword })
}

export async function listUsers(
  params: PageParams & { tenantId?: string }
): Promise<PageResult<AdminUser>> {
  const raw = await api.get<RawPage<AdminUser>>('/admin/users', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map((u) => ({ ...u, id: String(u.id) })) }
}

export async function createUser(body: {
  tenantId?: string
  username: string
  displayName?: string
  email?: string
  description?: string
  password: string
  roles?: string[]
  platformAdmin?: boolean
}): Promise<AdminUser> {
  return api.post<AdminUser>('/admin/users', body)
}

export async function setUserStatus(id: string, status: string): Promise<AdminUser> {
  return api.put<AdminUser>(`/admin/users/${id}/status`, undefined, { params: { status } })
}

export async function deleteUser(id: string): Promise<void> {
  await api.delete<null>(`/admin/users/${id}`)
}

export async function updateUser(
  id: string,
  body: { displayName?: string; email?: string; description?: string; status?: string; roles?: string[] }
): Promise<AdminUser> {
  return api.put<AdminUser>(`/admin/users/${id}`, body)
}

export async function resetUserPassword(id: string, newPassword: string): Promise<void> {
  await api.post<null>(`/admin/users/${id}/reset-password`, { newPassword })
}

export async function listRoles(tenantId = '0'): Promise<AdminRole[]> {
  const raw = await api.get<AdminRole[]>('/admin/roles', { params: { tenantId } })
  return (raw ?? []).map((r) => ({ ...r, id: String(r.id) }))
}

/** 权限目录（模块 → 操作）。 */
export async function getPermissionCatalog(): Promise<Record<string, string[]>> {
  return api.get<Record<string, string[]>>('/admin/permissions')
}

export async function createRole(body: {
  tenantId?: string
  code: string
  name?: string
  description?: string
  permissions?: string
}): Promise<AdminRole> {
  return api.post<AdminRole>('/admin/roles', body)
}

export async function updateRole(
  id: string,
  body: { name?: string; description?: string; permissions?: string }
): Promise<AdminRole> {
  return api.put<AdminRole>(`/admin/roles/${id}`, body)
}

export async function getRole(id: string): Promise<AdminRole> {
  const raw = await api.get<AdminRole>(`/admin/roles/${id}`)
  return { ...raw, id: String(raw.id) }
}

export async function deleteRole(id: string): Promise<void> {
  await api.delete<null>(`/admin/roles/${id}`)
}

export async function listAuditLogs(
  params: PageParams & { tenantId?: string; action?: string; resource?: string }
): Promise<PageResult<AdminAuditLog>> {
  const raw = await api.get<RawPage<AdminAuditLog>>('/admin/audit-logs', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map((l) => ({ ...l, id: String(l.id) })) }
}

export async function getAdminAssistantConfig(tenantId?: string): Promise<AdminAssistantConfig> {
  return api.get<AdminAssistantConfig>('/admin/assistant/model-config', { params: { tenantId } })
}

export async function updateAdminAssistantConfig(
  tenantId: string | undefined,
  body: { baseUrl: string; apiKey?: string; model: string; temperature?: number; maxTokens?: number }
): Promise<AdminAssistantConfig> {
  return api.put<AdminAssistantConfig>('/admin/assistant/model-config', body, {
    params: { tenantId }
  })
}

export async function testAdminAssistantConfig(
  tenantId?: string
): Promise<{ ok: boolean; model?: string; latencyMs?: number; message?: string }> {
  return api.post('/admin/assistant/model-config/test', undefined, { params: { tenantId } })
}

/** GPU 策略。 */
export interface AdminGpuPolicy {
  scope: string
  scopeKey?: string
  idleTtlSeconds: number
  wakeOnRequest: boolean
  maxConcurrentWakeups: number
  unfreeTraining: boolean
  updatedAt?: string
}

export async function getAdminGpuPolicy(scope: string, scopeKey?: string, tenantId?: string): Promise<AdminGpuPolicy> {
  return api.get<AdminGpuPolicy>(`/admin/gpu-policies/${scope}`, {
    params: { scopeKey, tenantId }
  })
}

export async function updateAdminGpuPolicy(
  scope: string,
  body: { scopeKey?: string; idleTtlSeconds: number; wakeOnRequest?: boolean; maxConcurrentWakeups?: number; unfreeTraining?: boolean },
  tenantId?: string
): Promise<AdminGpuPolicy> {
  return api.put<AdminGpuPolicy>(`/admin/gpu-policies/${scope}`, body, { params: { tenantId } })
}

/** 系统设置项。 */
export interface AdminSettingItem {
  key: string
  value: string
  hasValue: boolean
  encrypted: boolean
}

/** 管理概览。 */
export interface AdminOverview {
  tenantCount: number
  userCount: number
  roleCount: number
  auditLast24h: number
}

export async function getAdminSettings(tenantId?: string): Promise<AdminSettingItem[]> {
  return api.get<AdminSettingItem[]>('/admin/settings', { params: { tenantId } })
}

export async function updateAdminSettings(
  values: Record<string, string>,
  tenantId?: string
): Promise<AdminSettingItem[]> {
  return api.put<AdminSettingItem[]>('/admin/settings', values, { params: { tenantId } })
}

export async function getAdminOverview(tenantId?: string): Promise<AdminOverview> {
  return api.get<AdminOverview>('/admin/overview', { params: { tenantId } })
}

/** 用量记录。 */
export interface AdminUsageRow {
  usageDate: string
  metric: string
  quantity: number
  costYuan: number
}

/** 用量视图。 */
export interface AdminUsage {
  records: AdminUsageRow[]
  totals: Record<string, number>
  costYuan: number
}

/** 租户选项。 */
export interface AdminTenantOption {
  id: string
  name: string
}

export async function listTenantOptions(): Promise<AdminTenantOption[]> {
  const raw = await api.get<AdminTenantOption[]>('/admin/tenants/options')
  return (raw ?? []).map((t) => ({ ...t, id: String(t.id) }))
}

export async function getAdminQuotaDefaults(): Promise<{
  monthlyCostYuan: number
  monthlyTokens: number
  monthlyGpuHours: number
}> {
  return api.get('/admin/quota/defaults')
}

/** 配额视图。 */
export interface AdminQuota {
  tenantId: string
  tenantName?: string
  period: string
  quota: { monthlyCostYuan: number; monthlyTokens: number; monthlyGpuHours: number }
  usage: { costYuan: number; tokens: number; gpuHours: number }
  percent: { cost: number; tokens: number; gpuHours: number }
}

/** 告警。 */
export interface AdminAlert {
  id: string
  tenantId: string
  period: string
  type: string
  threshold: number
  actual: number
  message?: string
  acknowledged?: boolean
  createdAt?: string
}

export async function getAdminUsage(tenantId?: string, from?: string, to?: string): Promise<AdminUsage> {
  return api.get<AdminUsage>('/admin/usage', { params: { tenantId, from, to } })
}

export async function refreshAdminUsage(date?: string): Promise<number> {
  return api.post<number>('/admin/usage/refresh', undefined, { params: { date } })
}

export async function getAdminQuota(tenantId?: string): Promise<AdminQuota> {
  return api.get<AdminQuota>('/admin/quota', { params: { tenantId } })
}

export async function updateAdminQuota(
  tenantId: string | undefined,
  quota: { monthlyCostYuan: number; monthlyTokens: number; monthlyGpuHours: number }
): Promise<AdminQuota> {
  return api.put<AdminQuota>('/admin/quota', quota, { params: { tenantId } })
}

export async function listAdminAlerts(tenantId?: string, unack = false): Promise<AdminAlert[]> {
  return api.get<AdminAlert[]>('/admin/alerts', { params: { tenantId, unack } })
}

export async function ackAdminAlert(id: string): Promise<void> {
  await api.post<null>(`/admin/alerts/${id}/ack`)
}
