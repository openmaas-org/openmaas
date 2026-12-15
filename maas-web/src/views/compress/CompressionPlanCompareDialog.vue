<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 方案对比 MVP：可比性护栏、表格展示与 CSV 导出。 */
import { computed, ref, watch } from 'vue'
import { PhDownloadSimple, PhX } from '@phosphor-icons/vue'
import { useToast } from '@/composables/useToast'
import { compareCompressionPlans, type CompressionPlanCompareResult } from '@/api/compressionPlan'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; planIds: string[] }>()
const emit = defineEmits<{ (e: 'close'): void }>()
const toast = useToast()
const loading = ref(false)
const result = ref<CompressionPlanCompareResult | null>(null)

const rows = computed(() => result.value?.plans || [])

watch(() => [props.visible, props.planIds.join(',')], async () => {
  if (!props.visible) return
  loading.value = true
  result.value = null
  try {
    result.value = await compareCompressionPlans(props.planIds)
  } catch (e) {
    toast.error((e as Error).message)
    emit('close')
  } finally {
    loading.value = false
  }
}, { immediate: true })

function durationText(ms?: number): string {
  if (ms == null) return '—'
  if (ms < 1000) return `${ms}ms`
  if (ms < 60_000) return `${(ms / 1000).toFixed(1)}s`
  return `${(ms / 60_000).toFixed(1)}min`
}

function sizeText(bytes?: number): string {
  if (bytes == null) return '—'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let value = bytes
  let unit = 0
  while (value >= 1024 && unit < units.length - 1) { value /= 1024; unit++ }
  return `${value.toFixed(unit ? 1 : 0)}${units[unit]}`
}

function metricsText(metrics?: Record<string, unknown>): string {
  return metrics && Object.keys(metrics).length ? JSON.stringify(metrics) : '—'
}

/** 浏览器打印到 PDF。 */
function printPdf(): void {
  window.print()
}

