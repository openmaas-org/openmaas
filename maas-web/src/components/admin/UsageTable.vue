<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * UsageTable 用量明细：合计行置顶、指标名 i18n、成本转元。
 */
import { computed } from 'vue'
import { DataTable } from '@/components/common'
import type { AdminUsageRow } from '@/api/admin'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ rows: AdminUsageRow[] }>()

const METRIC_KEY: Record<string, string> = {
  'assistant.calls': 'quota.metric.assistant_calls',
  'assistant.tokens': 'quota.metric.assistant_tokens',
  'training.seconds': 'quota.metric.training_seconds',
  'gpu.seconds': 'quota.metric.gpu_seconds'
}

const columns: ColumnDef<AdminUsageRow>[] = [
  { key: 'usageDate', label: tt('quota.metric.date', '日期'), width: 140 },
  {
    key: 'metric',
    label: tt('quota.metric.name', '指标'),
    minWidth: 180,
    formatter: (v) => tt(METRIC_KEY[String(v)] ?? '', String(v))
  },
  { key: 'quantity', label: tt('quota.usage', '用量'), width: 160, align: 'right' },
  {
    key: 'costYuan',
    label: tt('quota.metric.cost', '成本(元)'),
    width: 140,
    align: 'right',
    formatter: (v) => Number(v).toFixed(2)
  }
]

function metricLabel(metric: string): string {
  return tt(METRIC_KEY[metric] ?? metric, metric)
}

const totalRow = computed<AdminUsageRow>(() => ({
  usageDate: '',
  metric: '',
  quantity: props.rows.reduce((s, r) => s + Number(r.quantity), 0),
  costYuan: props.rows.reduce((s, r) => s + Number(r.costYuan), 0)
}))

const displayRows = computed(() => [totalRow.value, ...props.rows])
</script>

<template>
  <div class="panel">
    <h4 class="panel__title">{{ tt('quota.detail', '用量明细') }}</h4>
    <DataTable :columns="columns" :rows="displayRows" :empty-title="tt('quota.detail', '用量明细')">
      <template #cell-metric="{ value }">
        <strong v-if="!value">{{ tt('quota.totalRow', '合计') }}</strong>
        <span v-else>{{ metricLabel(String(value)) }}</span>
      </template>
    </DataTable>
  </div>
</template>

<style scoped>
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h3); }
</style>
