/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import type { CompressionPlanDetail } from './compressionPlan'

/** 方案模板。 */
export interface CompressionPlanTemplate {
  id: string
  tenantId: string
  scope: 'BUILTIN' | 'TENANT'
  code: string
  name: string
  description?: string
  status: 'draft' | 'reviewing' | 'published' | 'archived'
  version: number
  definition?: {
    steps?: Array<{
      stepKey: string
      stepType: string
      subtype?: string
      displayName?: string
      params?: Record<string, unknown>
    }>
    edges?: Array<{ fromStepKey: string; toStepKey: string; condition?: string }>
  }
  inputSchema?: Record<string, unknown>
  createdAt?: string
  updatedAt?: string
  publishedAt?: string
  usageCount?: number
}

/** 模板历史版本。 */
export interface CompressionPlanTemplateVersion {
  id: string
  version: number
  definition?: CompressionPlanTemplate['definition']
  inputSchema?: Record<string, unknown>
  createdBy?: string
  createdAt?: string
  publishedAt?: string
  publishedBy?: string
}

/** 模板创建/更新请求。 */
export interface CompressionPlanTemplateBody {
  code: string
  name: string
  description?: string
  steps: NonNullable<CompressionPlanTemplate['definition']>['steps']
  edges: NonNullable<CompressionPlanTemplate['definition']>['edges']
  inputSchema?: Record<string, unknown>
}

/** 模板列表。 */
export async function listCompressionPlanTemplates(): Promise<CompressionPlanTemplate[]> {
  return api.get<CompressionPlanTemplate[]>('/compression-plan-templates')
}

/** 模板详情。 */
export async function getCompressionPlanTemplate(id: string): Promise<CompressionPlanTemplate> {
  return api.get<CompressionPlanTemplate>(`/compression-plan-templates/${id}`)
}

/** 创建草稿模板。 */
export async function createCompressionPlanTemplate(body: CompressionPlanTemplateBody): Promise<CompressionPlanTemplate> {
  return api.post<CompressionPlanTemplate>('/compression-plan-templates', body)
}

/** 更新草稿模板。 */
export async function updateCompressionPlanTemplate(id: string, body: CompressionPlanTemplateBody): Promise<CompressionPlanTemplate> {
  return api.put<CompressionPlanTemplate>(`/compression-plan-templates/${id}`, body)
}

/** 模板历史版本。 */
export async function listCompressionPlanTemplateVersions(id: string): Promise<CompressionPlanTemplateVersion[]> {
  return api.get<CompressionPlanTemplateVersion[]>(`/compression-plan-templates/${id}/versions`)
}

/** 回滚历史版本为新的草稿。 */
export async function rollbackCompressionPlanTemplate(id: string, version: number): Promise<CompressionPlanTemplate> {
  return api.post<CompressionPlanTemplate>(`/compression-plan-templates/${id}/rollback/${version}`)
}

/** 提交审核。 */
export async function submitReviewCompressionPlanTemplate(id: string): Promise<CompressionPlanTemplate> {
  return api.post<CompressionPlanTemplate>(`/compression-plan-templates/${id}/submit-review`)
}

/** 审核通过。 */
export async function approveCompressionPlanTemplate(id: string, note?: string): Promise<CompressionPlanTemplate> {
  return api.post<CompressionPlanTemplate>(`/compression-plan-templates/${id}/approve`, { note })
}

/** 审核驳回。 */
export async function rejectCompressionPlanTemplate(id: string, note?: string): Promise<CompressionPlanTemplate> {
  return api.post<CompressionPlanTemplate>(`/compression-plan-templates/${id}/reject`, { note })
}

/** 发布模板。 */
export async function publishCompressionPlanTemplate(id: string): Promise<CompressionPlanTemplate> {
  return api.post<CompressionPlanTemplate>(`/compression-plan-templates/${id}/publish`)
}

/** 归档模板。 */
export async function archiveCompressionPlanTemplate(id: string): Promise<CompressionPlanTemplate> {
  return api.post<CompressionPlanTemplate>(`/compression-plan-templates/${id}/archive`)
}

/** 从模板实例化 draft 方案。 */
export async function instantiateCompressionPlanTemplate(
  id: string,
  body: { name: string; sourceModelId?: string | number; sourceArtifactId?: string | number; calibrationDatasetId?: string | number }
): Promise<CompressionPlanDetail> {
  return api.post<CompressionPlanDetail>(`/compression-plan-templates/${id}/instantiate`, body)
}
