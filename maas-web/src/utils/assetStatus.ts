/**
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 基模收尾扫描：状态语义（色调）与「按原因给建议动作」的统一映射。
 *
 * 任务级与变体级共用同一套色调，避免「任务失败但变体可用」的困惑：
 * success=可用 / warning=待确认 / danger=失败或阻断 / primary=进行中 / neutral=终态非可用。
 */
import type { ModelAssetVariant } from '@/api/types'

export type Tone = 'neutral' | 'primary' | 'success' | 'warning' | 'danger' | 'info' | 'accent'

const IN_PROGRESS = ['verifying', 'scanning', 'metadata_extracting', 'compliance_checking']

/** 变体资产 → 色调。 */
export function variantTone(
  v: Pick<ModelAssetVariant, 'status' | 'disposition' | 'schedulable' | 'awaitingAck'>
): Tone {
  if (v.disposition === 'block' || v.disposition === 'quarantine') return 'danger'
  if (v.status === 'failed' || v.status === 'blocked' || v.status === 'quarantined') return 'danger'
  if (v.status === 'warn' || v.awaitingAck) return 'warning'
  if (v.schedulable) return 'success'
  if (IN_PROGRESS.includes(v.status)) return 'primary'
  return 'neutral'
}

/** 收尾扫描任务 → 色调。 */
export function scanTaskTone(status?: string | null): Tone {
  switch (status) {
    case 'succeeded':
      return 'success'
    case 'failed':
      return 'danger'
    case 'running':
      return 'primary'
    default:
      return 'neutral'
  }
}

/** 由 reasonCode 映射建议动作的 i18n key（无匹配返回空串）。 */
export function reasonSuggestionKey(code?: string | null): string {
  switch (code) {
    case 'onnx_checker_inconclusive':
      return 'scan.suggest.onnxInconclusive'
    case 'onnx_deep_skipped':
    case 'onnx_structure_only':
      return 'scan.suggest.onnxStructureOnly'
    case 'onnx_load_failed':
    case 'onnx_structural_error':
      return 'scan.suggest.onnxBroken'
    case 'index_shard_missing':
    case 'shard_missing':
      return 'scan.suggest.shardMissing'
    case 'index_unparsable':
      return 'scan.suggest.indexUnparsable'
    case 'gguf_invalid_magic':
    case 'gguf_read_failed':
      return 'scan.suggest.ggufBroken'
    case 'scan_variant_error':
      return 'scan.suggest.retry'
    case 'security_risk':
      return 'scan.suggest.securityRisk'
    case 'license_unmatched':
      return 'scan.suggest.licenseUnmatched'
    case 'license_undeclared':
      return 'scan.suggest.licenseUndeclared'
    case 'awaiting_ack':
      return 'scan.suggest.awaitingAck'
    default:
      return ''
  }
}


/** 变体原始状态 → 色调。 */
export function variantStatusTone(status?: string | null): Tone {
  switch (status) {
    case 'ready': return 'success'
    case 'warn': return 'warning'
    case 'failed':
    case 'blocked':
    case 'quarantined': return 'danger'
    default: return 'neutral'
  }
}

/** 处置（disposition）→ 色调。 */
export function dispositionTone(disposition?: string | null): Tone {
  switch ((disposition || '').toLowerCase()) {
    case 'allow': return 'success'
    case 'warn': return 'warning'
    case 'block':
    case 'quarantine': return 'danger'
    default: return 'neutral'
  }
}

/** 安全级别（security.level）→ 色调。 */
export function securityTone(level?: string | null): Tone {
  switch ((level || '').toLowerCase()) {
    case 'safe': return 'success'
    case 'warn': return 'warning'
    case 'risk': return 'danger'
    case 'skipped': return 'neutral'
    default: return 'info'
  }
}

/** 角色（model/component）→ 色调。 */
export function roleTone(role?: string | null): Tone {
  return role === 'component' ? 'accent' : 'primary'
}

/** 可调度 → 色调。 */
export function schedulableTone(ok: boolean): Tone {
  return ok ? 'success' : 'neutral'
}

/** 拉取任务状态 → 色调。 */
export function pullTaskTone(status?: string | null): Tone {
  switch (status) {
    case 'running': return 'primary'
    case 'succeeded': return 'success'
    case 'paused': return 'warning'
    case 'failed': return 'danger'
    case 'pending': return 'neutral'
    default: return 'neutral'
  }
}
