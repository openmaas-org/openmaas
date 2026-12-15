<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 数据集扫描详情对话框（多页）。
 *
 * Tabs：概览（阶段）/ 分组 / 媒体 / 校验 / 事件 / 报告(JSON)。
 * 数据来自 asset-scan-summary（report/stages/events）。
 */
import { computed, ref, watch } from 'vue'
import { DetailTabs, EmptyState, JsonTable, Modal, ScanTimeline, type DetailTab } from '@/components/common'
import { getDatasetScanSummary, type DatasetScanSummary } from '@/api/datasets'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'
import type { ScanEvent } from '@/types/ui'

const props = defineProps<{ datasetId: string; visible: boolean }>()
const emit = defineEmits<{ (e: 'update:visible', value: boolean): void }>()

const visible = computed({ get: () => props.visible, set: (v) => emit('update:visible', v) })
const { formatDate } = useLocale()
const tab = ref('overview')
const loading = ref(false)
const data = ref<DatasetScanSummary | null>(null)

watch(() => props.visible, (v) => {
  if (v) {
    tab.value = 'overview'
    void load()
  }
})

async function load(): Promise<void> {
  loading.value = true
  try {
    data.value = await getDatasetScanSummary(props.datasetId)
  } catch {
    data.value = null
  } finally {
    loading.value = false
  }
}

const report = computed(() => (data.value?.report as Record<string, unknown> | null) ?? null)
const scan = computed(() => data.value?.scan)
const stages = computed<Array<Record<string, unknown>>>(() => data.value?.stages ?? [])
const groups = computed<Array<Record<string, unknown>>>(() =>
  Array.isArray(report.value?.groups) ? (report.value!.groups as Array<Record<string, unknown>>) : [])
const checks = computed<Array<Record<string, unknown>>>(() =>
  Array.isArray(report.value?.checks) ? (report.value!.checks as Array<Record<string, unknown>>) : [])
const events = computed(() => (data.value?.events ?? []) as unknown as ScanEvent[])
const mediaByFormat = computed<Array<{ format: string; count: number }>>(() => {
  const acc: Record<string, number> = {}
  for (const g of groups.value) {
    const bf = (g.media as Record<string, unknown> | undefined)?.byFormat as Record<string, number> | undefined
    if (bf) for (const [k, v] of Object.entries(bf)) acc[k] = (acc[k] || 0) + Number(v || 0)
  }
  return Object.entries(acc).map(([format, count]) => ({ format, count })).sort((a, b) => b.count - a.count)
})

const tabs = computed<DetailTab[]>(() => [
  { key: 'overview', label: tt('datasetScan.tab.stages', '阶段') },
  { key: 'groups', label: tt('datasetScan.groups', '分组'), badge: groups.value.length },
  { key: 'media', label: tt('datasetScan.media', '媒体'), badge: mediaByFormat.value.length },
  { key: 'checks', label: tt('scan.checks', '完整性校验'), badge: checks.value.length },
  { key: 'events', label: tt('scan.event.progress', '事件'), badge: events.value.length },
  { key: 'report', label: tt('baseModel.asset.report', '报告') }
])
</script>

