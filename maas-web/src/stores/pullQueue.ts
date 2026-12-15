/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { defineStore } from 'pinia'
import { ref } from 'vue'

/**
 * 拉取队列全局状态：弹窗提升到 MainLayout 挂载，跨路由保持打开（如跳转镜像详情后仍显示）。
 */
export const usePullQueueStore = defineStore('pullQueue', () => {
  const visible = ref(false)
  /** 是否最小化（跳转详情时自动最小化，避免遮挡主页面）。 */
  const minimized = ref(false)
  function open(): void {
    visible.value = true
    minimized.value = false
  }
  function close(): void {
    visible.value = false
  }
  /** 最小化为悬浮 dock。 */
  function minimize(): void {
    minimized.value = true
  }
  /** 从 dock 还原。 */
  function restore(): void {
    visible.value = true
    minimized.value = false
  }
  return { visible, minimized, open, close, minimize, restore }
})
