<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 扫描事件时间线（基座/数据集共用）。
 *
 * 每行：时间（毫秒）/ 事件 / from→to / 触发目标 / 触发原因 / 操作者。
 * 触发原因：progress 行 = 阶段 + 进度（使连续 running→running 可区分）；其余 = detail。
 */
import { useLocale } from '@/composables/useLocale'
import { scanTaskTone, type Tone } from '@/utils/assetStatus'
import { tt } from '@/utils/i18nText'
import type { ScanEvent } from '@/types/ui'

const props = defineProps<{ events: ScanEvent[] }>()

const { formatDate } = useLocale()

function eventLabel(e: ScanEvent): string {
  return tt(`scan.event.${e.event}`, e.event)
}
function statusLabel(w?: string | null): string {
  return w ? tt(`scan.taskStatus.${w}`, w) : ''
}
function phaseLabel(p?: string | null): string {
  return p ? tt(`scan.phase.${p}`, p) : ''
}
function targetOf(e: ScanEvent): string {
  return String(e.variant || e.group_key || '')
}
function reasonOf(e: ScanEvent): string {
  if (e.phase) return [phaseLabel(e.phase), e.detail].filter(Boolean).join(' · ')
  return e.detail ? String(e.detail) : ''
}
function toneOf(e: ScanEvent): Tone {
  if (e.to_wire) return scanTaskTone(String(e.to_wire))
  if (e.event === 'fail') return 'danger'
  if (e.event === 'cancel') return 'neutral'
  return 'primary'
}
function timeOf(e: ScanEvent): string {
  return formatDate(String(e.created_at || ''), { withMillis: true })
}
</script>

<template>
  <ol v-if="props.events.length" class="scan-timeline">
    <li v-for="(e, i) in props.events" :key="i" class="scan-timeline__row" :class="`tone-${toneOf(e)}`">
      <span class="scan-timeline__dot" aria-hidden="true" />
      <time class="scan-timeline__time" :datetime="String(e.created_at || '')">{{ timeOf(e) }}</time>
      <span class="scan-timeline__event">{{ eventLabel(e) }}</span>
      <span class="scan-timeline__flow">
        <span class="scan-timeline__status">{{ statusLabel(e.from_wire) || '-' }}</span>
        <span class="scan-timeline__arrow" aria-hidden="true">→</span>
        <span class="scan-timeline__status">{{ statusLabel(e.to_wire) || '-' }}</span>
      </span>
      <code v-if="targetOf(e)" class="scan-timeline__target" :title="targetOf(e)">{{ targetOf(e) }}</code>
      <span v-if="reasonOf(e)" class="scan-timeline__reason">{{ reasonOf(e) }}</span>
      <span v-if="e.operator" class="scan-timeline__operator">{{ e.operator }}</span>
    </li>
  </ol>
  <p v-else class="scan-timeline__empty">{{ tt('scan.noEvents', '暂无事件') }}</p>
</template>

<style scoped>
.scan-timeline { margin: 0; padding: 0; list-style: none; }
.scan-timeline__row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-1) 0;
  font-size: var(--fs-small);
  color: var(--text-secondary);
  border-top: 1px solid var(--border-subtle, var(--border));
}
.scan-timeline__row:first-child { border-top: none; }
.scan-timeline__dot { width: 8px; height: 8px; border-radius: 50%; flex: none; background: var(--text-tertiary); }
.tone-success .scan-timeline__dot { background: var(--color-success); }
.tone-warning .scan-timeline__dot { background: var(--color-warning); }
.tone-danger .scan-timeline__dot { background: var(--color-danger); }
.tone-primary .scan-timeline__dot { background: var(--color-primary); }
.scan-timeline__time {
  font-variant-numeric: tabular-nums;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--text-secondary);
  white-space: nowrap;
}
.scan-timeline__event { font-weight: 600; color: var(--text-primary); }
.scan-timeline__flow { display: inline-flex; align-items: center; gap: var(--space-1); color: var(--text-secondary); }
.scan-timeline__arrow { color: var(--text-tertiary); }
.scan-timeline__status { color: var(--text-secondary); }
.scan-timeline__target {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-mono);
  max-width: 220px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  padding: 0 var(--space-1);
  border-radius: var(--radius-sm);
  background: var(--bg-muted);
}
.scan-timeline__reason { color: var(--text-secondary); }
.scan-timeline__operator { margin-inline-start: auto; color: var(--text-tertiary); }
.scan-timeline__empty { margin: 0; color: var(--text-tertiary); font-size: var(--fs-small); }
</style>