<template>
  <Modal v-model:visible="visible" :title="tt('datasetScan.detailTitle', '扫描详情')" size="lg">
    <div v-if="loading" class="muted">{{ tt('common.loading', '加载中...') }}</div>
    <EmptyState v-else-if="!data || !data.scanTask" :title="tt('datasetScan.noTask', '暂无收尾扫描任务')" />
    <div v-else class="dscan">
      <div class="dscan__sum">
        <span class="mono">{{ scan?.status || '-' }} / {{ scan?.disposition || '-' }}</span>
        <span v-if="data.scanTask">· {{ tt('scan.task', '扫描任务') }} {{ data.scanTask.status }} {{ data.scanTask.progress }}%</span>
        <span v-if="scan?.scannedAt">· {{ formatDate(scan.scannedAt) }}</span>
      </div>
      <DetailTabs v-model="tab" :tabs="tabs" />

      <section v-if="tab === 'overview'" class="dscan__sec">
        <table v-if="stages.length" class="tbl">
          <thead><tr><th>{{ tt('scan.stages', '阶段') }}</th><th>{{ tt('datasetScan.group', '分组') }}</th><th>{{ tt('scan.detail', '详情') }}</th><th>{{ tt('datasetScan.count', '数量') }}</th></tr></thead>
          <tbody>
            <tr v-for="(s, i) in stages" :key="i">
              <td>{{ tt(`scan.phase.${s.phase}`, String(s.phase ?? '-')) }}</td>
              <td class="mono">{{ s.group_key || '-' }}</td>
              <td>{{ s.detail || '-' }}</td>
              <td>{{ s.duration_ms != null ? s.duration_ms + ' ms' : '-' }}</td>
            </tr>
          </tbody>
        </table>
        <EmptyState v-else :title="tt('scan.noFindings', '无内容')" />
      </section>

      <section v-else-if="tab === 'groups'" class="dscan__sec">
        <table v-if="groups.length" class="tbl">
          <thead><tr><th>{{ tt('datasetScan.group', '分组') }}</th><th>{{ tt('scan.kind', '类型') }}</th><th>{{ tt('common.status', '状态') }}</th><th>{{ tt('datasetScan.files', '文件') }}</th><th>{{ tt('datasetScan.rows', '样本数') }}</th></tr></thead>
          <tbody>
            <tr v-for="(g, i) in groups" :key="i">
              <td class="mono">{{ g.groupKey || g.name || '-' }}</td>
              <td>{{ g.kind || '-' }}</td>
              <td>{{ g.status || '-' }}</td>
              <td>{{ Array.isArray(g.files) ? g.files.length : (g.files ?? '-') }}</td>
              <td>{{ (g.stats as Record<string, unknown> | undefined)?.rows ?? '-' }}</td>
            </tr>
          </tbody>
        </table>
        <EmptyState v-else :title="tt('scan.noFindings', '无内容')" />
      </section>

      <section v-else-if="tab === 'media'" class="dscan__sec">
        <table v-if="mediaByFormat.length" class="tbl tbl--narrow">
          <thead><tr><th>{{ tt('datasetScan.format', '格式') }}</th><th>{{ tt('datasetScan.count', '数量') }}</th></tr></thead>
          <tbody><tr v-for="m in mediaByFormat" :key="m.format"><td class="mono">{{ m.format }}</td><td>{{ m.count }}</td></tr></tbody>
        </table>
        <EmptyState v-else :title="tt('scan.noFindings', '无内容')" />
      </section>

      <section v-else-if="tab === 'checks'" class="dscan__sec">
        <table v-if="checks.length" class="tbl">
          <thead><tr><th>{{ tt('scan.kind', '类型') }}</th><th>{{ tt('scan.result', '结果') }}</th><th>{{ tt('scan.detail', '详情') }}</th></tr></thead>
          <tbody>
            <tr v-for="(c, i) in checks" :key="i">
              <td class="mono">{{ c.kind || c.name || '-' }}</td>
              <td>{{ c.status || c.result || '-' }}</td>
              <td>{{ c.detail || c.message || '-' }}</td>
            </tr>
          </tbody>
        </table>
        <EmptyState v-else :title="tt('scan.noFindings', '无内容')" />
      </section>

      <section v-else-if="tab === 'events'" class="dscan__sec">
        <ScanTimeline :events="events" />
      </section>

      <section v-else class="dscan__sec">
        <JsonTable v-if="report" :data="report" />
        <EmptyState v-else :title="tt('scan.noFindings', '无内容')" />
      </section>
    </div>
  </Modal>
</template>

<style scoped>
.dscan__sum { display: flex; flex-wrap: wrap; gap: var(--space-3); margin-bottom: var(--space-3); font-size: var(--fs-small); color: var(--text-secondary); }
.dscan__sec { margin-top: var(--space-3); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl--narrow { max-width: 360px; }
.tbl th, .tbl td { text-align: start; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border-subtle, var(--border)); }
.tbl th { color: var(--text-secondary); font-weight: 500; }
.tbl .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.muted { color: var(--text-tertiary); }
</style>
