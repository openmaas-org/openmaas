/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'

/** 逻辑模型别名目标类型。 */
export type InferenceModelAliasTargetType = 'endpoint' | 'route'

/** 逻辑模型别名。 */
export interface InferenceModelAlias {
  id: string
  alias: string
  targetType: InferenceModelAliasTargetType
  targetId: string
  description?: string
  enabled: boolean
  createdBy?: string
  createdAt?: string
  updatedAt?: string
}

/** 创建逻辑模型别名请求体。 */
export interface CreateInferenceModelAliasBody {
  alias: string
  targetType: InferenceModelAliasTargetType
  targetId: string | number
  description?: string
}

/** 更新逻辑模型别名请求体。 */
export interface UpdateInferenceModelAliasBody {
  description?: string
  enabled?: boolean
  targetType?: InferenceModelAliasTargetType
  targetId?: string | number
}

/** 租户级推理 API Key。 */
export interface InferenceTenantApiKey {
  id: string
  name: string
  keyPrefix: string
  allowedModels: string[]
  expiresAt?: string
  revokedAt?: string
  createdAt?: string
  updatedAt?: string
  apiKeyOnce?: string
}

/** 创建租户级推理 API Key 请求体。 */
export interface CreateInferenceTenantApiKeyBody {
  name: string
  allowedModels?: string[]
  expiresAt?: string
}

interface RawModelAlias {
  id: string | number
  alias?: string
  targetType?: string
  targetId?: string | number
  description?: string
  enabled?: boolean
  createdBy?: string
  createdAt?: string
  updatedAt?: string
}

interface RawTenantApiKey {
  id: string | number
  name?: string
  keyPrefix?: string
  allowedModels?: string[] | null
  expiresAt?: string
  revokedAt?: string
  createdAt?: string
  updatedAt?: string
  apiKeyOnce?: string
}

/** 归一化模型别名。 */
function normalizeAlias(raw: RawModelAlias): InferenceModelAlias {
  return {
    id: String(raw.id),
    alias: raw.alias ?? '',
    targetType: raw.targetType === 'route' ? 'route' : 'endpoint',
    targetId: String(raw.targetId ?? ''),
    description: raw.description ?? undefined,
    enabled: raw.enabled !== false,
    createdBy: raw.createdBy ?? undefined,
    createdAt: raw.createdAt,
    updatedAt: raw.updatedAt
  }
}

/** 归一化租户级推理 API Key。 */
function normalizeApiKey(raw: RawTenantApiKey): InferenceTenantApiKey {
  return {
    id: String(raw.id),
    name: raw.name ?? '',
    keyPrefix: raw.keyPrefix ?? '',
    allowedModels: (raw.allowedModels ?? []).map((item) => String(item)),
    expiresAt: raw.expiresAt,
    revokedAt: raw.revokedAt,
    createdAt: raw.createdAt,
    updatedAt: raw.updatedAt,
    apiKeyOnce: raw.apiKeyOnce
  }
}

/** 模型别名列表。 */
export async function listInferenceModelAliases(): Promise<InferenceModelAlias[]> {
  const rows = await api.get<RawModelAlias[]>('/inference-model-aliases')
  return (rows ?? []).map(normalizeAlias)
}

/** 创建模型别名。 */
export async function createInferenceModelAlias(
  body: CreateInferenceModelAliasBody
): Promise<InferenceModelAlias> {
  return normalizeAlias(await api.post<RawModelAlias>('/inference-model-aliases', body))
}

/** 更新模型别名。 */
export async function updateInferenceModelAlias(
  id: string,
  body: UpdateInferenceModelAliasBody
): Promise<InferenceModelAlias> {
  return normalizeAlias(await api.patch<RawModelAlias>(`/inference-model-aliases/${id}`, body))
}

/** 删除模型别名。 */
export async function deleteInferenceModelAlias(id: string): Promise<void> {
  await api.delete<null>(`/inference-model-aliases/${id}`)
}

/** 租户级推理 API Key 列表。 */
export async function listInferenceTenantApiKeys(): Promise<InferenceTenantApiKey[]> {
  const rows = await api.get<RawTenantApiKey[]>('/inference-api-keys')
  return (rows ?? []).map(normalizeApiKey)
}

/** 创建租户级推理 API Key。 */
export async function createInferenceTenantApiKey(
  body: CreateInferenceTenantApiKeyBody
): Promise<InferenceTenantApiKey> {
  return normalizeApiKey(await api.post<RawTenantApiKey>('/inference-api-keys', body))
}

/** 轮换租户级推理 API Key。 */
export async function rotateInferenceTenantApiKey(id: string): Promise<InferenceTenantApiKey> {
  return normalizeApiKey(await api.post<RawTenantApiKey>(`/inference-api-keys/${id}/rotate`))
}

/** 撤销租户级推理 API Key。 */
export async function revokeInferenceTenantApiKey(id: string): Promise<InferenceTenantApiKey> {
  return normalizeApiKey(await api.post<RawTenantApiKey>(`/inference-api-keys/${id}/revoke`))
}
