<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 数据集收尾扫描面板：触发/状态/统计/许可/split/事件/确认。 */
import { computed, onMounted, ref } from 'vue'
import { EmptyState, FilePreviewDialog, ProgressBar, ScanTimeline, SkeletonBlock, StatusHint, StatusTag } from '@/components/common'
import { useLocale } from '@/composables/useLocale'
import { useToast } from '@/composables/useToast'
import { useEventStream } from '@/composables/useEventStream'
import {
  ackDatasetScan, cancelDatasetScanTask, getDatasetScanSummary, triggerDatasetScan,
  type DatasetScanSummary
} from '@/api/datasets'
import { datasetFileLoader, datasetFileUrlLoader } from '@/api/filePreview'
import type { ScanEvent } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { readableRuntimeError } from '@/utils/runtimeError'

const props = defineProps<{ datasetId: string }>()
const emit = defineEmits<{ (e: 'open-detail'): void }>()
const toast = useToast()
const { formatBytes, formatDate } = useLocale()
const data = ref<DatasetScanSummary | null>(null)
const loading = ref(false)
const busy = ref(false)

/** 分析报告预览（签名 MinIO 直链；对象名由 reportUri 派生）。 */
const reportVisible = ref(false)
const reportLoader = computed(() => datasetFileLoader(props.datasetId))
const reportUrlLoader = computed(() => datasetFileUrlLoader(props.datasetId))
const reportFiles = computed(() => {
  const name = data.value?.scan.reportPath
    || (data.value?.scan.reportUri || '').split('/').filter(Boolean).pop()
    || '_scan_report.json'
  return [{ name }]
})

function parse(text?: string | null): Record<string, unknown> | null {
  if (!text) return null
  try { return JSON.parse(text) as Record<string, unknown> } catch { return null }
}
const stats = computed(() => parse(data.value?.scan.stats))
const license = computed(() => parse(data.value?.scan.license))
const provenance = computed(() => parse(data.value?.scan.provenance ?? null))
const report = computed(() => (data.value?.report as Record<string, unknown> | null) ?? null)
const dedup = computed(() => (report.value?.dedup as Record<string, unknown> | undefined) ?? null)
const groupAgg = computed(() => {
  const groups = Array.isArray(report.value?.groups)
    ? (report.value!.groups as Array<Record<string, unknown>>) : []
  let missing = 0
  let empty = 0
  let media = 0
  for (const g of groups) {
    const v = g.validation as Record<string, unknown> | undefined
    if (v) { missing += Number(v.missing || 0); empty += Number(v.empty || 0) }
    const bf = (g.media as Record<string, unknown> | undefined)?.byFormat as Record<string, number> | undefined
    if (bf) media += Object.values(bf).reduce((a, b) => a + b, 0)
  }
  return { missing, empty, media }
})
const running = computed(() => ['pending', 'running'].includes(String(data.value?.scanTask?.status || '')))

/** 扫描阶段（dataset_scan_stage）。 */
const stages = computed<Array<Record<string, unknown>>>(() => data.value?.stages ?? [])
/** 报告分组明细。 */
const groups = computed<Array<Record<string, unknown>>>(() =>
  Array.isArray(report.value?.groups) ? (report.value!.groups as Array<Record<string, unknown>>) : [])
/** 报告校验项。 */
const checks = computed<Array<Record<string, unknown>>>(() =>
  Array.isArray(report.value?.checks) ? (report.value!.checks as Array<Record<string, unknown>>) : [])
/** 分组表格行（语义化字段）。 */
const groupRows = computed(() => groups.value.map((g) => {
  const st = (g.stats as Record<string, unknown> | undefined) ?? {}
  const va = (g.validation as Record<string, unknown> | undefined) ?? {}
  const files = g.files
  return {
    groupKey: String(g.groupKey ?? g.name ?? '-'),
    kind: String(g.kind ?? '-'),
    status: String(g.status ?? '-'),
    files: Array.isArray(files) ? files.length : Number(files ?? 0),
    rows: Number(st.rows ?? 0),
    bytes: Number(st.bytes ?? 0),
    duplicates: Number(st.duplicates ?? 0),
    missing: Number(va.missing ?? 0),
    empty: Number(va.empty ?? 0)
  }
}))
/** 媒体格式聚合。 */
const mediaByFormat = computed<Array<{ format: string; count: number }>>(() => {
  const acc: Record<string, number> = {}
  for (const g of groups.value) {
    const bf = (g.media as Record<string, unknown> | undefined)?.byFormat as Record<string, number> | undefined
    if (bf) for (const [k, v] of Object.entries(bf)) acc[k] = (acc[k] || 0) + Number(v || 0)
  }
  return Object.entries(acc).map(([format, count]) => ({ format, count })).sort((a, b) => b.count - a.count)
})

