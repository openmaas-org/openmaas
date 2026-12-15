/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/** 状态跃迁图/状态变化的角色配色（与后端 states().type 对齐）。 */
export type FlowType = 'initial' | 'working' | 'success' | 'error' | 'terminal'

/** 角色 → 颜色。 */
export const FLOW_COLORS: Record<FlowType, string> = {
  initial: 'var(--text-secondary)',
  working: 'var(--color-primary)',
  success: 'var(--color-success)',
  error: 'var(--color-danger)',
  terminal: 'var(--text-tertiary, #666)'
}

/** 状态 wire → 角色类型。 */
export function flowTypeOf(wire?: string): FlowType {
  switch (wire) {
    case 'pending': return 'initial'
    case 'succeeded': return 'success'
    case 'failed': return 'error'
    case 'cancelled':
    case 'abandoned': return 'terminal'
    default: return 'working'
  }
}

/** 状态 wire → 颜色。 */
export function flowColorOf(wire?: string): string {
  return FLOW_COLORS[flowTypeOf(wire)]
}
