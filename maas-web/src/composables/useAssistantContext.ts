/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { onBeforeUnmount, onMounted, watch } from 'vue'
import { useAssistantStore } from '@/stores/assistant'

/**
 * 页面上下文采集（P1 上下文感知）。
 *
 * 页面在 setup 中调用；挂载时上报、数据变化时刷新、卸载时清除（仅清除自身页面，避免误清父级）。
 *
 * @param page  页面标识（gpu/inference/training/training-detail/dataset）
 * @param facts 事实摘要取值函数（内部使用响应式 ref，变化自动刷新）
 */
export function useAssistantContext(
  page: string,
  facts: () => Record<string, unknown>
): void {
  const store = useAssistantStore()
  const apply = (): void => store.setContext({ page, facts: facts() })

  onMounted(apply)
  watch(facts, apply, { deep: true })
  onBeforeUnmount(() => store.clearContext(page))
}
