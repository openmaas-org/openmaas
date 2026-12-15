<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * VariantScanDialog 模型变体扫描详情（选项卡）：
 * 概览/阶段、校验、安全、文件、报告、SBOM、溯源、事件；
 * JSON 以表格展示，可查看原文（文件预览）与下载。
 */
import { computed, ref, watch } from 'vue'
import { PhCheckCircle, PhWarningCircle, PhMinusCircle, PhInfo, PhCopy } from '@phosphor-icons/vue'
import { Modal, EmptyState, ScanTimeline, StatusHint, JsonTable, FilePreviewDialog } from '@/components/common'
import type { ScanEvent } from '@/types/ui'
import { getAssetScanDetail, getBaseModelFileUrl, getBaseModelFileText, getScanTaskEvents, getVariantEvents, exportModelVariantBundle, ackModelVariant, rescanModelVariant, abandonModelVariant, type AssetScanDetail, type ScanStage } from '@/api/baseModels'
import { baseModelFileLoader } from '@/api/filePreview'
import { useLocale } from '@/composables/useLocale'
import { useToast } from '@/composables/useToast'
import { copyText } from '@/utils/clipboard'
import { reasonSuggestionKey } from '@/utils/assetStatus'
import type { ModelAssetVariant } from '@/api/types'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  baseModelId: string
  variant: ModelAssetVariant | null
}>()
const emit = defineEmits<{ changed: [] }>()
const visible = defineModel<boolean>('visible', { default: false })

const toast = useToast()
const { formatBytes, formatDate } = useLocale()
const detail = ref<AssetScanDetail | null>(null)
const loading = ref(false)
const failed = ref(false)
const events = ref<Array<Record<string, unknown>>>([])

type Tab = 'overview' | 'checks' | 'security' | 'files' | 'report' | 'sbom' | 'provenance' | 'events'
const tab = ref<Tab>('overview')
const jsonData = ref<Record<Tab, unknown>>({} as Record<Tab, unknown>)
const jsonLoading = ref<Record<string, boolean>>({})

watch(visible, (open) => { if (open) { tab.value = 'overview'; void load() } })
watch(tab, () => void ensureJson(tab.value))