/** 导出对比 CSV；包含 comparisonKey 与不可比原因。 */
function exportCsv(): void {
  if (!result.value) return
  const header = ['comparisonKey', 'comparable', 'reasons', 'planId', 'name', 'status', 'reference',
    'durationMs', 'stepCount', 'gatePassed', 'artifactId', 'artifactSize', 'metrics']
  const escape = (value: unknown): string => `"${String(value ?? '').replace(/"/g, '""')}"`
  const lines = [header.join(',')]
  for (const plan of result.value.plans) {
    lines.push([
      result.value.comparisonKey, result.value.comparable, result.value.reasons.join(' | '),
      plan.id, plan.name, plan.status, plan.reference, plan.durationMs ?? '',
      plan.stepCount ?? '', plan.gatePassed ?? '', plan.artifactId ?? '',
      plan.artifactSize ?? '', metricsText(plan.metrics)
    ].map(escape).join(','))
  }
  const blob = new Blob([`\uFEFF${lines.join('\n')}`], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `compress-plan-compare-${Date.now()}.csv`
  a.click()
  URL.revokeObjectURL(url)
}
</script>

<template>
  <div v-if="visible" class="overlay" @mousedown.self="emit('close')">
    <section class="dialog" role="dialog" aria-modal="true">
      <header class="head">
        <div>
          <h3>{{ tt('compressCompare.title', '方案对比') }}</h3>
          <p class="hint">{{ tt('compressCompare.subtitle', '仅同源、同校准集、同量化/评测维度的计划可直接比较') }}</p>
        </div>
        <button class="close" type="button" :aria-label="tt('common.close', '关闭')" @click="emit('close')">
          <PhX :size="18" />
        </button>
      </header>

      <div v-if="loading" class="hint body">{{ tt('common.loading', '加载中...') }}</div>
      <template v-else-if="result">
        <div class="notice" :class="result.comparable ? 'is-ok' : 'is-warn'">
          <strong>{{ result.comparable ? tt('compressCompare.comparable', '可直接比较') : tt('compressCompare.notComparable', '不可直接比较') }}</strong>
          <span v-if="result.comparisonKey" class="mono">key: {{ result.comparisonKey.slice(0, 12) }}…</span>
          <span v-for="reason in result.reasons" :key="reason">{{ reason }}</span>
        </div>
        <div class="table-wrap">
          <table class="q-table">
            <thead><tr>
              <th>{{ tt('compressCompare.plan', '计划') }}</th>
              <th>{{ tt('common.status', '状态') }}</th>
              <th>{{ tt('compressCompare.duration', '耗时') }}</th>
              <th>{{ tt('compressCompare.gate', '门禁') }}</th>
              <th>{{ tt('compressCompare.artifact', '产物') }}</th>
              <th>{{ tt('compressCompare.metrics', '指标') }}</th>
            </tr></thead>
            <tbody>
              <tr v-for="plan in rows" :key="plan.id">
                <td><strong>{{ plan.name }}</strong><div class="hint mono">{{ plan.id }}</div></td>
                <td>{{ plan.status }}<span v-if="plan.reference" class="ref">{{ tt('compressCompare.reference', '参考') }}</span></td>
                <td>{{ durationText(plan.durationMs) }}</td>
                <td>{{ plan.gatePassed == null ? '—' : plan.gatePassed ? tt('compressCompare.pass', '通过') : tt('compressCompare.fail', '失败') }}</td>
                <td>{{ plan.artifactId || '—' }}<div class="hint">{{ sizeText(plan.artifactSize) }}</div></td>
                <td class="metrics">{{ metricsText(plan.metrics) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <footer class="foot">
          <button class="btn" type="button" @click="emit('close')">{{ tt('common.close', '关闭') }}</button>
          <button class="btn" type="button" @click="printPdf">{{ tt('compressCompare.print', '导出 PDF') }}</button>
          <button class="btn btn--primary" type="button" @click="exportCsv"><PhDownloadSimple :size="15" />{{ tt('compressCompare.export', '导出 CSV') }}</button>
        </footer>
      </template>
    </section>
  </div>
</template>

<style scoped>
.overlay { position: fixed; inset: 0; z-index: 90; display: grid; place-items: center; background: rgb(0 0 0 / 35%); }
.dialog { width: min(1100px, 96vw); max-height: 88vh; overflow: auto; padding: var(--space-5); border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); box-shadow: var(--shadow-lg); }
.head { display: flex; justify-content: space-between; gap: 12px; }
.head h3 { margin: 0; }
.close { border: 0; background: transparent; color: var(--text-secondary); cursor: pointer; }
.notice { display: flex; flex-direction: column; gap: 4px; margin: 12px 0; padding: 8px 10px; border-radius: var(--radius-md); font-size: var(--fs-small); }
.notice.is-ok { color: var(--color-success); background: var(--color-success-soft); }
.notice.is-warn { color: var(--color-warning); background: var(--color-warning-soft); }
.table-wrap { overflow-x: auto; }
.q-table { width: 100%; min-width: 760px; border-collapse: collapse; font-size: 13px; }
.q-table th, .q-table td { padding: 8px; border-bottom: 1px solid var(--border); text-align: left; vertical-align: top; }
.metrics { max-width: 320px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-family: ui-monospace, monospace; font-size: var(--fs-caption); }
.ref { margin-left: 6px; padding: 1px 5px; border-radius: var(--radius-sm); background: var(--bg-hover); color: var(--text-tertiary); font-size: var(--fs-caption); }
.foot { display: flex; justify-content: flex-end; gap: 8px; margin-top: 12px; }
.btn { display: inline-flex; align-items: center; gap: 4px; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
@media (max-width: 700px) { .dialog { padding: var(--space-3); } .head { align-items: flex-start; } }
@media print {
  .overlay { position: static; background: #fff; }
  .dialog { width: 100%; max-height: none; border: 0; box-shadow: none; }
  .close, .foot { display: none; }
}
</style>
