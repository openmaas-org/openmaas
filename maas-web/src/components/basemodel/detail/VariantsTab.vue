<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 模型变体 Tab：状态筛选 + 搜索/排序 + 批量操作 + 卡片/列表；
 * 卡片字段分组、长字段整行、每字段 ⓘ 注释、紧凑/详细切换。
 */
import { computed, ref, type Component } from 'vue'
import {
  PhArrowsClockwise, PhCaretDown, PhCheckCircle, PhCheckSquare, PhCircle, PhClipboardText,
  PhCopy, PhDownloadSimple, PhEye, PhListBullets, PhListDashes, PhMagnifyingGlass, PhProhibit,
  PhQuestion, PhSealCheck, PhShieldCheck, PhShieldWarning, PhSortAscending, PhSortDescending,
  PhSquaresFour, PhStack, PhTextAlignLeft, PhWarningCircle, PhXCircle
} from '@phosphor-icons/vue'
import { DropdownMenu, EmptyState, ErrorState, InfoHint, SkeletonBlock, StatusChip } from '@/components/common'
import { useLocale } from '@/composables/useLocale'
import { useToast } from '@/composables/useToast'
import { exportModelVariantBundle } from '@/api/baseModels'
import { copyText } from '@/utils/clipboard'
import { tt } from '@/utils/i18nText'
import { dispositionTone, roleTone, schedulableTone, securityTone, variantStatusTone } from '@/utils/assetStatus'
import type { ModelAssetVariant } from '@/api/types'
import { useBaseModelDetailContext } from './useBaseModelDetail'
import VariantCompareDialog from './VariantCompareDialog.vue'

const legendOpen = ref(false)
const compareVisible = ref(false)
const selectedVariants = computed(() => d.variants.filter((v) => d.selectedVariantIds.includes(v.id)))
function openCompare(): void { if (selectedVariants.value.length >= 2) compareVisible.value = true }

/** 变体摘要文本（复制用）。 */
function variantSummary(v: ModelAssetVariant): string {
  return [
    `${L('variant', '变体')}: ${v.variant}`,
    `${L('statusLabel', '状态')}: ${v.status}`,
    `${L('dispositionLabel', '处置')}: ${v.disposition || '-'}`,
    `${L('schedulable', '可调度')}: ${v.schedulable ? tt('common.yes', '是') : tt('common.no', '否')}`,
    `${tt('baseModel.size', '大小')}: ${v.sizeBytes ? formatBytes(v.sizeBytes) : '-'}`,
    `${L('arch', '架构')}: ${vArch(v, 'arch')}`,
    `${L('precision', '精度')}: ${vQuant(v, 'precision')}`,
    `${L('quant', '量化')}: ${vQuant(v, 'algorithm') !== '-' ? vQuant(v, 'algorithm') : vQuant(v, 'ggufType')}`,
    `${L('graphOpt', '图优化')}: ${vCompat(v, 'graphOptimizationLevels')}`,
    `${L('engines', '兼容引擎')}: ${vCompat(v, 'engines')}`,
    `${L('licenseDeclared', '许可声明')}: ${vLic(v, 'declared')}`,
    `${L('security', '安全级别')}: ${d.securityLevel(v.variant)}`,
    `${L('provenance', '血缘')}: ${d.provenanceText(v)}`
  ].join('\n')
}
async function copySummary(v: ModelAssetVariant): Promise<void> {
  if (await copyText(variantSummary(v))) toast.success(tt('common.copied', '已复制'))
}