// SSE 实时：任务进度/终态刷新（topic dataset-asset-scan）
useEventStream(['dataset-asset-scan'], (e) => {
  const d = e.data as Record<string, unknown>
  if (String(d.datasetId) !== props.datasetId) return
  if (data.value?.scanTask && String(d.id) === data.value.scanTask.id) {
    if (typeof d.status === 'string') data.value.scanTask.status = d.status
    if (typeof d.progress === 'number') data.value.scanTask.progress = d.progress
  }
  if (['succeeded', 'failed', 'cancelled'].includes(String(d.status))) void load()
})

async function load(): Promise<void> {
  loading.value = true
  try { data.value = await getDatasetScanSummary(props.datasetId) } catch { data.value = null } finally { loading.value = false }
}
async function act(kind: 'scan' | 'cancel' | 'ack'): Promise<void> {
  busy.value = true
  try {
    if (kind === 'scan') { await triggerDatasetScan(props.datasetId); toast.success(tt('datasetScan.started', '已开始分析')) }
    else if (kind === 'cancel' && data.value?.scanTask) { await cancelDatasetScanTask(data.value.scanTask.id); toast.success(tt('pullTask.cancelled', '任务已取消')) }
    else if (kind === 'ack') { await ackDatasetScan(props.datasetId, tt('datasetScan.ackNote', '数据集详情页放行')); toast.success(tt('baseModel.asset.ackDone', '已放行')) }
    await load()
  } catch (e) { toast.error((e as Error).message) } finally { busy.value = false }
}
onMounted(load)
</script>

