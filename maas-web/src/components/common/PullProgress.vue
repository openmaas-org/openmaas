<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * PullProgress 拉取进度（进度条 + 完成量/总量 · 速率 · 剩余 · 文件数 · 重试）。
 *
 * 纯展示；速率/剩余由父组件经 useProgressRate 计算后传入。
 */
import { ProgressBar } from '@/components/common'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'

withDefaults(defineProps<{
  progress: number
  status: string
  downloadedBytes?: number
  totalBytes?: number
  reusedBytes?: number
  completedFiles?: number
  totalFiles?: number
  retryCount?: number
  rate?: number | null
  eta?: number | null
  /** 紧凑模式（列表） */
  compact?: boolean
}>(), { compact: false })

const { formatBytes, formatRate, formatDuration } = useLocale()
</script>

<template>
  <div class="pull-progress" :class="{ 'is-compact': compact }">
    <ProgressBar :value="progress" :status="status as any" :height="compact ? 3 : 8" :show-label="!compact" />
    <span v-if="totalBytes" class="pull-progress__meta muted">
      {{ formatBytes(downloadedBytes) }} / {{ formatBytes(totalBytes) }}
      <template v-if="totalFiles"> · {{ completedFiles ?? 0 }}/{{ totalFiles }} {{ tt('pullTask.filesUnit', '文件') }}</template>
      <template v-if="reusedBytes"> · {{ tt('pullTask.reused', '含已存在 {size}', { size: formatBytes(reusedBytes) }) }}</template>
      <template v-if="rate"> · {{ formatRate(rate) }}</template>
      <template v-if="eta != null"> · {{ tt('pullTask.eta', '剩余') }} {{ formatDuration(eta) }}</template>
      <template v-if="retryCount"> · {{ tt('pullTask.retriedTimes', '已重试 {n} 次', { n: retryCount }) }}</template>
    </span>
    <span v-else-if="retryCount" class="pull-progress__meta muted">
      {{ tt('pullTask.retriedTimes', '已重试 {n} 次', { n: retryCount }) }}
    </span>
  </div>
</template>

<style scoped>
.pull-progress { display: flex; flex-direction: column; gap: 2px; }
.pull-progress__meta { font-size: 11px; white-space: normal; overflow-wrap: anywhere; }
.pull-progress.is-compact { max-width: 300px; margin-inline: auto; }
.pull-progress.is-compact .pull-progress__meta { font-size: 11px; text-align: start; }
</style>