/** 导出当前筛选清单为 CSV（UTF-8 BOM，Excel 友好）。 */
function exportCsv(): void {
  const esc = (x: unknown): string => `"${String(x ?? '').replace(/"/g, '""')}"`
  const header = ['variant', 'status', 'disposition', 'schedulable', 'sizeBytes', 'arch', 'precision', 'algorithm', 'ggufType',
    'params', 'ctxLen', 'layers', 'heads', 'hiddenSize', 'graphOpt', 'engines', 'licenseDeclared', 'licenseStatus', 'security', 'files']
  const lines = [header.join(',')]
  for (const v of d.filteredVariants) {
    lines.push([
      esc(v.variant), esc(v.status), esc(v.disposition), esc(v.schedulable ? 'yes' : 'no'), esc(v.sizeBytes ?? ''),
      esc(vArch(v, 'arch')), esc(vQuant(v, 'precision')), esc(vQuant(v, 'algorithm')), esc(vQuant(v, 'ggufType')),
      esc(vArch(v, 'params')), esc(vArch(v, 'ctxLen')), esc(vArch(v, 'layers')), esc(vArch(v, 'heads')), esc(vArch(v, 'hiddenSize')),
      esc(vCompat(v, 'graphOptimizationLevels')), esc(vCompat(v, 'engines')),
      esc(vLic(v, 'declared')), esc(vLic(v, 'status')), esc(d.securityLevel(v.variant)), esc(d.fileCount(v.variant))
    ].join(','))
  }
  const blob = new Blob(['\uFEFF' + lines.join('\n')], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `model-variants-${d.id}.csv`
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}

const d = useBaseModelDetailContext()
const { formatBytes } = useLocale()
const toast = useToast()

/** 语义 chip 图标映射。 */
function statusIcon(status?: string | null): Component {
  switch (status) {
    case 'ready': return PhCheckCircle
    case 'warn': return PhWarningCircle
    case 'quarantined': return PhShieldWarning
    case 'failed': return PhXCircle
    case 'blocked': return PhProhibit
    default: return PhCircle
  }
}
function dispositionIcon(disposition?: string | null): Component {
  switch ((disposition || '').toLowerCase()) {
    case 'allow': return PhSealCheck
    case 'warn': return PhWarningCircle
    case 'block': return PhProhibit
    case 'quarantine': return PhShieldWarning
    default: return PhCircle
  }
}
function securityIcon(level?: string | null): Component {
  switch ((level || '').toLowerCase()) {
    case 'safe': return PhShieldCheck
    case 'warn': return PhShieldWarning
    case 'risk': return PhShieldWarning
    default: return PhCircle
  }
}
/** 是否为“组合变体”（管线整体，default/model），用于强调行。 */
function isCombined(v: ModelAssetVariant): boolean {
  return v.variant === 'default' && v.role !== 'component'
}

/** 危险动作溢出菜单（拒绝/禁用，标红）。 */
function dangerMenu(v: ModelAssetVariant): Array<{ key: string; label: string; danger?: boolean }> {
  const items: Array<{ key: string; label: string; danger?: boolean }> = []
  if (v.awaitingAck) items.push({ key: 'reject', label: L('reject', '拒绝'), danger: true })
  if (d.isDisposition(v)) items.push({ key: 'abandon', label: L('abandon', '禁用'), danger: true })
  return items
}
function onDanger(v: ModelAssetVariant, key: string): void {
  if (key === 'reject') d.askReject(v)
  else if (key === 'abandon') d.askAbandon(v)
}

/** 全选（当前筛选）切换。 */
const allFilteredSelected = computed(() =>
  d.filteredVariants.length > 0 && d.filteredVariants.every((v) => d.selectedVariantIds.includes(v.id)))
function toggleSelectAll(): void {
  if (allFilteredSelected.value) d.clearSelection()
  else d.selectAllFiltered()
}

/** 组合变体分组：组合（default/model）为主，组件（role=component）折叠为子项。 */
const expanded = ref<Record<string, boolean>>({})
function toggleExpand(id: string): void {
  expanded.value = { ...expanded.value, [id]: !expanded.value[id] }
}
const renderRows = computed(() => {
  const rows: Array<{ v?: ModelAssetVariant; child?: boolean; toggle?: boolean; id?: string; count?: number }> = []
  const comps = d.visibleVariants.filter((v) => v.role === 'component')
  const combined = d.visibleVariants.find((v) => v.variant === 'default' && v.role !== 'component')
  const nest = !!combined && comps.length > 0
  for (const v of d.visibleVariants) {
    if (nest && v.role === 'component') {
      if (expanded.value[combined!.id]) rows.push({ v, child: true })
      continue
    }
    rows.push({ v, child: false })
    if (combined && v.id === combined.id) {
      rows.push({ toggle: true, id: v.id, count: comps.length })
    }
  }
  return rows
})

/** 字段标签/注释。 */
function L(key: string, fb: string): string { return tt(`baseModel.asset.${key}`, fb) }
function H(field: string): string { return tt(`baseModel.asset.hint.${field}`, '') }

type FilterKey = 'all' | 'action' | 'failed' | 'warn' | 'ready' | 'blocked' | 'quarantined'
const chips: Array<{ key: FilterKey; label: string }> = [
  { key: 'all', label: '全部' },
  { key: 'action', label: '需处理' },
  { key: 'failed', label: '失败' },
  { key: 'warn', label: '待确认' },
  { key: 'ready', label: '就绪' },
  { key: 'blocked', label: '已阻止' },
  { key: 'quarantined', label: '已隔离' }
]

const detailed = computed(() => d.variantDensity === 'detailed')

function scheduleReason(v: ModelAssetVariant): string {
  if (v.schedulable) return ''
  const detail = variantReason(v)
  if (v.status === 'quarantined') return L('schedQuarantined', '不可调度：已隔离（恶意扫描风险），请查看扫描详情')
  if (v.disposition === 'block' || v.status === 'blocked') return L('schedBlocked', '不可调度：已阻止（许可/合规）')
  if (v.status === 'failed') return L('schedFailed', '不可调度：扫描失败') + (v.errorMessage ? '：' + v.errorMessage : '')
  if (v.awaitingAck) return L('schedWarn', '不可调度：待人工确认（许可）')
  if (v.status === 'abandoned') return L('schedAbandoned', '不可调度：已放弃')
  return L('schedGeneric', '不可调度') + (detail ? '：' + detail : '')
}

function reasonCodeOf(v: ModelAssetVariant): string {
  try {
    const r = v.reason ? JSON.parse(v.reason) : null
    return r && r.code ? String(r.code) : ''
  } catch { return '' }
}
function variantReason(v: ModelAssetVariant): string {
  try {
    const r = v.reason ? JSON.parse(v.reason) : null
    return r && r.message ? String(r.message) : ''
  } catch { return '' }
}

async function copyPath(v: ModelAssetVariant): Promise<void> {
  if (await copyText(v.storagePrefix || '')) toast.success(tt('common.copied', '已复制'))
}
async function downloadReport(v: ModelAssetVariant): Promise<void> {
  try {
    const blob = await exportModelVariantBundle(v.id)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `model-asset-${v.variant}.zip`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch (e) { toast.error((e as Error).message) }
}
const arrow = (k: 'variant' | 'status' | 'sizeBytes'): string =>
  d.variantSortKey === k ? (d.variantSortDir === 'asc' ? ' ▲' : ' ▼') : ''
/** 值取值（缺省 -）。 */
function vArch(v: ModelAssetVariant, key: string): string { const o = d.objOf(v.architecture); return o ? d.arrText(o[key]) : '-' }
function vQuant(v: ModelAssetVariant, key: string): string { const o = d.objOf(v.quantization); return o ? d.arrText(o[key]) : '-' }
function vCompat(v: ModelAssetVariant, key: string): string { const o = d.objOf(v.compatibility); return o ? d.arrText(o[key]) : '-' }
function vLic(v: ModelAssetVariant, key: string): string { const o = d.objOf(v.license); return o ? d.arrText(o[key]) : '-' }
</script>

<template>
  <section class="panel">
    <div class="variant-head">
      <h3 class="panel__title">{{ L('variant', '变体') }}<span class="variant-head__count">{{ d.filteredVariants.length }}</span></h3>
    </div>

    <!-- 状态筛选 chips -->
    <div class="variant-chips">
      <button
        v-for="c in chips"
        :key="c.key"
        class="chip"
        :class="[`chip--${c.key}`, { 'is-on': d.variantStatusFilter === c.key }]"
        type="button"
        @click="d.variantStatusFilter = c.key"
      ><span class="chip__dot" aria-hidden="true"></span>{{ L('filter' + c.key.charAt(0).toUpperCase() + c.key.slice(1), c.label) }}<b v-if="d.variantCounts[c.key]">{{ d.variantCounts[c.key] }}</b></button>
    </div>

    <!-- 搜索/排序 -->
    <div class="variant-toolbar">
      <label class="search">
        <PhMagnifyingGlass :size="14" />
        <input v-model="d.variantQuery" :placeholder="L('search', '搜索变体')" type="search" />
      </label>
      <label class="sort">
        {{ L('sort', '排序') }}
        <select v-model="d.variantSortKey">
          <option value="variant">{{ L('variant', '变体') }}</option>
          <option value="status">{{ L('statusLabel', '状态') }}</option>
          <option value="sizeBytes">{{ tt('baseModel.size', '大小') }}</option>
        </select>
        <button class="icon-btn" type="button" :title="d.variantSortDir === 'asc' ? L('asc', '升序') : L('desc', '降序')" @click="d.variantSortDir = d.variantSortDir === 'asc' ? 'desc' : 'asc'">
          <component :is="d.variantSortDir === 'asc' ? PhSortAscending : PhSortDescending" :size="15" />
        </button>
      </label>
      <span class="toolbar-sep" aria-hidden="true"></span>
      <button class="link" :class="allFilteredSelected ? 'is-on' : 'link--muted'" type="button" @click="toggleSelectAll">
        <PhCheckSquare :size="14" /> {{ allFilteredSelected ? L('clearSelection', '取消全选') : L('selectAll', '全选本页') }}
      </button>
      <label class="chk"><input type="checkbox" :checked="d.variantPinAction" @change="d.setPinAction(($event.target as HTMLInputElement).checked)" /> {{ L('pinAction', '需处理置顶') }}</label>
      <span class="toolbar-sep" aria-hidden="true"></span>
      <button class="link link--muted" type="button" @click="legendOpen = !legendOpen"><PhQuestion :size="14" /> {{ L('legend', '图例') }}</button>
      <button class="link link--muted" type="button" @click="exportCsv"><PhDownloadSimple :size="14" /> {{ L('exportCsv', '导出 CSV') }}</button>
      <div class="seg-group">
        <div class="seg" role="group" :aria-label="L('density', '密度')">
          <button class="seg__item" :class="{ 'is-on': d.variantDensity === 'detailed' }" type="button" @click="d.setDensity('detailed')"><PhTextAlignLeft :size="14" /> {{ L('densityDetailed', '详细') }}</button>
          <button class="seg__item" :class="{ 'is-on': d.variantDensity === 'compact' }" type="button" @click="d.setDensity('compact')"><PhListDashes :size="14" /> {{ L('densityCompact', '紧凑') }}</button>
        </div>
        <div class="seg" role="group" :aria-label="L('view', '视图')">
          <button class="seg__item" :class="{ 'is-on': d.variantView === 'chips' }" type="button" @click="d.setVariantView('chips')"><PhSquaresFour :size="14" /> {{ L('viewCards', '卡片') }}</button>
          <button class="seg__item" :class="{ 'is-on': d.variantView === 'list' }" type="button" @click="d.setVariantView('list')"><PhListBullets :size="14" /> {{ L('viewList', '列表') }}</button>
        </div>
      </div>
    </div>

    <div v-if="legendOpen" class="legend">
      <p><b>{{ L('statusLabel', '状态') }}</b>: {{ H('status') }}</p>
      <p><b>{{ L('dispositionLabel', '处置') }}</b>: {{ H('disposition') }}</p>
      <p><b>{{ L('schedulable', '可调度') }}</b>: {{ H('schedulable') }}</p>
    </div>

    <!-- 批量操作条 -->
    <div v-if="d.selectedVariantIds.length" class="batchbar">
      <span>{{ tt('baseModel.asset.selected', '已选 {n} 项', { n: d.selectedVariantIds.length }) }}</span>
      <button class="link" type="button" :disabled="d.batchBusy" @click="d.batchAck(true)">{{ L('batchAck', '批量放行') }}</button>
      <button class="link" type="button" :disabled="d.batchBusy" @click="d.batchRescan">{{ L('batchRescan', '批量重扫') }}</button>
      <button class="link link--danger" type="button" :disabled="d.batchBusy" @click="d.batchAbandon">{{ L('batchAbandon', '批量禁用') }}</button>
      <button class="link" type="button" :disabled="d.selectedVariantIds.length < 2" @click="openCompare">{{ L('compare', '对比') }}</button>
      <button class="link" type="button" @click="d.clearSelection">{{ tt('common.cancel', '取消') }}</button>
    </div>

    <SkeletonBlock v-if="d.variantsLoading" :lines="6" />
    <ErrorState v-else-if="d.variantsFailed" :message="tt('common.loadFailed', '数据加载失败')" @retry="d.loadVariants" />
    <EmptyState
      v-else-if="!d.filteredVariants.length"
      :title="tt('baseModel.asset.empty', '尚无变体')"
      :description="tt('baseModel.asset.emptyDesc', '拉取成功后会自动分析并生成变体资产')"
    />
    <div v-else-if="d.variantView === 'chips'" class="variant-grid">
      <template v-for="row in renderRows" :key="row.toggle ? 'tg-' + row.id : row.v!.id">
        <button v-if="row.toggle" class="group-toggle" :class="{ 'is-open': expanded[row.id!] }" type="button" :aria-expanded="!!expanded[row.id!]" @click="toggleExpand(row.id!)">
          <PhCaretDown :size="14" class="group-toggle__caret" />
          <span>{{ L('components', '组件') }}</span>
          <span class="group-toggle__count">{{ row.count }}</span>
        </button>
        <article
          v-else
          v-for="v in [row.v!]"
          :key="v.id"
          class="variant-card"
          :class="[`tone-${d.variantTone(v)}`, { 'is-selected': d.selectedVariantIds.includes(v.id), 'variant-card--child': row.child }]"
        >
        <header class="variant-card__head">
          <label class="sel"><input type="checkbox" :checked="d.selectedVariantIds.includes(v.id)" @change="d.toggleSelect(v.id)" /></label>
          <span class="variant-card__name mono">{{ v.variant }}</span>
          <StatusChip class="variant-card__badge" :label="v.schedulable ? L('schedulable', '可调度') : L('notSchedulable', '不可调度')" :tone="schedulableTone(v.schedulable)" :icon="v.schedulable ? PhCheckCircle : PhCircle" />
        </header>

        <!-- 基础 -->
        <dl class="vf vf--2">
          <div><dt>{{ L('statusLabel', '状态') }}<InfoHint :text="H('status')" /></dt><dd><StatusChip :label="v.status" :tone="variantStatusTone(v.status)" :icon="statusIcon(v.status)" /></dd></div>
          <div><dt>{{ L('dispositionLabel', '处置') }}<InfoHint :text="H('disposition')" /></dt><dd><StatusChip v-if="v.disposition" :label="v.disposition" :tone="dispositionTone(v.disposition)" :icon="dispositionIcon(v.disposition)" /><span v-else>-</span></dd></div>
          <div><dt>{{ L('schedulable', '可调度') }}<InfoHint :text="H('schedulable')" /></dt><dd><StatusChip :label="v.schedulable ? tt('common.yes', '是') : tt('common.no', '否')" :tone="schedulableTone(v.schedulable)" :icon="v.schedulable ? PhCheckCircle : PhCircle" /></dd></div>
          <div><dt>{{ tt('baseModel.size', '大小') }}<InfoHint :text="H('size')" /></dt><dd>{{ v.sizeBytes ? formatBytes(v.sizeBytes) : '-' }}</dd></div>
          <div><dt>{{ tt('baseModel.version', '版本') }}<InfoHint :text="H('revision')" /></dt><dd>{{ v.revision || '-' }}</dd></div>
        </dl>

        <template v-if="detailed">
          <!-- 量化与架构 -->
          <div class="variant-card__group">{{ L('groupQuant', '量化与架构') }}</div>
          <dl class="vf vf--full">
            <div class="row-full"><dt>{{ L('arch', '架构') }}<InfoHint :text="H('arch')" /></dt><dd>{{ vArch(v, 'arch') }}</dd></div>
          </dl>
          <dl class="vf vf--2">
            <div><dt>{{ L('precision', '精度') }}<InfoHint :text="H('precision')" /></dt><dd>{{ vQuant(v, 'precision') }}</dd></div>
            <div><dt>{{ L('quant', '量化') }}<InfoHint :text="H('quant')" /></dt><dd>{{ vQuant(v, 'algorithm') !== '-' ? vQuant(v, 'algorithm') : vQuant(v, 'ggufType') }}</dd></div>
            <div><dt>{{ L('params', '参数量') }}<InfoHint :text="H('params')" /></dt><dd>{{ vArch(v, 'params') }}</dd></div>
            <div><dt>{{ L('ctxLen', '上下文') }}<InfoHint :text="H('ctxLen')" /></dt><dd>{{ vArch(v, 'ctxLen') }}</dd></div>
            <div><dt>{{ L('layers', '层数') }}<InfoHint :text="H('layers')" /></dt><dd>{{ vArch(v, 'layers') }}</dd></div>
            <div><dt>{{ L('heads', '头数') }}<InfoHint :text="H('heads')" /></dt><dd>{{ vArch(v, 'heads') }}</dd></div>
            <div><dt>{{ L('hiddenSize', '隐藏维度') }}<InfoHint :text="H('hiddenSize')" /></dt><dd>{{ vArch(v, 'hiddenSize') }}</dd></div>
            <div><dt>{{ L('graphOpt', '图优化') }}<InfoHint :text="H('graphOpt')" /></dt><dd>{{ vCompat(v, 'graphOptimizationLevels') }}</dd></div>
          </dl>

          <!-- 合规与安全 -->
          <div class="variant-card__group">{{ L('groupCompliance', '合规与安全') }}</div>
          <dl class="vf vf--2">
            <div><dt>{{ L('licenseDeclared', '许可声明') }}<InfoHint :text="H('licenseDeclared')" /></dt><dd>{{ vLic(v, 'declared') }}</dd></div>
            <div><dt>{{ L('licenseStatus', '许可状态') }}<InfoHint :text="H('licenseStatus')" /></dt><dd>{{ vLic(v, 'status') }}</dd></div>
            <div><dt>{{ L('security', '安全级别') }}<InfoHint :text="H('security')" /></dt><dd><StatusChip :label="d.securityLevel(v.variant)" :tone="securityTone(d.securityLevel(v.variant))" :icon="securityIcon(d.securityLevel(v.variant))" /></dd></div>
            <div><dt>{{ L('filesLabel', '文件数') }}<InfoHint :text="H('files')" /></dt><dd>{{ d.fileCount(v.variant) }}</dd></div>
          </dl>
        </template>

        <!-- 长字段（整行） -->
        <dl class="vf vf--full">
          <div class="row-full"><dt>{{ L('engines', '兼容引擎') }}<InfoHint :text="H('engines')" /></dt><dd>{{ vCompat(v, 'engines') }}</dd></div>
          <div class="row-full"><dt>{{ L('provenance', '血缘') }}<InfoHint :text="H('provenance')" /></dt><dd>{{ d.provenanceText(v) }}</dd></div>
          <div v-if="detailed" class="row-full"><dt>{{ L('storagePath', '存储路径') }}<InfoHint :text="H('storagePath')" /></dt><dd class="mono break">{{ v.storagePrefix || '-' }}</dd></div>
          <div v-if="detailed && v.ackedAt" class="row-full"><dt>{{ L('ackedAt', '确认时间') }}<InfoHint :text="H('ackedAt')" /></dt><dd>{{ v.ackedAt }}<span v-if="v.ackNote" class="muted"> · {{ v.ackNote }}</span></dd></div>
        </dl>

        <div class="variant-card__facts">
          <span v-if="d.scanStageMap[v.variant]" class="variant-card__chips">
            <span
              v-for="s in d.scanStageMap[v.variant]"
              :key="s.key"
              class="stage-chip"
              :class="`tone-${d.scanStageTone(s)}`"
              :title="d.scanReason(s.reasonCode) || s.detail || ''"
            >{{ d.scanStageLabel(s.key) }}</span>
          </span>
        </div>

        <span
          v-if="!v.schedulable"
          class="variant-card__unsched"
          :title="scheduleReason(v)"
        >{{ L('notSchedulable', '不可调度') }}</span>
        <p
          v-if="v.status !== 'ready'"
          class="variant-card__flag"
          :class="v.status === 'failed' || v.disposition === 'block' || v.disposition === 'quarantine' ? 'danger' : 'warning'"
          :title="variantReason(v) || v.errorMessage || ''"
        >
          {{ L('reason', '原因') }}: {{ variantReason(v) || v.errorMessage || d.scanReason(reasonCodeOf(v)) || L('reasonUnknown', '请查看扫描详情') }}
        </p>

        <div class="variant-card__actions">
          <button class="link link--primary" type="button" @click="d.openScan(v)"><PhEye :size="14" /> {{ L('scanDetail', '详情') }}</button>
          <button class="link link--muted" type="button" @click="copyPath(v)"><PhCopy :size="14" /> {{ L('copyPath', '复制路径') }}</button>
          <button class="link link--muted" type="button" @click="downloadReport(v)"><PhDownloadSimple :size="14" /> {{ L('downloadReport', '下载报告') }}</button>
          <button class="link link--muted" type="button" @click="copySummary(v)"><PhClipboardText :size="14" /> {{ L('copySummary', '复制摘要') }}</button>
          <button v-if="d.isDisposition(v) && v.status !== 'abandoned'" class="link link--muted" type="button" @click="d.onRescan(v)"><PhArrowsClockwise :size="14" /> {{ L('rescan', '重新扫描') }}</button>
          <button v-if="v.awaitingAck" class="btn btn--success btn--sm" type="button" :disabled="d.acking" @click="d.onAck(v)"><PhSealCheck :size="14" /> {{ L('ack', '放行') }}</button>
          <button v-if="v.awaitingAck" class="link link--danger" type="button" @click="d.askReject(v)"><PhProhibit :size="14" /> {{ L('reject', '拒绝') }}</button>
          <button v-if="d.isDisposition(v)" class="link link--danger" type="button" @click="d.askAbandon(v)"><PhProhibit :size="14" /> {{ L('abandon', '禁用') }}</button>
        </div>
        </article>
      </template>
    </div>
    <div v-else class="variant-table-wrap">
    <table class="variant-table">
      <thead>
        <tr>
          <th class="sel-col"></th>
          <th class="sortable" @click="d.setSort('variant')">{{ L('variant', '变体') }}{{ arrow('variant') }}</th>
          <th class="sortable" @click="d.setSort('status')">{{ L('statusLabel', '状态') }}{{ arrow('status') }}</th>
          <th>{{ L('dispositionLabel', '处置') }}</th>
          <th>{{ L('schedulable', '可调度') }}</th>
          <th>{{ L('arch', '架构') }}</th>
          <th>{{ L('quant', '量化') }}</th>
          <th>{{ L('licenseLabel', '许可') }}</th>
          <th>{{ L('security', '安全级别') }}</th>
          <th>{{ L('filesLabel', '文件数') }}</th>
          <th class="sortable" @click="d.setSort('sizeBytes')">{{ tt('baseModel.size', '大小') }}{{ arrow('sizeBytes') }}</th>
          <th>{{ tt('common.actions', '操作') }}</th>
        </tr>
      </thead>
      <tbody>
        <template v-for="row in renderRows" :key="row.toggle ? 'tg-' + row.id : row.v!.id">
          <tr v-if="row.toggle" class="variant-row--toggle">
            <td :colspan="12">
              <button class="group-toggle" :class="{ 'is-open': expanded[row.id!] }" type="button" :aria-expanded="!!expanded[row.id!]" @click="toggleExpand(row.id!)">
                <PhCaretDown :size="14" class="group-toggle__caret" />
                <span>{{ L('components', '组件') }}</span>
                <span class="group-toggle__count">{{ row.count }}</span>
              </button>
            </td>
          </tr>
          <tr v-else v-for="v in [row.v!]" :key="v.id" :class="{ 'variant-row--child': row.child, 'variant-row--primary': !row.child && isCombined(v) }">
          <td class="sel-col"><input type="checkbox" :checked="d.selectedVariantIds.includes(v.id)" @change="d.toggleSelect(v.id)" /></td>
          <td class="mono">{{ v.variant }}<StatusChip v-if="v.role === 'component'" class="variant-role-chip" :label="L('roleComponent', '组件')" :tone="roleTone(v.role)" :icon="PhStack" /><small v-if="d.normalizedId(v.variant) && d.normalizedId(v.variant) !== v.variant" class="variant-norm">{{ d.normalizedId(v.variant) }}</small></td>
          <td><StatusChip :label="v.status" :tone="variantStatusTone(v.status)" :icon="statusIcon(v.status)" /></td>
          <td><StatusChip v-if="v.disposition" :label="v.disposition" :tone="dispositionTone(v.disposition)" :icon="dispositionIcon(v.disposition)" /><span v-else>-</span></td>
          <td><StatusChip :label="v.schedulable ? tt('common.yes', '是') : tt('common.no', '否')" :tone="schedulableTone(v.schedulable)" :icon="v.schedulable ? PhCheckCircle : PhCircle" :title="scheduleReason(v) || undefined" /></td>
          <td>{{ vArch(v, 'arch') }}</td>
          <td>{{ vQuant(v, 'precision') !== '-' ? vQuant(v, 'precision') : vQuant(v, 'algorithm') }}</td>
          <td>{{ vLic(v, 'matchType') !== '-' ? vLic(v, 'matchType') : vLic(v, 'status') }}</td>
          <td><StatusChip :label="d.securityLevel(v.variant)" :tone="securityTone(d.securityLevel(v.variant))" :icon="securityIcon(d.securityLevel(v.variant))" /></td>
          <td class="num">{{ d.fileCount(v.variant) }}</td>
          <td class="num">{{ v.sizeBytes ? formatBytes(v.sizeBytes) : '-' }}</td>
          <td class="variant-table__actions">
            <button class="link link--primary" type="button" @click="d.openScan(v)"><PhEye :size="14" /> {{ L('scanDetail', '详情') }}</button>
            <button class="link link--muted" type="button" @click="copyPath(v)"><PhCopy :size="14" /> {{ L('copyPath', '复制路径') }}</button>
            <button class="link link--muted" type="button" @click="downloadReport(v)"><PhDownloadSimple :size="14" /> {{ L('downloadReport', '下载报告') }}</button>
            <button class="link link--muted" type="button" @click="copySummary(v)"><PhClipboardText :size="14" /> {{ L('copySummary', '复制摘要') }}</button>
            <button v-if="d.isDisposition(v) && v.status !== 'abandoned'" class="link link--muted" type="button" @click="d.onRescan(v)"><PhArrowsClockwise :size="14" /> {{ L('rescan', '重新扫描') }}</button>
            <span v-if="v.awaitingAck || dangerMenu(v).length" class="actions-sep" aria-hidden="true"></span>
            <button v-if="v.awaitingAck" class="btn btn--success btn--sm" type="button" :disabled="d.acking" @click="d.onAck(v)"><PhSealCheck :size="14" /> {{ L('ack', '放行') }}</button>
            <DropdownMenu v-if="dangerMenu(v).length" :items="dangerMenu(v)" @select="(k) => onDanger(v, k)" />
          </td>
          </tr>
        </template>
      </tbody>
    </table>
    </div>
    <div v-if="d.hasMoreVariants" class="variant-more">
      <button class="link" type="button" @click="d.showMoreVariants">
        {{ L('showMore', '显示更多') }}（{{ d.filteredVariants.length - d.visibleVariants.length }}）
      </button>
    </div>
  </section>

  <VariantCompareDialog v-model:visible="compareVisible" :variants="selectedVariants" />
</template>

<style scoped>
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); margin-bottom: var(--space-4); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h3); color: var(--text-primary); }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); }
.variant-norm { margin-inline-start: .4em; opacity: .55; font-size: .85em; font-weight: 400; }
.variant-role-chip { margin-inline-start: .35em; vertical-align: middle; }
.group-toggle { display: inline-flex; align-items: center; gap: var(--space-2); padding: 3px var(--space-3) 3px var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-full); background: var(--bg-surface); color: var(--text-secondary); font-size: var(--fs-small); cursor: pointer; }
.group-toggle:hover { border-color: var(--color-primary); color: var(--color-primary); }
.group-toggle.is-open { border-color: var(--color-accent); color: var(--color-accent); background: var(--color-accent-soft); }
.group-toggle__caret { transition: transform var(--transition-fast); }
.group-toggle.is-open .group-toggle__caret { transform: rotate(0deg); }
.group-toggle:not(.is-open) .group-toggle__caret { transform: rotate(-90deg); }
.group-toggle__count { display: inline-flex; align-items: center; justify-content: center; min-width: 18px; height: 18px; padding: 0 5px; border-radius: var(--radius-full); background: var(--bg-muted); color: inherit; font-size: 11px; }
.variant-card--child { margin-inline-start: 1.5em; }
.variant-row--child td:nth-child(2) { padding-inline-start: 1.75em; box-shadow: inset 2px 0 0 var(--color-accent); }
.variant-row--toggle td { padding: .3em .2em; }
.variant-row--primary td { background: var(--bg-muted); }
.variant-row--primary td:nth-child(2) { box-shadow: inset 3px 0 0 var(--color-primary); }
.num { font-variant-numeric: tabular-nums; text-align: end; }
.variant-card__badge { margin-inline-start: auto; }
.muted { color: var(--text-tertiary); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; }
.link--danger { color: var(--color-danger); }
.variant-head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-3); }
.variant-head .panel__title { margin: 0; display: inline-flex; align-items: center; gap: var(--space-2); }
.variant-head__count { display: inline-flex; align-items: center; justify-content: center; min-width: 20px; height: 20px; padding: 0 6px; border-radius: var(--radius-full); background: var(--bg-muted); color: var(--text-secondary); font-size: var(--fs-small); font-weight: var(--fw-normal); }
.seg-group { display: inline-flex; gap: var(--space-2); margin-inline-start: auto; }
.seg { display: inline-flex; align-items: center; gap: 2px; padding: 2px; background: var(--bg-muted); border: 1px solid var(--border); border-radius: var(--radius-md); }
.seg__item { display: inline-flex; align-items: center; gap: 4px; height: 24px; padding: 0 var(--space-2); border: none; border-radius: var(--radius-sm); background: transparent; color: var(--text-secondary); font-size: var(--fs-small); cursor: pointer; white-space: nowrap; }
.seg__item:hover { color: var(--text-primary); background: var(--bg-hover); }
.seg__item.is-on { background: var(--bg-surface); color: var(--color-primary); font-weight: var(--fw-medium); box-shadow: var(--shadow-sm); }
.seg__item:focus-visible { outline: 2px solid var(--focus-ring); outline-offset: 1px; }
.variant-chips { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-bottom: var(--space-3); font-size: var(--fs-small); }
.chip { border: 1px solid var(--border); background: var(--bg-surface); color: var(--text-secondary); border-radius: var(--radius-full); padding: 2px var(--space-3); cursor: pointer; display: inline-flex; gap: 6px; align-items: center; --chip-c: var(--text-tertiary); --chip-soft: var(--bg-muted); }
.chip__dot { width: 7px; height: 7px; border-radius: 50%; background: var(--chip-c); flex: none; }
.chip b { color: inherit; }
.chip:hover { border-color: var(--chip-c); }
.chip.is-on { border-color: var(--chip-c); color: var(--chip-c); background: var(--chip-soft); }
.chip--all { --chip-c: var(--text-tertiary); --chip-soft: var(--bg-muted); }
.chip--action { --chip-c: var(--color-primary); --chip-soft: var(--color-primary-soft); }
.chip--failed { --chip-c: var(--color-danger); --chip-soft: var(--color-danger-soft); }
.chip--warn { --chip-c: var(--color-warning); --chip-soft: var(--color-warning-soft); }
.chip--ready { --chip-c: var(--color-success); --chip-soft: var(--color-success-soft); }
.chip--blocked { --chip-c: var(--text-secondary); --chip-soft: var(--color-neutral-soft); }
.chip--quarantined { --chip-c: var(--color-accent); --chip-soft: var(--color-accent-soft); }
.variant-toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); margin-bottom: var(--space-3); font-size: var(--fs-small); }
.variant-toolbar .search { display: inline-flex; align-items: center; gap: var(--space-1); border: 1px solid var(--border); border-radius: var(--radius-sm); padding: 2px var(--space-2); }
.variant-toolbar .search input { border: none; background: transparent; color: var(--text-primary); outline: none; width: 140px; }
.variant-toolbar .sort { display: inline-flex; align-items: center; gap: var(--space-1); }
.variant-toolbar .chk { display: inline-flex; align-items: center; gap: var(--space-1); }
.variant-toolbar .link { display: inline-flex; align-items: center; gap: 4px; }
.variant-toolbar .link.is-on { color: var(--color-primary); font-weight: var(--fw-medium); }
.toolbar-sep { width: 1px; height: 16px; background: var(--border); }
.icon-btn { display: inline-flex; align-items: center; justify-content: center; width: 26px; height: 26px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-secondary); cursor: pointer; }
.icon-btn:hover { color: var(--color-primary); border-color: var(--color-primary); }
.icon-btn:focus-visible { outline: 2px solid var(--focus-ring); outline-offset: 1px; }
.legend { margin-bottom: var(--space-3); padding: var(--space-2) var(--space-3); border: 1px dashed var(--border); border-radius: var(--radius-sm); font-size: var(--fs-small); color: var(--text-secondary); }
.legend p { margin: 2px 0; }
.legend b { color: var(--text-primary); }
.variant-toolbar select { border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); padding: 2px var(--space-1); }
.batchbar { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); padding: var(--space-2) var(--space-3); margin-bottom: var(--space-3); border: 1px solid var(--color-primary); border-radius: var(--radius-sm); background: color-mix(in srgb, var(--color-primary) 6%, transparent); font-size: var(--fs-small); }
.variant-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: var(--space-3); }
.variant-grid .group-toggle { grid-column: 1 / -1; justify-self: start; align-self: center; }
@media (max-width: 720px) { .variant-grid { grid-template-columns: 1fr; } }
.variant-card { border: 1px solid var(--border); border-inline-start: 3px solid var(--color-neutral); border-radius: var(--radius-md); padding: var(--space-3) var(--space-4); background: var(--bg-surface); min-width: 0; }
.variant-card.is-selected { outline: 1px solid var(--color-primary); }
.variant-card.tone-success { border-inline-start-color: var(--color-success); }
.variant-card.tone-warning { border-inline-start-color: var(--color-warning); }
.variant-card.tone-danger { border-inline-start-color: var(--color-danger); }
.variant-card__head { display: flex; align-items: center; gap: var(--space-2); margin-bottom: var(--space-2); }
.variant-card__head .sel { flex: none; }
.variant-card__name { font-weight: var(--fw-medium); color: var(--text-primary); overflow-wrap: anywhere; }
.variant-badge { margin-inline-start: auto; font-size: var(--fs-small); padding: 1px var(--space-2); border-radius: var(--radius-sm); border: 1px solid var(--border); color: var(--text-secondary); white-space: nowrap; }
.variant-badge--success { color: var(--color-success); border-color: var(--color-success); }
.variant-badge--warning { color: var(--color-warning); border-color: var(--color-warning); }
.variant-badge--danger { color: var(--color-danger); border-color: var(--color-danger); }
.variant-card__group { margin: var(--space-2) 0 var(--space-1); font-size: var(--fs-small); font-weight: var(--fw-medium); color: var(--text-tertiary); }
.vf { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-1) var(--space-4); margin: 0; }
@media (max-width: 720px) { .vf--2 { grid-template-columns: 1fr; } }
.vf div { display: flex; justify-content: space-between; gap: var(--space-2); align-items: baseline; min-width: 0; }
.vf dt { color: var(--text-tertiary); font-size: var(--fs-small); display: inline-flex; align-items: center; gap: 2px; white-space: nowrap; }
.vf dd { margin: 0; color: var(--text-primary); font-size: var(--fs-small); text-align: end; overflow-wrap: anywhere; }
.vf--full { grid-template-columns: 1fr; margin-top: var(--space-2); }
.vf--full .row-full { flex-direction: column; align-items: stretch; gap: 2px; border-top: 1px dashed var(--border); padding-top: var(--space-1); }
.vf--full .row-full dt { white-space: normal; }
.vf--full .row-full dd { text-align: start; }
.vf--full .row-full .break { word-break: break-all; }
.vf .mono.break { word-break: break-all; text-align: start; }
.variant-card__facts { margin: var(--space-2) 0 0; }
.variant-card__chips { display: flex; flex-wrap: wrap; gap: var(--space-1); }
.stage-chip { font-size: var(--fs-small); padding: 1px var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-sm); color: var(--text-secondary); }
.stage-chip.tone-success { color: var(--color-success); border-color: var(--color-success); }
.stage-chip.tone-danger { color: var(--color-danger); border-color: var(--color-danger); }
.stage-chip.tone-warning { color: var(--color-warning); border-color: var(--color-warning); }
.stage-chip.tone-info { color: var(--color-info); border-color: var(--color-info); }
.variant-card__unsched { align-self: flex-start; cursor: help; font-size: var(--fs-small); color: var(--color-warning); border: 1px solid var(--color-warning); border-radius: var(--radius-full); padding: 0 var(--space-2); }
.variant-card__flag { margin: var(--space-2) 0 0; font-size: var(--fs-small); overflow-wrap: anywhere; }
.variant-card__flag.danger { color: var(--color-danger); }
.variant-card__flag.warning { color: var(--color-warning); }
.variant-card__actions { display: flex; gap: var(--space-3); flex-wrap: wrap; margin-top: var(--space-2); }
.variant-table-wrap { overflow-x: auto; }
.variant-table { width: 100%; min-width: 760px; border-collapse: collapse; font-size: var(--fs-small); }
.variant-table th, .variant-table td { text-align: start; padding: var(--space-1) var(--space-2); border-bottom: 1px dashed var(--border); vertical-align: middle; }
.variant-table .sel-col { width: 28px; }
.variant-table .sortable { cursor: pointer; user-select: none; }
.variant-table .sortable:hover { color: var(--color-primary); }
.variant-table__actions { display: flex; flex-wrap: wrap; gap: var(--space-2) var(--space-3); align-items: center; }
.actions-sep { width: 1px; height: 14px; background: var(--border); }
.variant-more { display: flex; justify-content: center; margin-top: var(--space-3); }
</style>
