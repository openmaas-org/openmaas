<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AlertList 配额告警：按 (period,type) 分组、阈值徽标、单条/全部确认。
 */
import { computed } from 'vue'
import type { AdminAlert } from '@/api/admin'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ alerts: AdminAlert[] }>()
const emit = defineEmits<{ (e: 'ack', ids: string[]): void; (e: 'ack-all'): void }>()

interface Group {
  key: string
  type: string
  period: string
  thresholds: number[]
  actual: number
  message: string
  ids: string[]
}

const groups = computed<Group[]>(() => {
  const map = new Map<string, Group>()
  for (const a of props.alerts) {
    const key = `${a.period}:${a.type}`
    const g = map.get(key) ?? {
      key, type: a.type, period: a.period, thresholds: [], actual: 0, message: a.message ?? a.type, ids: []
    }
    g.thresholds.push(a.threshold)
    g.actual = Math.max(g.actual, a.actual)
    g.ids.push(a.id)
    map.set(key, g)
  }
  return [...map.values()].map((g) => ({
    ...g,
    thresholds: [...new Set(g.thresholds)].sort((x, y) => x - y),
    actual: Math.round(g.actual * 10) / 10
  }))
})
</script>

<template>
  <div class="panel">
    <div class="panel__head">
      <h4 class="panel__title">{{ tt('alert.title', '配额告警') }}</h4>
      <button v-if="groups.length > 1" class="btn btn--sm" type="button" @click="emit('ack-all')">
        {{ tt('alert.ackAll', '全部确认') }}
      </button>
    </div>
    <p v-if="groups.length === 0" class="muted">{{ tt('alert.none', '暂无告警') }}</p>
    <div v-for="g in groups" :key="g.key" class="alert">
      <span class="alert__type">{{ tt(`quota.metric.${g.type}`, g.type) }}</span>
      <span class="alert__badges">
        <span v-for="t in g.thresholds" :key="t" class="badge">{{ t }}%</span>
      </span>
      <span class="alert__msg">{{ tt('alert.actual', '实际') }} {{ g.actual }}%</span>
      <button class="link" type="button" @click="emit('ack', g.ids)">{{ tt('alert.ack', '确认') }}</button>
    </div>
  </div>
</template>

<style scoped>
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); margin-bottom: var(--space-4); }
.panel__head { display: flex; align-items: center; justify-content: space-between; margin-bottom: var(--space-3); }
.panel__title { margin: 0; font-size: var(--fs-h3); }
.alert { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-1) 0; font-size: var(--fs-small); }
.alert__type { color: var(--text-primary); font-weight: var(--fw-medium); }
.alert__badges { display: inline-flex; gap: 4px; }
.badge { padding: 0 6px; border-radius: 999px; border: 1px solid var(--border); font-size: var(--fs-caption); color: var(--text-secondary); }
.alert__msg { flex: 1; color: var(--color-danger); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; }
.muted { color: var(--text-tertiary); font-size: var(--fs-small); }
.btn { height: 28px; padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; font-size: var(--fs-caption); }
</style>
