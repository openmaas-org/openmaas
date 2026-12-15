/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { ref } from 'vue'
import {
  createCompressionPlan,
  preflightCompressionPlan,
  type CompressionPlanPreflightIssue,
  type CompressionPlanPreflightResult,
  type CreateCompressionPlanBody
} from '@/api/compressionPlan'

const UPGRADE_KEY = 'maas.compress.plan.upgrade'
const RECENT_KEY = 'maas.compress.recent'

/** 跨入口单向升级载荷。 */
export interface CompressionPlanUpgrade {
  name?: string
  sourceType?: 'artifact' | 'model'
  sourceArtifactId?: string
  sourceModelId?: string
  calibrationDatasetId?: string
  templateId?: string
  steps: NonNullable<CreateCompressionPlanBody['steps']>
  edges?: NonNullable<CreateCompressionPlanBody['edges']>
}

/** 最近使用的创建默认值。 */
export interface CompressionRecentDefaults {
  method?: string
  sourceType?: 'artifact' | 'model'
  sourceArtifactId?: string
  sourceModelId?: string
  calibrationDatasetId?: string
}

/** 生成幂等键。 */
export function newIdempotencyKey(): string {
  return globalThis.crypto?.randomUUID?.()
    || `idem-${Date.now()}-${Math.random().toString(36).slice(2)}`
}

/** 保存跨入口升级载荷。 */
export function savePlanUpgrade(payload: CompressionPlanUpgrade): void {
  sessionStorage.setItem(UPGRADE_KEY, JSON.stringify(payload))
}

/** 读取并清除跨入口升级载荷。 */
export function takePlanUpgrade(): CompressionPlanUpgrade | null {
  const raw = sessionStorage.getItem(UPGRADE_KEY)
  sessionStorage.removeItem(UPGRADE_KEY)
  if (!raw) return null
  try {
    return JSON.parse(raw) as CompressionPlanUpgrade
  } catch {
    return null
  }
}

/** 记录最近使用的创建默认值（仅前端便利，不跨租户共享）。 */
export function rememberCreateDefaults(defaults: CompressionRecentDefaults): void {
  localStorage.setItem(RECENT_KEY, JSON.stringify(defaults))
}

/** 读取最近使用的创建默认值。 */
export function readCreateDefaults(): CompressionRecentDefaults {
  try {
    return JSON.parse(localStorage.getItem(RECENT_KEY) || '{}') as CompressionRecentDefaults
  } catch {
    return {}
  }
}

/** 共享的创建前预检状态。 */
export function useCompressionPlanPreflight() {
  const issues = ref<CompressionPlanPreflightIssue[]>([])
  const valid = ref(true)
  const checking = ref(false)
  const checked = ref(false)
  let seq = 0

  async function check(body: CreateCompressionPlanBody): Promise<CompressionPlanPreflightResult> {
    const current = ++seq
    checking.value = true
    try {
      const result = await preflightCompressionPlan(body)
      if (current === seq) {
        issues.value = result.issues || []
        valid.value = result.valid
        checked.value = true
      }
      return result
    } finally {
      if (current === seq) checking.value = false
    }
  }

  function reset(): void {
    seq++
    issues.value = []
    valid.value = true
    checking.value = false
    checked.value = false
  }

  return { issues, valid, checking, checked, check, reset }
}

/** 统一创建 plan；带幂等键，后端 P0b-1 接入后生效。 */
export async function createPlanWithIdempotency(
  body: CreateCompressionPlanBody,
  idempotencyKey: string
) {
  return createCompressionPlan(body, idempotencyKey)
}
