/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'

/** 路由状态。 */
export type InferenceRouteStatus = 'draft' | 'canary' | 'production' | 'rolled_back'

/** 推理灰度路由。 */
export interface InferenceRoute {
  id: string
  tenantId?: string
  name: string
  stableEndpointId: string
  canaryEndpointId: string
  canaryWeight: number
  stickyKey: string
  status: InferenceRouteStatus
  gatePolicyJson?: string
  createdBy?: string
  approvedBy?: string
  createdAt?: string
  updatedAt?: string
}

/** 路由事件。 */
export interface InferenceRouteEvent {
  id: string
  routeId: string
  eventType: string
  fromWeight?: number
  toWeight?: number
  fromStatus?: string
  toStatus?: string
  reason?: string
  metricsJson?: string
  operator?: string
  createdAt?: string
}

/** judge 抽样汇总。 */
export interface InferenceRouteQuality {
  samples: number
  failures: number
  failRate: number
  ruleSamples: number
  ruleFailures: number
  ruleFailRate: number
}

/** 创建路由请求。 */
export interface CreateInferenceRouteBody {
  name: string
  stableEndpointId: string | number
  canaryEndpointId: string | number
  canaryWeight: number
  stickyKey?: string
  gatePolicyJson?: string
}

interface RawInferenceRoute {
  id: string | number
  tenantId?: string | number
  name: string
  stableEndpointId: string | number
  canaryEndpointId: string | number
  canaryWeight: number
  stickyKey: string
  status: string
  gatePolicyJson?: string
  createdBy?: string
  approvedBy?: string
  createdAt?: string
  updatedAt?: string
}

interface RawInferenceRouteEvent {
  id: string | number
  routeId: string | number
  eventType: string
  fromWeight?: number
  toWeight?: number
  fromStatus?: string
  toStatus?: string
  reason?: string
  metricsJson?: string
  operator?: string
  createdAt?: string
}

/** 归一化路由。 */
function normalizeRoute(raw: RawInferenceRoute): InferenceRoute {
  return {
    id: String(raw.id),
    tenantId: raw.tenantId == null ? undefined : String(raw.tenantId),
    name: raw.name,
    stableEndpointId: String(raw.stableEndpointId),
    canaryEndpointId: String(raw.canaryEndpointId),
    canaryWeight: Number(raw.canaryWeight) || 0,
    stickyKey: raw.stickyKey,
    status: raw.status as InferenceRouteStatus,
    gatePolicyJson: raw.gatePolicyJson ?? undefined,
    createdBy: raw.createdBy ?? undefined,
    approvedBy: raw.approvedBy ?? undefined,
    createdAt: raw.createdAt,
    updatedAt: raw.updatedAt
  }
}

/** 路由列表。 */
export async function listInferenceRoutes(): Promise<InferenceRoute[]> {
  const rows = await api.get<RawInferenceRoute[]>('/inference-routes')
  return (rows ?? []).map(normalizeRoute)
}

/** 路由详情。 */
export async function getInferenceRoute(id: string): Promise<InferenceRoute> {
  return normalizeRoute(await api.get<RawInferenceRoute>(`/inference-routes/${id}`))
}

/** 创建路由。 */
export async function createInferenceRoute(
  body: CreateInferenceRouteBody
): Promise<InferenceRoute> {
  return normalizeRoute(await api.post<RawInferenceRoute>('/inference-routes', body))
}

/** 调整灰度权重。 */
export async function updateInferenceRouteWeight(
  id: string,
  weight: number
): Promise<InferenceRoute> {
  return normalizeRoute(
    await api.put<RawInferenceRoute>(`/inference-routes/${id}/weight`, { weight })
  )
}

/** 更新门禁策略。 */
export async function updateInferenceRoutePolicy(
  id: string,
  gatePolicyJson: string
): Promise<InferenceRoute> {
  return normalizeRoute(
    await api.put<RawInferenceRoute>(`/inference-routes/${id}/policy`, { gatePolicyJson })
  )
}

/** 手动回滚到 stable。 */
export async function rollbackInferenceRoute(id: string): Promise<InferenceRoute> {
  return normalizeRoute(await api.post<RawInferenceRoute>(`/inference-routes/${id}/rollback`))
}

/** 路由事件列表。 */
export async function listInferenceRouteEvents(id: string): Promise<InferenceRouteEvent[]> {
  const rows = await api.get<RawInferenceRouteEvent[]>(`/inference-routes/${id}/events`)
  return (rows ?? []).map((raw) => ({
    id: String(raw.id),
    routeId: String(raw.routeId),
    eventType: raw.eventType,
    fromWeight: raw.fromWeight,
    toWeight: raw.toWeight,
    fromStatus: raw.fromStatus,
    toStatus: raw.toStatus,
    reason: raw.reason,
    metricsJson: raw.metricsJson,
    operator: raw.operator,
    createdAt: raw.createdAt
  }))
}

/** judge 抽样汇总。 */
export async function getInferenceRouteQuality(
  id: string,
  window = '15m'
): Promise<InferenceRouteQuality> {
  return api.get<InferenceRouteQuality>(`/inference-routes/${id}/quality`, { params: { window } })
}
