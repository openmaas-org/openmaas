<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * QuotaOverview 配额概览：用量/上限/占比（含智伴调用与成本）。
 */
import { computed } from 'vue'
import { StatCard } from '@/components/common'
import type { AdminQuota, AdminUsage } from '@/api/admin'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ quota: AdminQuota | null; usage: AdminUsage | null }>()

interface Card {
  label: string
  value: string
  progress: number
  over: boolean
}

const assistantCalls = computed(() => props.usage?.totals?.['assistant.calls'] ?? 0)
const assistantCostYuan = computed(() =>
  (props.usage?.records ?? [])
    .filter((r) => r.metric.startsWith('assistant.'))
    .reduce((s, r) => s + Number(r.costYuan ?? 0), 0)
)

const cards = computed<Card[]>(() => {
  const q = props.quota
  if (!q) return []
  const pair = (used: number | string, limit: number, percent: number): Omit<Card, 'label'> => ({
    value: `${used} / ${limit}`,
    progress: percent,
    over: percent > 100
  })
  return [
    { label: tt('quota.metric.cost', '本月成本(元)'), ...pair(Number(q.usage.costYuan).toFixed(2), q.quota.monthlyCostYuan, q.percent.cost) },
    { label: tt('quota.metric.tokens', 'Token'), ...pair(q.usage.tokens, q.quota.monthlyTokens, q.percent.tokens) },
    { label: tt('quota.metric.gpuHours', 'GPU 小时'), ...pair(q.usage.gpuHours, q.quota.monthlyGpuHours, q.percent.gpuHours) },
    { label: tt('quota.metric.assistantCalls', '智伴调用'), value: `${assistantCalls.value}`, progress: 0, over: false },
    { label: tt('quota.metric.assistantCost', '智伴成本(元)'), value: assistantCostYuan.value.toFixed(2), progress: 0, over: false }
  ]
})
</script>

<template>
  <div class="stat-row">
    <StatCard
      v-for="c in cards"
      :key="c.label"
      :label="c.label"
      :value="c.value"
      :progress="c.progress > 0 ? c.progress : null"
      :over="c.over"
    />
  </div>
</template>

<style scoped>
.stat-row { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: var(--space-3); margin-bottom: var(--space-4); }
</style>
