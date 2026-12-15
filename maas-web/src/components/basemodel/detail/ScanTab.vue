<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 扫描分析 Tab：任务状态/进度/汇总/失败列表/各变体阶段/事件/一键操作。 */
import { onMounted, ref, watch } from 'vue'
import {
  PhArrowCounterClockwise, PhArrowsClockwise, PhCaretRight, PhEye, PhPlay, PhX
} from '@phosphor-icons/vue'
import { EmptyState, ErrorState, JsonTable, Modal, PullProgress, ScanTimeline, SkeletonBlock, StatusChip, StatusHint, StatusTag } from '@/components/common'
import { useLocale } from '@/composables/useLocale'
import { scanTaskTone } from '@/utils/assetStatus'
import { tt } from '@/utils/i18nText'
import { readableRuntimeError } from '@/utils/runtimeError'
import type { ScanEvent } from '@/types/ui'
import { listAssetScanTasks, getScanTaskReport, type AssetScanTaskHistory } from '@/api/baseModels'
import { useBaseModelDetailContext } from './useBaseModelDetail'

const d = useBaseModelDetailContext()
const { formatDate } = useLocale()

/** 扫描历史（过程痕迹）：列出历史任务并可查看其聚合报告。 */
const history = ref<AssetScanTaskHistory[]>([])
const reportVisible = ref(false)
const reportLoading = ref(false)
const reportData = ref<Record<string, unknown> | null>(null)
async function loadHistory(): Promise<void> {
  const mid = d.model?.id
  if (!mid) return
  try { history.value = await listAssetScanTasks(mid, 20) } catch { history.value = [] }
}
async function openReport(t: AssetScanTaskHistory): Promise<void> {
  reportVisible.value = true
  reportLoading.value = true
  reportData.value = null
  try { reportData.value = await getScanTaskReport(t.id) } catch { reportData.value = null } finally { reportLoading.value = false }
}
onMounted(() => { void loadHistory() })
watch(() => d.scanTask?.status, () => { if (['succeeded', 'failed', 'cancelled'].includes(String(d.scanTask?.status))) void loadHistory() })
</script>