async function load(): Promise<void> {
  if (!props.variant) return
  loading.value = true
  failed.value = false
  detail.value = null
  jsonData.value = {} as Record<Tab, unknown>
  try {
    detail.value = await getAssetScanDetail(props.variant.id)
    const [taskEvts, variantEvts] = await Promise.all([
      detail.value.scanTask ? getScanTaskEvents(detail.value.scanTask.id).catch(() => []) : Promise.resolve([]),
      getVariantEvents(props.variant.id).catch(() => [])
    ])
    events.value = [...taskEvts, ...variantEvts].sort((a, b) =>
      String(a.created_at || '').localeCompare(String(b.created_at || '')))
  } catch (e) {
    failed.value = true
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 懒加载报告/SBOM/溯源 JSON。 */
async function ensureJson(t: Tab): Promise<void> {
  if (!['report', 'sbom', 'provenance'].includes(t) || jsonData.value[t] || jsonLoading.value[t]) return
  const name = rawName(t === 'report' ? detail.value?.reportUri : t === 'sbom' ? detail.value?.sbomUri : detail.value?.provenanceUri)
  if (!name) return
  jsonLoading.value = { ...jsonLoading.value, [t]: true }
  try {
    const text = await getBaseModelFileText(props.baseModelId, name)
    jsonData.value = { ...jsonData.value, [t]: JSON.parse(text) }
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    jsonLoading.value = { ...jsonLoading.value, [t]: false }
  }
}

function stageLabel(key: string): string { return tt(`scan.stage.${key}`, key) }
function stageTone(s: ScanStage): 'success' | 'danger' | 'warning' | 'neutral' | 'info' {
  switch (s.status) {
    case 'ok': return 'success'
    case 'failed': return 'danger'
    case 'warn': return 'warning'
    case 'skipped': return 'neutral'
    default: return 'info'
  }
}
function stageIcon(s: ScanStage) {
  switch (s.status) {
    case 'ok': return PhCheckCircle
    case 'failed': return PhWarningCircle
    case 'warn': return PhWarningCircle
    case 'skipped': return PhMinusCircle
    default: return PhInfo
  }
}
function reasonText(code?: string | null): string { return code ? tt(`scan.reason.${code}`, code) : '' }
function durText(ms?: number | null): string { return ms == null ? '-' : `${ms} ms` }
function rawName(uri?: string | null): string | undefined { return uri ? uri.split('/').pop() : undefined }

// 原文预览
const rawVisible = ref(false)
const rawFiles = ref<Array<{ name: string }>>([])
const rawLoader = computed(() => baseModelFileLoader(props.baseModelId))
function viewRaw(t: Tab): void {
  const name = rawName(t === 'report' ? detail.value?.reportUri : t === 'sbom' ? detail.value?.sbomUri : detail.value?.provenanceUri)
  if (!name) return
  rawFiles.value = [{ name }]
  rawVisible.value = true
}

async function downloadRaw(name?: string | null): Promise<void> {
  if (!name) return
  try {
    const url = await getBaseModelFileUrl(props.baseModelId, name)
    const a = document.createElement('a')
    a.href = url; a.download = name; a.target = '_blank'
    document.body.appendChild(a); a.click(); a.remove()
  } catch (e) { toast.error((e as Error).message) }
}
async function downloadBundle(): Promise<void> {
  if (!props.variant) return
  try {
    const blob = await exportModelVariantBundle(props.variant.id)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url; a.download = `model-asset-${props.variant.variant}.zip`
    document.body.appendChild(a); a.click(); a.remove()
    URL.revokeObjectURL(url)
  } catch (e) { toast.error((e as Error).message) }
}

async function copyJson(t: Tab): Promise<void> {
  const ok = await copyText(JSON.stringify(jsonData.value[t], null, 2))
  if (ok) toast.success(tt('common.copied', '已复制'))
}

function asList(v: unknown): Array<Record<string, unknown>> {
  return Array.isArray(v) ? (v as Array<Record<string, unknown>>) : []
}
/** 校验项：失败在前、警告其次，便于直接看到问题。 */
const checks = computed<Array<Record<string, unknown>>>(() => {
  const rank = (c: Record<string, unknown>): number => {
    if (c.ok === false) return 0
    if (c.severity === 'warn') return 1
    return 2
  }
  return [...asList(detail.value?.checks)].sort((a, b) => rank(a) - rank(b))
})
const errorList = computed(() => asList(detail.value?.errors))
const primaryError = computed<string>(() => {
  const e = detail.value?.error as Record<string, unknown> | undefined
  if (e && e.message) return String(e.message)
  const first = errorList.value[0]
  return first?.detail ? String(first.detail) : ''
})
const errorTool = computed<string>(() => {
  const e = detail.value?.error as Record<string, unknown> | undefined
  if (!e) return ''
  return [e.tool, e.toolVersion].filter(Boolean).join(' ')
})
const taskSummary = computed<Record<string, number> | null>(() => {
  const s = detail.value?.scanTask?.summary
  return s && typeof s === 'object' ? s : null
})
const summaryText = computed<string>(() => {
  const s = taskSummary.value
  if (!s) return ''
  const parts: string[] = [tt('scan.summary.total', '共') + ' ' + (s.total ?? 0)]
  if (s.ready) parts.push(`${tt('scan.summary.ready', '就绪')} ${s.ready}`)
  if (s.warn) parts.push(`${tt('scan.summary.warn', '待确认')} ${s.warn}`)
  if (s.failed) parts.push(`${tt('scan.summary.failed', '失败')} ${s.failed}`)
  if (s.quarantined) parts.push(`${tt('scan.summary.quarantined', '隔离')} ${s.quarantined}`)
  return parts.join(' · ')
})
async function copyError(): Promise<void> {
  const text = [primaryError.value, errorTool.value ? `(${errorTool.value})` : ''].filter(Boolean).join(' ')
  if (await copyText(text)) toast.success(tt('common.copied', '已复制'))
}

/** 主问题 reasonCode（错误优先，其次警告）。 */
const reasonCode = computed<string | null>(() => {
  const pr = detail.value?.primaryReason
  if (pr && pr.code) return String(pr.code)
  const e = detail.value?.error as Record<string, unknown> | undefined
  if (e && e.code) return String(e.code)
  return errorList.value[0]?.reasonCode
    ? String(errorList.value[0].reasonCode)
    : (asList(detail.value?.warnings)[0]?.reasonCode ? String(asList(detail.value?.warnings)[0].reasonCode) : null)
})
/** 按原因给出的建议动作。 */
const suggestion = computed<string>(() => {
  const key = reasonSuggestionKey(reasonCode.value)
  return key ? tt(key, '') : ''
})
/** 主原因可读文案（非 ready 时的具体问题）。 */
const primaryReasonMessage = computed<string>(() => {
  const pr = detail.value?.primaryReason
  if (pr && pr.message) return String(pr.message)
  const e = detail.value?.error as Record<string, unknown> | undefined
  if (e && e.message) return String(e.message)
  return ''
})
/** 具体原因列表（code/message/severity/path/tool）。 */
const reasonList = computed<Array<Record<string, unknown>>>(() =>
  Array.isArray(detail.value?.reasons) ? (detail.value!.reasons as Array<Record<string, unknown>>) : [])
const ackNote = ref('')
const acting = ref(false)
/** 一键操作：放行 / 重新分析 / 永久禁用。 */
async function act(kind: 'ack' | 'rescan' | 'abandon'): Promise<void> {
  if (!props.variant) return
  acting.value = true
  try {
    if (kind === 'ack') await ackModelVariant(props.variant.id, { approved: true, note: ackNote.value || tt('scan.ackNote', '扫描详情页放行') })
    else if (kind === 'rescan') await rescanModelVariant(props.variant.id)
    else await abandonModelVariant(props.variant.id)
    toast.success(tt('scan.actionDone', '已完成'))
    emit('changed')
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    acting.value = false
  }
}
const files = computed<Array<Record<string, unknown>>>(() =>
  Array.isArray(detail.value?.files) ? detail.value!.files as Array<Record<string, unknown>> : [])
const scanners = computed<Array<Record<string, unknown>>>(() => {
  const sec = detail.value?.security as Record<string, unknown> | undefined
  return sec && Array.isArray(sec.scanners) ? sec.scanners as Array<Record<string, unknown>> : []
})
const toolList = computed<Array<[string, string]>>(() => {
  const meta = detail.value?.meta as Record<string, unknown> | undefined
  const tv = meta && typeof meta.toolVersions === 'object' ? meta.toolVersions as Record<string, string> : {}
  return Object.entries(tv)
})
const sandboxText = computed(() => {
  const sec = detail.value?.security as Record<string, unknown> | undefined
  return sec ? String(sec.sandbox ?? '-') : '-'
})
/** 是否因文件过大跳过深度恶意扫描（内存保护）。 */
const depthLimited = computed<boolean>(() => Boolean(detail.value?.security?.depthLimited))
/** 运行时上下文（nodeId/内存配额/阈值），来自报告 meta.runtime。 */
const runtime = computed<Record<string, unknown>>(() => {
  const meta = detail.value?.meta as Record<string, unknown> | undefined
  const rt = meta?.runtime
  return (rt && typeof rt === 'object') ? rt as Record<string, unknown> : {}
})
/** 深度受限提示（含运行时/配额/阈值与调整方法）。 */
const depthHintText = computed<string>(() => tt(
  'scan.depthLimitedHintDetail',
  '运行时 {node}；容器内存配额 {mem}；深度扫描阈值 {ext}（=内存配额一半）。已跳过该文件深度恶意扫描。调整：提升 SCANNER_MEM_LIMIT 后重建 model-scanner 即可提高阈值。',
  {
    node: String(runtime.value.nodeId ?? '-'),
    mem: formatBytes(Number(runtime.value.memoryLimitBytes ?? 0)),
    ext: formatBytes(Number(runtime.value.malwareExternalMaxBytes ?? 0))
  }
))

const tabs = computed<Array<{ key: Tab; label: string }>>(() => [
  { key: 'overview', label: tt('scan.tab.overview', '概览') },
  { key: 'checks', label: tt('scan.checks', '完整性校验') },
  { key: 'security', label: tt('scan.security', '安全扫描') },
  { key: 'files', label: tt('scan.files', '文件') },
  { key: 'report', label: tt('scan.tab.report', '报告') },
  { key: 'sbom', label: tt('scan.tab.sbom', 'SBOM') },
  { key: 'provenance', label: tt('scan.tab.provenance', '溯源') },
  { key: 'events', label: tt('scan.timeline', '事件时间线') }
])
</script>

<template>
  <Modal
    v-model:visible="visible"
    :title="tt('scan.title', '扫描分析')"
    size="lg"
  >
    <div v-if="loading" class="muted">{{ tt('common.loading', '加载中...') }}</div>
    <EmptyState v-else-if="failed || !detail" :title="tt('scan.noDetail', '暂无扫描详情')" />
    <div v-else class="scan">
      <div v-if="primaryError" class="errbar" role="alert">
        <PhWarningCircle class="errbar__icon" :size="18" weight="fill" />
        <div class="errbar__body">
          <div class="errbar__title">
            {{ tt('scan.error.title', '扫描错误') }}
            <span v-if="errorList.length > 1" class="muted">· {{ errorList.length }}</span>
          </div>
          <div class="errbar__msg">{{ primaryError }}</div>
          <div v-if="errorTool" class="errbar__meta muted">{{ tt('scan.tool', '工具') }}: {{ errorTool }}</div>
          <div v-if="suggestion" class="errbar__suggest"><PhInfo :size="14" /> {{ suggestion }}</div>
        </div>
        <button class="link" type="button" @click="copyError"><PhCopy :size="14" /> {{ tt('common.copy', '复制') }}</button>
      </div>
      <StatusHint
        v-else-if="primaryReasonMessage"
        plain
        :tone="detail.status === 'ready' ? 'info' : 'warning'"
        :message="primaryReasonMessage"
      />
      <div
        v-if="detail.status && ['warn', 'failed', 'blocked', 'quarantined'].includes(detail.status)"
        class="scan__actions"
      >
        <input
          v-if="detail.status === 'warn'"
          v-model="ackNote"
          class="ack-note"
          type="text"
          :placeholder="tt('scan.ackNotePlaceholder', '放行备注（可选）')"
        />
        <button v-if="detail.status === 'warn'" class="actbtn" type="button" :disabled="acting" @click="act('ack')">
          {{ tt('baseModel.asset.ack', '放行') }}
        </button>
        <button
          v-if="['warn', 'failed', 'blocked', 'quarantined'].includes(detail.status)"
          class="actbtn"
          type="button"
          :disabled="acting"
          @click="act('rescan')"
        >{{ tt('baseModel.asset.rescan', '重新扫描') }}</button>
        <button
          v-if="['failed', 'blocked', 'quarantined'].includes(detail.status)"
          class="actbtn actbtn--danger"
          type="button"
          :disabled="acting"
          @click="act('abandon')"
        >{{ tt('baseModel.asset.abandon', '永久禁用') }}</button>
      </div>
      <div class="scan__sum">
        <span class="mono">{{ detail.variant }}</span>
        <span>{{ detail.status }} / {{ detail.disposition }}</span>
        <span v-if="detail.scanTask">· {{ tt('scan.task', '扫描任务') }} {{ detail.scanTask.status }} {{ detail.scanTask.progress }}%</span>
        <span v-if="summaryText" class="muted">· {{ summaryText }}</span>
        <span v-if="detail.sizeBytes">· {{ formatBytes(detail.sizeBytes) }}</span>
        <span v-if="detail.scanTask?.finishedAt">· {{ formatDate(detail.scanTask.finishedAt) }}</span>
        <button class="link scan__export" type="button" @click="downloadBundle">{{ tt('scan.exportAll', '导出全部') }}</button>
      </div>
      <div class="scan__caps muted">
        <span>{{ tt('scan.tools', '扫描工具') }}: {{ toolList.length ? toolList.map(([k, v]) => `${k} ${v}`).join(' · ') : '-' }}</span>
        <span>{{ tt('scan.sandbox', '沙箱') }}: {{ sandboxText }}</span>
      </div>
      <StatusHint
        v-if="depthLimited"
        plain
        tone="warning"
        :message="depthHintText"
      />
      <ul v-if="reasonList.length" class="reasons" role="list">
        <li v-for="(r, i) in reasonList" :key="i" class="reasons__item" :class="`sev-${r.severity}`">
          <span class="reasons__code">{{ tt(`scan.reason.${r.code}`, String(r.code || '')) }}</span>
          <span class="reasons__msg">{{ r.message }}</span>
          <span v-if="r.tool" class="muted">[{{ r.tool }}]</span>
          <code v-if="r.path" class="reasons__path">{{ r.path }}</code>
        </li>
      </ul>
      <StatusHint v-if="suggestion" plain tone="info" :message="suggestion" />

      <nav class="tabs">
        <button
          v-for="t in tabs"
          :key="t.key"
          class="tabs__item"
          :class="{ 'is-active': tab === t.key }"
          type="button"
          @click="tab = t.key"
        >{{ t.label }}</button>
      </nav>

      <!-- 概览：阶段 -->
      <section v-if="tab === 'overview'" class="scan__sec">
        <ul class="stages">
          <li v-for="s in detail.stages" :key="s.key" class="stage" :class="`tone-${stageTone(s)}`">
            <component :is="stageIcon(s)" class="stage__icon" :size="16" weight="fill" />
            <span class="stage__name">{{ stageLabel(s.key) }}</span>
            <span class="stage__status">{{ tt(`scan.status.${s.status}`, s.status) }}</span>
            <span v-if="s.tool" class="muted">{{ tt('scan.tool', '工具') }}: {{ s.tool }}{{ s.toolVersion ? ' ' + s.toolVersion : '' }}</span>
            <span class="muted">{{ durText(s.durationMs) }}</span>
            <span v-if="s.reasonCode" class="stage__reason">{{ reasonText(s.reasonCode) }}</span>
            <span v-if="s.detail" class="muted stage__detail">{{ s.detail }}</span>
          </li>
        </ul>
      </section>

      <section v-else-if="tab === 'checks'" class="scan__sec">
        <table v-if="checks.length" class="tbl">
          <thead><tr><th>{{ tt('scan.kind', '类型') }}</th><th>{{ tt('scan.tool', '工具') }}</th><th>{{ tt('scan.result', '结果') }}</th><th>{{ tt('scan.reasonLabel', '原因') }}</th><th>{{ tt('scan.detail', '详情') }}</th></tr></thead>
          <tbody>
            <tr v-for="(c, i) in checks" :key="i" :class="{ 'row-warn': c.severity === 'warn' && c.ok !== false }">
              <td>{{ c.kind }}</td>
              <td>{{ c.tool }} {{ c.toolVersion || '' }}</td>
              <td :class="c.ok ? (c.severity === 'warn' ? 'warn' : 'ok') : 'bad'">
                {{ c.ok ? (c.severity === 'warn' ? '⚠' : '✓') : '✗' }}
              </td>
              <td class="muted">{{ c.reasonCode ? reasonText(String(c.reasonCode)) : '' }}</td>
              <td class="muted">{{ c.detail }}</td>
            </tr>
          </tbody>
        </table>
        <EmptyState v-else :title="tt('scan.noFindings', '无发现')" />
      </section>

      <section v-else-if="tab === 'security'" class="scan__sec">
        <div v-for="(sc, i) in scanners" :key="i" class="scan__scanner">
          <b>{{ sc.tool }}</b> {{ sc.version || '' }}
          <ul v-if="Array.isArray(sc.findings) && sc.findings.length">
            <li v-for="(f, fi) in sc.findings" :key="fi" :class="`sev-${f.severity}`">[{{ f.severity }}] {{ f.message }} <span class="muted">{{ f.path }}</span></li>
          </ul>
          <span v-else class="muted">{{ tt('scan.noFindings', '无发现') }}</span>
        </div>
        <EmptyState v-if="!scanners.length" :title="tt('scan.noFindings', '无发现')" />
      </section>

      <section v-else-if="tab === 'files'" class="scan__sec">
        <table v-if="files.length" class="tbl">
          <thead><tr><th>{{ tt('scan.path', '路径') }}</th><th>{{ tt('scan.size', '大小') }}</th><th>{{ tt('scan.format', '格式') }}</th><th>{{ tt('scan.statusLabel', '状态') }}</th></tr></thead>
          <tbody>
            <tr v-for="(f, i) in files" :key="i">
              <td class="mono">{{ f.path }}</td>
              <td>{{ formatBytes(Number(f.size || 0)) }}</td>
              <td>{{ f.format }}</td>
              <td>{{ f.status }}</td>
            </tr>
          </tbody>
        </table>
        <EmptyState v-else :title="tt('scan.noFindings', '无发现')" />
      </section>

      <!-- 报告 / SBOM / 溯源 -->
      <section v-else-if="['report', 'sbom', 'provenance'].includes(tab)" class="scan__sec">
        <div class="scan__toolbar">
          <button class="link" type="button" @click="viewRaw(tab)">{{ tt('scan.viewRaw', '查看原文') }}</button>
          <button class="link" type="button" @click="downloadRaw(rawName(tab === 'report' ? detail.reportUri : tab === 'sbom' ? detail.sbomUri : detail.provenanceUri))">{{ tt('scan.download', '下载') }}</button>
          <button class="link" type="button" @click="copyJson(tab)">{{ tt('common.copy', '复制') }}</button>
        </div>
        <div v-if="jsonLoading[tab]" class="muted">{{ tt('common.loading', '加载中...') }}</div>
        <JsonTable v-else-if="jsonData[tab]" :data="jsonData[tab]" />
        <EmptyState v-else :title="tt('scan.noFindings', '无内容')" />
      </section>

      <section v-else-if="tab === 'events'" class="scan__sec">
        <ScanTimeline v-if="events.length" :events="(events as unknown as ScanEvent[])" />
        <EmptyState v-else :title="tt('scan.noFindings', '无内容')" />
      </section>

      <StatusHint
        v-if="detail.status === 'failed'"
        plain
        tone="danger"
        :message="tt('scan.failedHint', '扫描未通过，详情见阶段与校验')"
      />
    </div>

    <FilePreviewDialog
      v-model:visible="rawVisible"
      :files="rawFiles"
      :loader="rawLoader"
      :start-index="0"
    />
  </Modal>
</template>

<style scoped>
.scan { display: flex; flex-direction: column; gap: var(--space-3); }
.reasons { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); }
.reasons__item { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); padding: var(--space-1) var(--space-2); border-radius: var(--radius-sm); background: var(--bg-muted); }
.reasons__item.sev-high, .reasons__item.sev-error { background: var(--color-danger-soft); color: var(--color-danger); }
.reasons__item.sev-medium { background: var(--color-warning-soft); color: var(--color-warning); }
.reasons__code { font-weight: 600; }
.reasons__path { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); }
.ack-note { flex: 1; min-width: 160px; height: var(--control-height); padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.errbar { display: flex; gap: var(--space-2); align-items: flex-start; padding: var(--space-2) var(--space-3); border: 1px solid var(--color-danger); border-radius: var(--radius-md); background: var(--color-danger-soft); }
.errbar__icon { color: var(--color-danger); margin-top: 2px; flex: none; }
.errbar__body { flex: 1; display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.errbar__title { font-weight: var(--fw-medium); color: var(--color-danger); font-size: var(--fs-small); }
.errbar__msg { font-size: var(--fs-small); color: var(--text-primary); word-break: break-word; }
.errbar__meta { font-size: var(--fs-small); display: flex; align-items: center; gap: 4px; }
.errbar__suggest { display: flex; align-items: center; gap: 4px; font-size: var(--fs-small); color: var(--color-warning); }
.scan__actions { display: flex; flex-wrap: wrap; gap: var(--space-2); }
.actbtn { border: 1px solid var(--border); background: var(--bg-surface, transparent); color: var(--text-primary); border-radius: var(--radius-sm); padding: 4px var(--space-3); cursor: pointer; font-size: var(--fs-small); }
.actbtn:hover { border-color: var(--color-primary); color: var(--color-primary); }
.actbtn--danger { color: var(--color-danger); border-color: var(--color-danger); }
.actbtn:disabled { opacity: 0.6; cursor: not-allowed; }
.scan__sum { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); font-size: var(--fs-small); color: var(--text-secondary); }
.scan__export { margin-inline-start: auto; }
.scan__caps { display: flex; flex-wrap: wrap; gap: var(--space-4); font-size: var(--fs-small); }
.tabs { display: flex; flex-wrap: wrap; gap: var(--space-1); border-bottom: 1px solid var(--border); }
.tabs__item { border: none; background: transparent; color: var(--text-secondary); cursor: pointer; padding: var(--space-2) var(--space-3); border-bottom: 2px solid transparent; }
.tabs__item.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); font-weight: var(--fw-medium); }
.scan__sec { min-height: 120px; }
.scan__toolbar { display: flex; gap: var(--space-4); margin-bottom: var(--space-2); }
.stages { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--space-2); }
.stage { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-2); font-size: var(--fs-small); border-inline-start: 3px solid var(--color-neutral); padding-inline-start: var(--space-2); }
.stage.tone-success { border-inline-start-color: var(--color-success); }
.stage.tone-danger { border-inline-start-color: var(--color-danger); }
.stage.tone-warning { border-inline-start-color: var(--color-warning); }
.stage.tone-info { border-inline-start-color: var(--color-info); }
.stage.tone-success .stage__icon { color: var(--color-success); }
.stage.tone-danger .stage__icon { color: var(--color-danger); }
.stage.tone-warning .stage__icon { color: var(--color-warning); }
.stage__name { font-weight: var(--fw-medium); color: var(--text-primary); min-width: 96px; }
.stage__status { color: var(--text-secondary); }
.stage__reason { color: var(--color-warning); }
.stage__detail { flex-basis: 100%; }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl th, .tbl td { text-align: start; padding: 4px var(--space-2); border-bottom: 1px dashed var(--border); }
.tbl th { background: var(--bg-header, var(--bg-muted)); border-bottom: 1px solid var(--border); }
.tbl tbody tr:nth-child(even) { background: var(--bg-row-hover, transparent); }
.tbl .ok { color: var(--color-success); }
.tbl .bad { color: var(--color-danger); }
.tbl .warn { color: var(--color-warning); }
.tbl tbody tr.row-warn { background: var(--color-warning-soft); }
.scan__scanner { font-size: var(--fs-small); margin-bottom: var(--space-2); }
.scan__scanner ul { margin: var(--space-1) 0 0; padding-inline-start: var(--space-4); }
.sev-high, .sev-medium { color: var(--color-danger); }
.sev-low { color: var(--color-warning); }
.events { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--space-1); }
.event { display: flex; flex-wrap: wrap; gap: var(--space-2); font-size: var(--fs-small); }
.event__name { color: var(--text-primary); font-weight: var(--fw-medium); }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.muted { color: var(--text-tertiary); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; }
</style>
