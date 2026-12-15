<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * ProgressBar 进度条 —— 对照规划文档 §2.4/§2.5（进度可视化）
 *
 * 颜色随任务状态变化（running=主色/蓝、succeeded=绿、failed=红、其余灰）。
 */
import { computed } from 'vue'
import type { PullTaskStatus } from '@/api/types'

const props = withDefaults(
  defineProps<{
    value: number
    status?: PullTaskStatus | 'default'
    showLabel?: boolean
    height?: number
  }>(),
  { status: 'default', showLabel: true, height: 8 }
)

const percent = computed(() => Math.max(0, Math.min(100, Math.round(props.value || 0))))

const color = computed(() => {
  switch (props.status) {
    case 'running':
      return 'var(--color-primary)'
    case 'succeeded':
      return 'var(--color-success)'
    case 'failed':
      return 'var(--color-danger)'
    case 'paused':
      return 'var(--color-warning)'
    default:
      return 'var(--color-neutral)'
  }
})
</script>

<template>
  <div class="progress">
    <div class="progress__track" :style="{ height: height + 'px' }">
      <div class="progress__fill" :style="{ width: percent + '%', background: color }" />
    </div>
    <span v-if="showLabel" class="progress__label">{{ percent }}%</span>
  </div>
</template>

<style scoped>
.progress {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
}
.progress__track {
  flex: 1;
  min-width: 60px;
  background: var(--bg-skeleton);
  border-radius: var(--radius-full);
  overflow: hidden;
}
.progress__fill {
  height: 100%;
  border-radius: var(--radius-full);
  transition: width var(--transition-normal);
}
.progress__label {
  flex: none;
  min-width: 34px;
  text-align: end;
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
</style>
