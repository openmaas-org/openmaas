/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */
import { ref } from 'vue'

/**
 * 受控悬浮面板状态：visible + minimized。
 *
 * 列表/工具栏再次打开时调用 open()，会同时恢复最小化，避免“点击详情没反应”。
 */
export function useMinimizablePanel() {
  const visible = ref(false)
  const minimized = ref(false)

  /** 打开并恢复面板。 */
  function open(): void {
    visible.value = true
    minimized.value = false
  }

  /** 关闭并清理最小化状态。 */
  function close(): void {
    visible.value = false
    minimized.value = false
  }

  /** 接收 FloatingPanel 的最小化状态。 */
  function onMinimized(value: boolean): void {
    minimized.value = value
  }

  /** 从紧凑条恢复。 */
  function restore(): void {
    minimized.value = false
  }

  return { visible, minimized, open, close, onMinimized, restore }
}