<template>
  <section class="panel">
    <div class="scan-head">
      <h3 class="panel__title">{{ tt('datasetScan.title', '扫描分析') }}</h3>
      <div class="scan-actions">
        <button class="link" type="button" :disabled="busy" @click="act('scan')">{{ data?.scanTask ? tt('scan.reanalyze', '重新分析') : tt('scan.start', '开始分析') }}</button>
        <button v-if="data?.scanTask" class="link" type="button" @click="emit('open-detail')">{{ tt('datasetScan.openDetail', '扫描详情') }}</button>
        <button v-if="data?.scanTask && ['pending', 'running'].includes(String(data.scanTask.status))" class="link link--danger" type="button" :disabled="busy" @click="act('cancel')">{{ tt('baseModel.cancel', '取消') }}</button>
        <button v-if="data?.scan.status === 'warn'" class="link" type="button" :disabled="busy" @click="act('ack')">{{ tt('baseModel.asset.ack', '放行') }}</button>
        <button v-if="data?.scan.reportUri" class="link scan-actions__end" type="button" @click="reportVisible = true">{{ tt('datasetScan.report', '分析报告') }}</button>
      </div>
    </div>

    <SkeletonBlock v-if="loading" :lines="4" />
    <EmptyState v-else-if="!data?.scanTask && !data?.scan.status" :title="tt('datasetScan.noTask', '暂无收尾扫描任务')" />
    <template v-else>
      <div class="scan-sum">
        <StatusTag v-if="data?.scanTask" :status="String(data.scanTask.status || 'pending')" type="asset-scan" />
        <span v-if="data?.scan.status" class="muted">{{ tt('datasetScan.result', '结论') }}: <b>{{ data.scan.status }}</b> / {{ data.scan.disposition || '-' }}</span>
        <span v-if="data?.scanTask?.errorMessage" class="danger">{{ readableRuntimeError(data.scanTask.errorMessage) }}</span>
        <span v-if="data?.scan.scannedAt" class="muted">{{ formatDate(data.scan.scannedAt) }}</span>
      </div>
      <ProgressBar v-if="running" :value="Number(data?.scanTask?.progress || 0)" :show-label="true" />
      <div v-if="stats" class="scan-metrics">
        <span>{{ tt('datasetScan.rows', '样本数') }}: <b>{{ stats.totalRows ?? '-' }}</b></span>
        <span>{{ tt('datasetScan.groups', '分组') }}: <b>{{ stats.groups ?? '-' }}</b></span>
        <span>{{ tt('baseModel.size', '大小') }}: <b>{{ formatBytes(Number(stats.totalBytes || 0)) }}</b></span>
        <span v-if="dedup">去重: <b>{{ dedup.unique ?? '-' }}</b>/{{ dedup.examined ?? '-' }}</span>
        <span v-if="groupAgg.missing || groupAgg.empty">缺字段: <b>{{ groupAgg.missing }}</b> · 空值: <b>{{ groupAgg.empty }}</b></span>
        <span v-if="groupAgg.media">{{ tt('datasetScan.media', '媒体') }}: <b>{{ groupAgg.media }}</b></span>
        <span v-if="license?.matchType">{{ tt('datasetScan.license', '许可') }}: <b>{{ license.matchType }}</b> ({{ license.status }})</span>
        <span v-if="provenance?.repoId">{{ tt('datasetScan.provenance', '溯源') }}: <b>{{ provenance.repoId }}</b>@{{ provenance.revision }}</span>
      </div>
      <StatusHint v-if="data?.scan.status === 'warn' && !data?.scan.ackedAt" plain tone="warning" :message="tt('datasetScan.warnHint', '存在告警项，请确认后放行')" />
      <ScanTimeline v-if="data?.events?.length" :events="(data.events as unknown as ScanEvent[])" />

      <details v-if="stages.length" class="report" open>
        <summary>{{ tt('datasetScan.stages', '扫描阶段') }}</summary>
        <table class="report__table">
          <thead>
            <tr>
              <th>{{ tt('scan.stages', '阶段') }}</th>
              <th>{{ tt('datasetScan.group', '分组') }}</th>
              <th>{{ tt('scan.detail', '详情') }}</th>
              <th class="num">ms</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(s, i) in stages" :key="i">
              <td>{{ tt(`scan.phase.${s.phase}`, String(s.phase ?? '-')) }}</td>
              <td class="mono">{{ s.group_key || '-' }}</td>
              <td>{{ s.detail || '-' }}</td>
              <td class="num">{{ s.duration_ms ?? '-' }}</td>
            </tr>
          </tbody>
        </table>
      </details>

      <details v-if="groupRows.length" class="report" open>
        <summary>{{ tt('datasetScan.groups', '分组') }} ({{ groupRows.length }})</summary>
        <table class="report__table">
          <thead>
            <tr>
              <th>{{ tt('datasetScan.group', '分组') }}</th>
              <th>{{ tt('scan.kind', '类型') }}</th>
              <th>{{ tt('common.status', '状态') }}</th>
              <th class="num">{{ tt('datasetScan.files', '文件') }}</th>
              <th class="num">{{ tt('datasetScan.rows', '样本数') }}</th>
              <th class="num">{{ tt('baseModel.size', '大小') }}</th>
              <th class="num">{{ tt('datasetScan.duplicates', '去重') }}</th>
              <th class="num">{{ tt('datasetScan.missingFields', '缺字段') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="g in groupRows" :key="g.groupKey">
              <td class="mono" :title="g.groupKey">{{ g.groupKey }}</td>
              <td>{{ g.kind }}</td>
              <td>{{ g.status }}</td>
              <td class="num">{{ g.files }}</td>
              <td class="num">{{ g.rows }}</td>
              <td class="num">{{ formatBytes(g.bytes) }}</td>
              <td class="num">{{ g.duplicates }}</td>
              <td class="num">{{ g.missing }} / {{ g.empty }}</td>
            </tr>
          </tbody>
        </table>
      </details>

      <details v-if="mediaByFormat.length" class="report">
        <summary>{{ tt('datasetScan.media', '媒体') }} ({{ mediaByFormat.length }})</summary>
        <table class="report__table report__table--narrow">
          <thead>
            <tr><th>{{ tt('datasetScan.format', '格式') }}</th><th class="num">{{ tt('datasetScan.count', '数量') }}</th></tr>
          </thead>
          <tbody>
            <tr v-for="m in mediaByFormat" :key="m.format">
              <td class="mono">{{ m.format }}</td>
              <td class="num">{{ m.count }}</td>
            </tr>
          </tbody>
        </table>
      </details>

      <details v-if="checks.length" class="report">
        <summary>{{ tt('scan.checks', '完整性校验') }} ({{ checks.length }})</summary>
        <table class="report__table">
          <thead>
            <tr>
              <th>{{ tt('scan.kind', '类型') }}</th>
              <th>{{ tt('scan.result', '结果') }}</th>
              <th>{{ tt('scan.detail', '详情') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(c, i) in checks" :key="i">
              <td class="mono">{{ c.kind || c.name || '-' }}</td>
              <td>{{ c.status || c.result || '-' }}</td>
              <td>{{ c.detail || c.message || '-' }}</td>
            </tr>
          </tbody>
        </table>
      </details>

    </template>

    <FilePreviewDialog
      v-model:visible="reportVisible"
      :files="reportFiles"
      :loader="reportLoader"
      :url-loader="reportUrlLoader"
      :start-index="0"
    />
  </section>
</template>

<style scoped>
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); margin-bottom: var(--space-4); }
.panel__title { margin: 0; font-size: var(--fs-h3); color: var(--text-primary); }
.scan-head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-3); }
.scan-actions { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); }
.scan-actions__end { margin-inline-start: auto; }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; }
.link--danger { color: var(--color-danger); }
.muted { color: var(--text-tertiary); }
.danger { color: var(--color-danger); }
.scan-sum { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); margin-bottom: var(--space-2); font-size: var(--fs-small); }
.scan-metrics { display: flex; flex-wrap: wrap; gap: var(--space-3); margin-bottom: var(--space-2); font-size: var(--fs-small); }
.report { margin-top: var(--space-2); font-size: var(--fs-small); }
.report > summary { cursor: pointer; color: var(--text-primary); font-weight: 600; padding: var(--space-1) 0; }
.report__table { width: 100%; border-collapse: collapse; margin: var(--space-2) 0; }
.report__table--narrow { max-width: 360px; }
.report__table th, .report__table td { text-align: start; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border-subtle, var(--border)); }
.report__table th { color: var(--text-secondary); font-weight: 500; }
.report__table td.num, .report__table th.num { font-variant-numeric: tabular-nums; text-align: end; }
.report__table .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
</style>