<template>
  <section class="panel scan-panel">
    <div class="scan-panel__head">
      <h3 class="panel__title">{{ tt('scan.task', '扫描任务') }}</h3>
      <div class="scan-panel__actions">
        <button v-if="!d.scanTask" class="link link--primary" type="button" :disabled="d.scanLoading" @click="d.startScan"><PhPlay :size="14" /> {{ tt('scan.start', '开始分析') }}</button>
        <button v-else class="link link--primary" type="button" :disabled="d.scanLoading" @click="d.askReanalyze"><PhArrowsClockwise :size="14" /> {{ tt('scan.reanalyze', '重新分析') }}</button>
        <button v-if="d.scanTask && d.scanTask.status === 'failed'" class="link link--muted" type="button" :disabled="d.scanLoading" @click="d.onReplayScan"><PhArrowCounterClockwise :size="14" /> {{ tt('scan.replay', '回填报告') }}</button>
        <button v-if="Object.keys(d.scanStageMap).length" class="link link--muted" type="button" @click="d.openScanByVariant(Object.keys(d.scanStageMap)[0])"><PhEye :size="14" /> {{ tt('baseModel.asset.scanDetail', '扫描详情') }}</button>
        <button v-if="d.scanTask && ['pending', 'running'].includes(String(d.scanTask.status))" class="link link--danger" type="button" :disabled="d.scanCancelling" @click="d.onCancelScan"><PhX :size="14" /> {{ tt('baseModel.cancel', '取消') }}</button>
      </div>
    </div>
    <SkeletonBlock v-if="d.scanLoading" :lines="5" />
    <ErrorState v-else-if="d.scanFailed" :message="tt('common.loadFailed', '数据加载失败')" @retry="d.loadScan" />
    <EmptyState v-else-if="!d.scanTask" :title="tt('scan.noTask', '暂无收尾扫描任务')" />
    <template v-else>
      <div class="scan-panel__sum" :class="`tone-${scanTaskTone(d.scanTask.status)}`">
        <StatusTag :status="d.scanTask.status || 'pending'" type="asset-scan" />
        <PullProgress compact :progress="d.scanTask.progress || 0" :status="d.scanTask.status || 'pending'" />
        <span v-if="d.scanTask.retryCount" class="muted">{{ tt('pullTask.retriedTimes', '已重试 {n} 次', { n: d.scanTask.retryCount }) }}</span>
        <span class="muted">{{ formatDate(d.scanTask.finishedAt || d.scanTask.startedAt) }}</span>
      </div>
      <div v-if="d.scanSummary" class="scan-summary">
        <StatusChip :label="`${tt('scan.summary.total', '共')} ${d.scanSummary.total ?? 0}`" tone="neutral" variant="plain" />
        <StatusChip v-if="d.scanSummary.ready" :label="`${tt('scan.summary.ready', '就绪')} ${d.scanSummary.ready}`" tone="success" />
        <StatusChip v-if="d.scanSummary.warn" :label="`${tt('scan.summary.warn', '待确认')} ${d.scanSummary.warn}`" tone="warning" />
        <StatusChip v-if="d.scanSummary.failed" :label="`${tt('scan.summary.failed', '失败')} ${d.scanSummary.failed}`" tone="danger" />
        <StatusChip v-if="d.scanSummary.quarantined" :label="`${tt('scan.summary.quarantined', '隔离')} ${d.scanSummary.quarantined}`" tone="accent" />
        <StatusChip v-if="d.scanSummary.blocked" :label="`${tt('scan.summary.blocked', '阻止')} ${d.scanSummary.blocked}`" tone="neutral" />
      </div>
      <ul v-if="d.scanFailedVariants.length" class="scan-failures">
        <li v-for="f in d.scanFailedVariants" :key="f.variant" class="scan-failures__item">
          <span class="mono">{{ f.variant }}</span>
          <span class="muted">{{ f.reason }}</span>
          <button class="link" type="button" @click="d.openScanByVariant(f.variant)">{{ tt('scan.viewDetail', '查看详情') }}</button>
        </li>
      </ul>
      <StatusHint
        v-if="d.scanTask.status === 'failed' && d.scanTask.errorMessage"
        plain
        tone="danger"
        :message="readableRuntimeError(d.scanTask.errorMessage)"
      />
      <div
        v-for="(stages, variant) in d.scanStageMap"
        :key="variant"
        class="scan-panel__stages scan-panel__stages--clickable"
        @click="d.openScanByVariant(variant)"
      >
        <span class="mono scan-panel__variant">{{ variant }}</span>
        <div class="stage-chips">
          <StatusChip
            v-for="s in stages"
            :key="s.key"
            :label="`${d.scanStageLabel(s.key)} · ${d.scanStatusLabel(s.status)}${s.durationMs != null ? ` · ${s.durationMs}ms` : ''}`"
            :tone="d.scanStageTone(s)"
            :title="d.scanReason(s.reasonCode) || s.detail || ''"
          />
        </div>
        <PhCaretRight :size="14" class="scan-panel__chevron" />
      </div>
      <ScanTimeline :events="(d.scanEvents as unknown as ScanEvent[])" />
      <details v-if="history.length" class="scan-history">
        <summary>{{ tt('scan.history', '扫描历史') }}（{{ history.length }}）</summary>
        <table class="scan-history__table">
          <thead>
            <tr>
              <th>{{ tt('pullTask.startedAt', '开始时间') }}</th>
              <th>{{ tt('common.status', '状态') }}</th>
              <th class="num">{{ tt('common.actions', '操作') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="h in history" :key="h.id">
              <td>{{ formatDate(h.startedAt || h.finishedAt) }}</td>
              <td><StatusTag :status="String(h.status || 'pending')" type="asset-scan" /></td>
              <td class="num">
                <button class="link" type="button" @click="openReport(h)">{{ tt('scan.viewReport', '查看报告') }}</button>
              </td>
            </tr>
          </tbody>
        </table>
      </details>
    </template>

    <Modal v-model:visible="reportVisible" :title="tt('scan.historyReport', '历史扫描报告')" size="lg">
      <div v-if="reportLoading" class="muted">{{ tt('common.loading', '加载中...') }}</div>
      <JsonTable v-else-if="reportData" :data="reportData" />
      <EmptyState v-else :title="tt('scan.noDetail', '暂无扫描详情')" />
    </Modal>
  </section>
</template>

<style scoped>
.scan-history { margin-top: var(--space-3); font-size: var(--fs-small); }
.scan-history > summary { cursor: pointer; color: var(--text-primary); font-weight: 600; }
.scan-history__table { width: 100%; border-collapse: collapse; margin-top: var(--space-2); }
.scan-history__table th, .scan-history__table td { text-align: start; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); }
.scan-history__table th.num, .scan-history__table td.num { text-align: end; }
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); margin-bottom: var(--space-4); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h3); color: var(--text-primary); }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); }
.muted { color: var(--text-tertiary); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; }
.link--danger { color: var(--color-danger); }
.scan-panel__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); flex-wrap: wrap; }
.scan-panel__actions { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-3); }
.scan-panel__actions .link { display: inline-flex; align-items: center; gap: 4px; }
.scan-panel__sum { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-3); margin-bottom: var(--space-3); padding: var(--space-2) var(--space-3); background: var(--bg-muted); border-radius: var(--radius-md); border-inline-start: 3px solid var(--color-neutral); }
.scan-panel__sum.tone-success { border-inline-start-color: var(--color-success); }
.scan-panel__sum.tone-warning { border-inline-start-color: var(--color-warning); }
.scan-panel__sum.tone-danger { border-inline-start-color: var(--color-danger); }
.scan-panel__sum.tone-primary { border-inline-start-color: var(--color-primary); }
.scan-summary { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-bottom: var(--space-3); }
.scan-failures { list-style: none; margin: 0 0 var(--space-3); padding: 0; display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); }
.scan-failures__item { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-1) var(--space-2); border-inline-start: 3px solid var(--color-danger); background: var(--color-danger-soft); border-radius: var(--radius-sm); }
.scan-failures__item .muted { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.scan-panel__stages { display: flex; align-items: center; gap: var(--space-3); margin-bottom: var(--space-2); }
.scan-panel__stages--clickable { cursor: pointer; border-radius: var(--radius-sm); padding-inline: var(--space-1); }
.scan-panel__stages--clickable:hover { background: var(--bg-hover); }
.scan-panel__variant { min-width: 96px; color: var(--text-primary); font-weight: var(--fw-medium); }
.scan-panel__chevron { color: var(--text-tertiary); flex: none; }
.stage-chips { display: flex; flex-wrap: wrap; gap: var(--space-2); }
</style>
