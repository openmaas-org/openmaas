<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * DatasetDetailView 数据集详情 —— 对照数据集规划 第 4 步（结构参考基座模型详情 §2.3）
 *
 * 状态卡 + 基本信息/最近导入 + 存储校验 + 可折叠版本列表 + 可折叠导入记录。
 */
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { PhArrowsClockwise, PhArrowCounterClockwise, PhArrowLeft, PhCaretDown, PhCheckCircle, PhEye, PhPause, PhPencil, PhPlay, PhPlusCircle, PhProhibit, PhScales, PhTrash, PhUploadSimple, PhFolderOpen, PhX } from '@phosphor-icons/vue'
import {
  ConfirmDialog,
  CopyButton,
  DataTable,
  DetailTabs,
  EmptyState,
  ErrorState,
  FileBrowser,
  InfoHint,
  PageHeader,
  PullProgress,
  RecordNav,
  SkeletonBlock,
  StatusChip,
  StatusTag
} from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { usePolling } from '@/composables/usePolling'
import { useEventStream } from '@/composables/useEventStream'
import { useProgressRate } from '@/composables/useProgressRate'
import { useRecordNav } from '@/composables/useRecordNav'
import { useBackToList } from '@/composables/useBackToList'
import ImportDialog from './ImportDialog.vue'
import UploadFilesDialog from './UploadFilesDialog.vue'
import EditDatasetMetadataDialog from './EditDatasetMetadataDialog.vue'
import { listDatasetTree } from '@/api/datasets'
import DatasetScanPanel from '@/components/dataset/DatasetScanPanel.vue'
import DatasetScanDialog from '@/components/dataset/DatasetScanDialog.vue'
import DatasetTransformDialog from '@/components/dataset/DatasetTransformDialog.vue'
import DatasetSearchPanel from '@/components/dataset/DatasetSearchPanel.vue'
import DatasetSubsetsTab from '@/components/dataset/DatasetSubsetsTab.vue'
import DatasetLineageTab from '@/components/dataset/DatasetLineageTab.vue'
import { datasetFileLoader, datasetFileUrlLoader, datasetArchiveLoader, datasetParquetLoader } from '@/api/filePreview'
import {
  cancelDatasetImport,
  createNextDatasetVersion,
  deleteDataset,
  getDataset,
  listDatasetImports,
  listDatasetVersions,
  listDatasets,
  pauseDatasetImport,
  resumeDatasetImport,
  validateDataset,
  withdrawDataset,
  restoreDataset,
  getTrainingVersionSummary,
  type TrainingVersionSummary
} from '@/api/datasets'
import {
  canAppendFiles,
  canNewVersion,
  canValidate
} from '@/utils/datasetLifecycle'
import type { Dataset, DatasetImportTask, DatasetStatus, DatasetVersion } from '@/api/types'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { avgEtaSeconds, avgRateBps, freshBytes } from '@/utils/pullRate'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatBytes, formatNumber, formatDate } = useLocale()
const progressRate = useProgressRate()

const id = computed(() => String(route.params.id))
const dataset = ref<Dataset | null>(null)
const versions = ref<DatasetVersion[]>([])
const imports = ref<DatasetImportTask[]>([])

// SSE：导入状态局部更新（SSE 主，轮询兜底）
const stream = useEventStream(['dataset-import'], (e) => {
  const d = e.data as Record<string, unknown>
  const t = imports.value.find((x) => String(x.id) === String(d.id))
  if (t) {
    if (typeof d.status === 'string') (t as unknown as Record<string, unknown>).status = d.status
    if (typeof d.progress === 'number') (t as unknown as Record<string, unknown>).progress = d.progress
    if (d.downloadedBytes != null) (t as unknown as Record<string, unknown>).downloadedBytes = Number(d.downloadedBytes)
    if (d.totalBytes != null) (t as unknown as Record<string, unknown>).totalBytes = Number(d.totalBytes)
    if (d.reusedBytes != null) (t as unknown as Record<string, unknown>).reusedBytes = Number(d.reusedBytes)
    if (d.completedFiles != null) (t as unknown as Record<string, unknown>).completedFiles = Number(d.completedFiles)
    if (d.totalFiles != null) (t as unknown as Record<string, unknown>).totalFiles = Number(d.totalFiles)
  }
  if (dataset.value && String(d.datasetId) === dataset.value.id && typeof d.status === 'string') {
    // 导入终态影响数据集状态：静默触发一次拉取
    if (['succeeded', 'failed', 'cancelled'].includes(String(d.status))) void load(true)
  }
})
const loading = ref(true)
const failed = ref(false)
const versionsLoading = ref(false)
const versionsExpanded = ref(true)
const importsExpanded = ref(false)

const importVisible = ref(false)
const confirmVisible = ref(false)
const withdrawVisible = ref(false)
const restoreVisible = ref(false)
const appendVisible = ref(false)
/** 操作进行中（防重复点击）。 */
const actionBusy = ref(false)
const tvSummary = ref<TrainingVersionSummary | null>(null)
const tvSummaryLoading = ref(false)
/** 文件预览区折叠（记忆偏好，默认展开）。 */
const previewExpanded = ref(readPreviewExpanded())
function readPreviewExpanded(): boolean {
  try {
    return localStorage.getItem('maas.dataset.previewExpanded') !== '0'
  } catch {
    return true
  }
}
function togglePreview(): void {
  previewExpanded.value = !previewExpanded.value
  try {
    localStorage.setItem('maas.dataset.previewExpanded', previewExpanded.value ? '1' : '0')
  } catch { /* ignore */ }
}

/** 派生处理：按钮 + 最近任务（SSE 实时）。 */
const transformVisible = ref(false)

// Tab 状态：深链 ?tab= 优先 → localStorage maas.dataset.tab → 默认 overview；滚动位置恢复。
type DatasetTab = 'overview' | 'scan' | 'subsets' | 'lineage'
const DATASET_TABS: DatasetTab[] = ['overview', 'scan', 'subsets', 'lineage']
const TAB_KEY = 'maas.dataset.tab'
function readTab(): DatasetTab {
  const q = route.query.tab
  if (typeof q === 'string' && (DATASET_TABS as string[]).includes(q)) return q as DatasetTab
  try {
    const v = localStorage.getItem(TAB_KEY)
    if (v && (DATASET_TABS as string[]).includes(v)) return v as DatasetTab
  } catch { /* ignore */ }
  return 'overview'
}
const tab = ref<DatasetTab>(readTab())
const tabScroll: Partial<Record<DatasetTab, number>> = {}
function setTab(next: DatasetTab): void {
  tabScroll[tab.value] = window.scrollY
  tab.value = next
  try { localStorage.setItem(TAB_KEY, next) } catch { /* ignore */ }
  const query: LocationQueryRaw = { ...route.query }
  if (next === 'overview') delete query.tab
  else query.tab = next
  void router.replace({ query })
  void nextTick(() => window.scrollTo(0, tabScroll[next] ?? 0))
}
watch(() => route.query.tab, (q) => {
  if (typeof q === 'string' && (DATASET_TABS as string[]).includes(q) && q !== tab.value) {
    tab.value = q as DatasetTab
  }
})
const tabItems = computed(() => [
  { key: 'overview', label: tt('dataset.tab.overview', '概览') },
  { key: 'scan', label: tt('dataset.tab.scan', '扫描分析') },
  { key: 'subsets', label: tt('dataset.tab.subsets', '数据子集') },
  { key: 'lineage', label: tt('dataset.tab.lineage', '派生版本') }
])
const tabModel = computed<string>({ get: () => tab.value, set: (v) => setTab(v as DatasetTab) })
const scanDetailVisible = ref(false)
const editMetadataVisible = ref(false)
function openDerive(): void { transformVisible.value = true }

/** 上下翻页：沿用列表过滤/分页上下文（query: lp/ls/lk）。 */
const goBack = useBackToList('/datasets')
const nav = useRecordNav<Dataset>({
  id: () => id.value,
  basePath: '/datasets',
  getId: (it) => String(it.id),
  fetchPage: (ctx) => listDatasets({
    page: ctx.page,
    size: ctx.size,
    keyword: ctx.keyword,
    status: (route.query.lst as DatasetStatus) || undefined,
    dataType: (route.query.ldt as string) || undefined,
    purpose: (route.query.lpu as string) || undefined,
    source: (route.query.lsrc as string) || undefined,
    latestOnly: route.query.lv === 'grouped'
  })
})

const versionColumns: ColumnDef<DatasetVersion>[] = [
  { key: 'version', label: tt('datasetDetail.version', '版本'), width: 100, align: 'center' },
  { key: 'status', label: tt('common.status', '状态'), width: 120, align: 'center' },
  { key: 'sampleCount', label: tt('dataset.sampleCount', '样本数'), width: 120, align: 'right', formatter: (v) => formatNumber(Number(v)) },
  { key: 'fileCount', label: tt('datasetDetail.fileCount', '文件数'), width: 100, align: 'right', formatter: (v) => (v == null ? '—' : String(v)) },
  { key: 'sizeBytes', label: tt('baseModel.size', '大小'), width: 120, align: 'right', formatter: (v) => formatBytes(Number(v)) },
  { key: 'importedAt', label: tt('datasetDetail.importedAt', '导入时间'), width: 140, align: 'center', formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 110, align: 'right' }
]

/** ISO 时间 → `YYYY-MM-DD HH:MM:SS`（去毫秒与时区）。 */
function shortDateTime(iso?: string): string {
  if (!iso) return '—'
  const d = new Date(iso)
  const p = (n: number): string => String(n).padStart(2, '0')
  if (Number.isNaN(d.getTime())) return String(iso).replace('T', ' ').slice(0, 19)
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

const statusConclusion = computed(() => {
  switch (dataset.value?.status) {
    case 'ready':
      return { text: tt('datasetDetail.usable', '可用于训练/评估'), tone: 'success' }
    case 'syncing':
      return { text: tt('datasetDetail.importing', '正在导入…'), tone: 'info' }
    case 'failed':
      return { text: tt('datasetDetail.failedAdvice', '上次导入失败，请重试'), tone: 'danger' }
    case 'archived':
      return { text: tt('datasetDetail.archivedAdvice', '此数据集已归档，无法使用'), tone: 'neutral' }
    default:
      return { text: tt('datasetDetail.notImported', '尚未导入，请先导入'), tone: 'neutral' }
  }
})

async function load(silent = false): Promise<void> {
  if (!silent) {
    loading.value = true
    failed.value = false
  }
  try {
    dataset.value = await getDataset(id.value)
    if (dataset.value.purpose === 'training') {
      void loadTrainingVersionSummary()
    } else {
      tvSummary.value = null
    }
  } catch (e) {
    if (!silent) {
      failed.value = true
      toast.error((e as Error).message)
    }
  } finally {
    if (!silent) loading.value = false
    polling.sync()
  }
}

/** 训练版本摘要：integrity/split/leakage/recipe。 */
async function loadTrainingVersionSummary(): Promise<void> {
  if (!dataset.value || dataset.value.purpose !== 'training') {
    tvSummary.value = null
    return
  }
  tvSummaryLoading.value = true
  try {
    tvSummary.value = await getTrainingVersionSummary(dataset.value.id)
  } catch {
    tvSummary.value = null
  } finally {
    tvSummaryLoading.value = false
  }
}

/** 导入中（syncing）或存在进行中导入任务时 3s 轮询。
 *  导入任务有 SSE 推送，故 SSE 连通时仅靠 SSE；但「重新校验」无 SSE 事件，
 *  故 syncing 且无进行中导入（即校验中）时始终轮询，保证校验完成能自动刷新。 */
const polling = usePolling(
  () => Promise.all([load(true), loadImports()]).then(() => undefined),
  () => dataset.value?.status === 'syncing'
    && (hasActiveImport.value ? !stream.connected.value : true),
  3000
)

async function loadVersions(name: string): Promise<void> {
  versionsLoading.value = true
  try {
    versions.value = await listDatasetVersions(name)
  } catch {
    versions.value = []
  } finally {
    versionsLoading.value = false
  }
}

async function loadImports(): Promise<void> {
  try {
    const res = await listDatasetImports(id.value, { page: 1, size: 20 })
    imports.value = res.items
    // 采样进行中导入的已传字节 + 均值兜底（速率/剩余）
    const active = res.items.find((t) => t.status === 'running' || t.status === 'pending')
    if (active) {
      progressRate.track(active.id, freshBytes(active.downloadedBytes, active.reusedBytes))
      avgRate.value = avgRateBps(active.downloadedBytes, active.reusedBytes, active.startedAt)
      avgEta.value = avgEtaSeconds(active.downloadedBytes, active.totalBytes, active.reusedBytes, active.startedAt)
    } else {
      avgRate.value = null
      avgEta.value = null
    }
  } catch {
    imports.value = []
  }
}

/** 最近一次导入任务（列表首条，创建时间倒序）。 */
const latestImport = computed<DatasetImportTask | undefined>(() => imports.value[0])

/** 最近导入完成时间：优先任务完成/开始时间，最后才回退更新时间。 */
const importTime = computed(() => latestImport.value?.finishedAt
  || latestImport.value?.startedAt
  || dataset.value?.updatedAt)

/** 文件数：优先数据集字段，其次最近导入任务。 */
const fileCount = computed(() => dataset.value?.fileCount ?? latestImport.value?.totalFiles)

/** 任务类型展示。 */
const taskTypeLabel = computed(() => dataset.value?.taskType
  ? tt(`taskType.${dataset.value.taskType}`, dataset.value.taskType) : tt('common.notSet', '未设置'))

/** 数据用途展示。 */
const purposeLabel = computed(() => dataset.value?.purpose
  ? tt(`datasetPurpose.${dataset.value.purpose === 'test-fixture' ? 'testFixture' : dataset.value.purpose}`, dataset.value.purpose)
  : tt('common.notSet', '未设置'))

/** 发布状态展示。 */
const releaseStatusLabel = computed(() => {
  const value = dataset.value?.releaseStatus || 'draft'
  return tt(`releaseStatus.${value}`, ({ draft: '草稿', published: '已发布', withdrawn: '已撤回' } as Record<string, string>)[value] || value)
})

/** 扫描处置展示。 */
const scanDispositionLabel = computed(() => {
  const value = dataset.value?.scanDisposition
  if (!value) return tt('common.notSet', '未设置')
  return tt(`scanDisposition.${value}`, ({ allow: '允许', warn: '警告', block: '阻断' } as Record<string, string>)[value] || value)
})

/** 许可证文本；空值明确提示未声明。 */
const licenseText = computed(() => {
  const value = dataset.value?.license
  if (!value) return tt('datasetDetail.licenseUndeclared', '未声明')
  const normalized = value.trim()
  const known: Record<string, string> = {
    'cc-by-4.0': 'CC BY 4.0',
    'cc-by-sa-4.0': 'CC BY-SA 4.0',
    'apache-2.0': 'Apache-2.0',
    mit: 'MIT'
  }
  return known[normalized.toLowerCase()] || normalized
})

/** 来源仓库链接（仅对可识别来源提供）。 */
const repoUrl = computed(() => {
  if (!dataset.value?.repoId) return ''
  if (dataset.value.source === 'modelscope') return `https://modelscope.cn/datasets/${dataset.value.repoId}`
  if (dataset.value.source === 'huggingface') return `https://huggingface.co/datasets/${dataset.value.repoId}`
  return ''
})

/** 标签解释，避免直接暴露 spike/sft 等内部术语。 */
function tagHint(tag: string): string {
  return ({
    spike: tt('datasetDetail.tag.spike', '内部验证标记，不代表数据质量或业务用途'),
    sft: tt('datasetDetail.tag.sft', '监督微调任务类型'),
    alpaca: tt('datasetDetail.tag.alpaca', 'Alpaca 指令微调数据格式')
  } as Record<string, string>)[tag.toLowerCase()] || tt('datasetDetail.tag.custom', '自定义数据集标签')
}

/** 最近导入任务状态 → 色调（用于强调面板左边框，与状态语义一致）。 */
const importTone = computed(() => {
  switch (latestImport.value?.status) {
    case 'running':
    case 'pending':
      return 'primary'
    case 'succeeded':
      return 'success'
    case 'paused':
      return 'warning'
    case 'failed':
    case 'abandoned':
      return 'danger'
    default:
      return 'neutral'
  }
})

/** 均值速率兜底（不依赖多点采样）。 */
const avgRate = ref<number | null>(null)
const avgEta = ref<number | null>(null)

/** 有效速率/剩余：EWMA 采样优先，均值兜底。 */
const effectiveRate = computed(() =>
  latestImport.value ? progressRate.rateOf(latestImport.value.id) ?? avgRate.value : null
)
const effectiveEta = computed(() =>
  latestImport.value
    ? progressRate.etaOf(latestImport.value.id, latestImport.value.totalBytes || 0) ?? avgEta.value
    : null
)

/** 导入相关（pending/running）时轮询。 */
const hasActiveImport = computed(() =>
  imports.value.some((t) => t.status === 'pending' || t.status === 'running')
)

async function onCancelImport(taskId: string): Promise<void> {
  try {
    await cancelDatasetImport(taskId)
    toast.success(tt('pullTask.cancelled', '任务已取消'))
    await Promise.all([load(true), loadImports()])
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 暂停最近导入（保留断点，可恢复续传）。 */
async function onPauseImport(taskId: string): Promise<void> {
  if (actionBusy.value) return
  actionBusy.value = true
  try {
    await pauseDatasetImport(taskId)
    toast.success(tt('dataset.importPaused', '已暂停导入'))
    await Promise.all([load(true), loadImports()])
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = false
  }
}

/** 恢复最近导入（断点续传）。 */
async function onResumeImport(taskId: string): Promise<void> {
  if (actionBusy.value) return
  actionBusy.value = true
  try {
    await resumeDatasetImport(taskId)
    toast.success(tt('dataset.importResumed', '已恢复导入'))
    await Promise.all([load(true), loadImports()])
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = false
  }
}

const importColumns: ColumnDef<DatasetImportTask>[] = [
  { key: 'id', label: tt('pullTask.taskId', '任务ID'), width: 200 },
  { key: 'status', label: tt('common.status', '状态'), width: 120 },
  { key: 'progress', label: tt('common.progress', '进度'), width: 280 },
  { key: 'createdAt', label: tt('pullTask.startedAt', '开始时间'), width: 170, formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 100, align: 'right' }
]

function onImportSuccess(): void {
  importVisible.value = false
  toast.success(tt('dataset.importCreated', '导入任务已创建'))
  void load()
}

/** 追加完成后刷新。 */
function onAppendSuccess(): void {
  appendVisible.value = false
  toast.success(tt('dataset.appendDone', '追加完成'))
  void Promise.all([load(true), loadImports()])
}

async function onWithdraw(): Promise<void> {
  if (!dataset.value || actionBusy.value) return
  actionBusy.value = true
  try {
    await withdrawDataset(dataset.value.id, 'withdrawn by user')
    withdrawVisible.value = false
    toast.success(tt('dataset.withdrawn', '已撤回'))
    await load(true)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = false
  }
}

async function onRestore(): Promise<void> {
  if (!dataset.value || actionBusy.value) return
  actionBusy.value = true
  try {
    await restoreDataset(dataset.value.id)
    restoreVisible.value = false
    toast.success(tt('dataset.restored', '已恢复'))
    await load(true)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = false
  }
}

async function onDelete(): Promise<void> {
  const nextId = nav.next.value?.id
  confirmVisible.value = false
  try {
    await deleteDataset(id.value)
    toast.success(tt('common.delete', '删除') + ' OK')
    // 下一条 → 无下一条取第一条 → 都无则回列表（保留列表分页上下文）
    if (nextId) {
      void router.push({ path: `/datasets/${nextId}`, query: route.query })
      return
    }
    try {
      const first = await listDatasets({ page: 1, size: 1 })
      const target = first.items.find((d) => d.id !== id.value)
      if (target) {
        void router.push(`/datasets/${target.id}`)
        return
      }
    } catch {
      // 忽略：回退到列表
    }
    void router.push('/datasets')
  } catch (e) {
    toast.error((e as Error).message)
    confirmVisible.value = false
  }
}

function openVersion(versionId: string): void {
  void router.push(`/datasets/${id.value}/versions/${versionId}`)
}

/** 校验存储产物。 */
async function onValidate(): Promise<void> {
  if (!dataset.value || actionBusy.value) return
  actionBusy.value = true
  try {
    await validateDataset(dataset.value.id)
    toast.success(tt('dataset.validateStarted', '已开始校验，稍后自动刷新'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = false
  }
}

/** 新建下一版本并跳转。 */
async function onNewVersion(): Promise<void> {
  if (!dataset.value || actionBusy.value) return
  actionBusy.value = true
  try {
    const created = await createNextDatasetVersion(dataset.value.id)
    toast.success(tt('dataset.versionCreated', '已创建新版本'))
    void router.push(`/datasets/${created.id}`)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = false
  }
}

onMounted(async () => {
  await load()
  // 版本列表与导入记录并行加载（互不依赖），缩短首屏等待
  if (dataset.value) {
    await Promise.all([loadVersions(dataset.value.name), loadImports()])
  }
})
</script>

<template>
  <div>
    <ErrorState v-if="failed && !loading" @retry="load" />

    <template v-else>
      <PageHeader
        two-row
        :title="dataset?.displayName || dataset?.name || '...'"
        :subtitle="dataset?.description || ''"
        :breadcrumb="[
          { label: tt('dataset.title', '数据集管理'), to: '/datasets' },
          { label: dataset?.displayName || dataset?.name || '' }
        ]"
      >
        <template #nav>
          <RecordNav icon-only direction="horizontal"
            :has-prev="!!nav.prev.value"
            :has-next="!!nav.next.value"
            @prev="nav.goPrev"
            @next="nav.goNext"
          />
          <button class="btn" type="button" @click="goBack()"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
        </template>
        <template #actions>
          <button class="btn btn--primary" type="button" :disabled="dataset?.status !== 'ready'"
            :title="dataset?.status === 'ready' ? '' : tt('datasetDetail.notReady', '数据集尚未就绪')"
            @click="router.push({ path: '/pipeline/new', query: { path: 'TRAIN_DEPLOY', datasetId: dataset?.id } })">
            {{ tt('dataset.trainPipeline', '用此数据集训练') }}
          </button>
          <button class="btn" type="button" @click="importVisible = true">
            <PhUploadSimple :size="16" />
            {{ tt('dataset.importNew', '导入新版本') }}
          </button>
          <span class="action-sep" aria-hidden="true"></span>
          <button class="btn" type="button" @click="editMetadataVisible = true"><PhPencil :size="15" />{{ tt('dataset.editMetadata', '编辑元数据') }}</button>
          <button v-if="dataset && canAppendFiles(dataset)" class="btn" type="button" @click="appendVisible = true"><PhUploadSimple :size="16" />{{ tt('dataset.appendFiles', '追加文件') }}</button>
          <button v-if="dataset && canValidate(dataset)" class="btn" type="button" :disabled="actionBusy" @click="onValidate"><PhCheckCircle :size="16" />{{ tt('dataset.validate', '校验') }}</button>
          <button v-if="dataset && canNewVersion(dataset)" class="btn" type="button" :disabled="actionBusy" @click="onNewVersion"><PhPlusCircle :size="16" />{{ tt('dataset.newVersion', '新建版本') }}</button>
          <span v-if="dataset?.status === 'ready' && (!dataset?.dataType || dataset?.dataType === 'text')" class="action-sep" aria-hidden="true"></span>
          <button v-if="dataset?.status === 'ready' && (!dataset?.dataType || dataset?.dataType === 'text')" class="btn" type="button"
            @click="router.push({ path: '/compress', query: { calibrationDatasetId: dataset.id } })">
            <PhScales :size="15" />{{ tt('compressQuality.useAsCalibration', '用于压缩校准') }}
          </button>
          <button v-if="dataset?.releaseStatus === 'released'" class="btn" type="button" :disabled="actionBusy" @click="withdrawVisible = true"><PhProhibit :size="16" />{{ tt('dataset.withdraw', '撤回') }}</button>
          <button v-if="dataset?.releaseStatus === 'withdrawn'" class="btn" type="button" :disabled="actionBusy" @click="restoreVisible = true"><PhArrowCounterClockwise :size="16" />{{ tt('dataset.restore', '恢复') }}</button>
          <span class="action-sep" aria-hidden="true"></span>
          <button class="btn btn--danger" type="button" @click="confirmVisible = true"><PhTrash :size="16" />{{ tt('common.delete', '删除') }}</button>
        </template>
      </PageHeader>

      <!-- 概览条（状态 + 关键指标 + 结论） -->
      <section class="overview-bar" :class="`tone-${statusConclusion.tone}`">
        <StatusTag v-if="dataset" :status="dataset.status" type="dataset" />
        <span class="overview-bar__sep" aria-hidden="true"></span>
        <span class="overview-bar__meta"><b>{{ tt('datasetDetail.dataType', '数据类型') }}</b> {{ tt(`dataType.${dataset?.dataType}`, dataset?.dataType || '-') }}</span>
        <span class="overview-bar__meta"><b>{{ tt('baseModel.size', '大小') }}</b> {{ formatBytes(dataset?.sizeBytes) }}</span>
        <span class="overview-bar__meta"><b>{{ tt('datasetDetail.version', '版本') }}</b> {{ versions.length }}</span>
        <span class="overview-bar__meta"><b>{{ tt('baseModel.updatedAt', '更新时间') }}</b> {{ formatDate(dataset?.updatedAt) }}</span>
        <span class="overview-bar__conclusion">{{ statusConclusion.text }}</span>
      </section>

      <section v-if="dataset?.purpose === 'training'" class="panel panel--full tv-panel">
        <h3 class="panel__title">{{ tt('datasetDetail.trainingVersion', '训练版本') }}</h3>
        <p v-if="tvSummaryLoading" class="muted">{{ tt('common.loading', '加载中…') }}</p>
        <template v-else-if="tvSummary">
          <div class="tv-chips">
            <span class="tv-chip" :class="{ 'tv-chip--warn': tvSummary.integrity !== 'verified' }">
              manifest {{ tvSummary.integrity }}
            </span>
            <span v-for="(split, name) in tvSummary.splits" :key="name" class="tv-chip">
              {{ name }} · {{ split.rowCount ?? '-' }}
            </span>
            <span v-if="tvSummary.leakage?.length" class="tv-chip tv-chip--warn">
              {{ tt('datasetDetail.leakageFiles', '重复文件') }} · {{ tvSummary.leakage.length }}
            </span>
            <span v-if="(tvSummary.rowLeakage?.rowCount ?? 0) > 0" class="tv-chip tv-chip--warn">
              {{ tt('datasetDetail.leakageRows', '重复行') }} · {{ tvSummary.rowLeakage?.rowCount }}
            </span>
            <span v-if="tvSummary.recipe?.sourceDatasetId" class="tv-chip">
              {{ tt('datasetDetail.recipeSource', '来源') }} v{{ tvSummary.recipe.sourceVersion }}
              · {{ tvSummary.recipe.subsetIds ? tt('datasetDetail.recipeSubsets', '子集配方') : tt('datasetDetail.recipeRatio', '比例 split') }}
            </span>
          </div>
        </template>
        <p v-else class="muted">{{ tt('datasetDetail.trainingVersionUnavailable', '训练版本摘要不可用') }}</p>
      </section>

      <DetailTabs v-model="tabModel" :tabs="tabItems" sticky />

      <SkeletonBlock v-if="loading" class="panel" :lines="6" />
      <template v-else-if="tab === 'overview'">
      <div class="grid">
        <section class="panel">
          <h3 class="panel__title">{{ tt('datasetDetail.basicInfo', '基本信息') }}</h3>
          <dl class="kv kv--meta">
            <div><dt>{{ tt('datasetDetail.displayName', '显示名称') }}</dt><dd>{{ dataset?.displayName || '—' }}</dd></div>
            <div><dt>{{ tt('datasetDetail.name', '数据集名称') }}</dt><dd class="mono break">{{ dataset?.name || '—' }}</dd></div>
            <div><dt>{{ tt('common.source', '来源') }}<InfoHint text="数据来源平台；点击仓库 ID 可打开源站。" /></dt><dd>
              <a v-if="repoUrl" :href="repoUrl" target="_blank" rel="noreferrer">{{ tt(`datasetSource.${dataset?.source}`, dataset?.source || '-') }}</a>
              <span v-else>{{ tt(`datasetSource.${dataset?.source}`, dataset?.source || '-') }}</span>
            </dd></div>
            <div><dt>{{ tt('dataset.repoId', '仓库 ID') }}</dt><dd class="mono break">{{ dataset?.repoId || '—' }}</dd></div>
            <div><dt>{{ tt('datasetDetail.dataType', '数据类型') }}</dt><dd><StatusChip :label="tt(`dataType.${dataset?.dataType}`, dataset?.dataType || '-')" tone="info" /></dd></div>
            <div><dt>{{ tt('dataset.taskType', '任务类型') }}<InfoHint text="SFT 表示监督微调，DPO 表示偏好对齐，pretrain 表示预训练。" /></dt><dd>{{ taskTypeLabel }}</dd></div>
            <div><dt>{{ tt('dataset.purpose', '数据用途') }}<InfoHint text="数据在平台中的用途，例如训练、评测、校准或知识库。" /></dt><dd>{{ purposeLabel }}</dd></div>
            <div><dt>{{ tt('dataset.releaseStatus', '发布状态') }}<InfoHint text="仅影响数据集的发布/共享流程，不影响本地训练使用。" /></dt><dd>{{ releaseStatusLabel }}</dd></div>
            <div><dt>{{ tt('dataset.sampleCount', '样本数') }}</dt><dd>{{ formatNumber(dataset?.sampleCount) }}</dd></div>
            <div><dt>{{ tt('datasetDetail.fileCount', '文件数') }}</dt><dd>{{ fileCount ?? '—' }}</dd></div>
            <div><dt>{{ tt('datasetDetail.format', '文件格式') }}</dt><dd>{{ dataset?.format || '—' }}</dd></div>
            <div><dt>{{ tt('dataset.leakageGroup', '泄漏分组') }}<InfoHint text="用于避免训练集、验证集、测试集之间数据泄漏的分组标识。" /></dt><dd>{{ dataset?.leakageGroup || '—' }}</dd></div>
            <div class="kv__full"><dt>{{ tt('datasetDetail.license', '许可证') }}<InfoHint text="数据集许可证；影响训练、再分发和模型发布。" /></dt><dd class="license-text">{{ licenseText }}</dd></div>
          </dl>
          <dl class="kv kv--meta">
            <div><dt>{{ tt('dataset.scanDisposition', '扫描处置') }}<InfoHint text="扫描结果的安全处置建议：允许、警告或阻断。" /></dt><dd>{{ scanDispositionLabel }}</dd></div>
            <div><dt>{{ tt('dataset.frozenAt', '冻结时间') }}</dt><dd>{{ dataset?.frozenAt ? formatDate(dataset.frozenAt) : '—' }}</dd></div>
          </dl>
          <dl class="kv kv--time">
            <div><dt>{{ tt('common.createdAt', '创建时间') }}</dt><dd>{{ formatDate(dataset?.createdAt) }}</dd></div>
            <div><dt>{{ tt('datasetDetail.importedAt', '最近导入') }}</dt><dd>{{ formatDate(importTime) }}</dd></div>
          </dl>
          <p v-if="dataset?.description" class="description"><b>{{ tt('common.description', '描述') }}</b><span>{{ dataset.description }}</span></p>
          <div v-if="dataset?.tags?.length" class="tags-block">
            <b>{{ tt('datasetDetail.tags', '标签') }}</b>
            <span v-for="tag in dataset.tags" :key="tag" class="tag">{{ tag }}<InfoHint :text="tagHint(tag)" /></span>
          </div>
        </section>

        <section class="panel" :class="latestImport ? ['panel--accent', `tone-${importTone}`] : []">
          <h3 class="panel__title">{{ tt('datasetDetail.latestImport', '最近导入任务') }}</h3>
          <template v-if="latestImport">
            <div class="recent">
              <span class="mono">{{ latestImport.id }}</span>
              <StatusTag :status="latestImport.status" type="pull-task" />
            </div>
            <PullProgress
              :progress="latestImport.progress"
              :status="latestImport.status"
              :downloaded-bytes="latestImport.downloadedBytes"
              :total-bytes="latestImport.totalBytes"
              :reused-bytes="latestImport.reusedBytes"
              :completed-files="latestImport.completedFiles"
              :total-files="latestImport.totalFiles"
              :rate="effectiveRate"
              :eta="effectiveEta"
            />
            <p v-if="latestImport.status === 'failed' && latestImport.errorMessage" class="recent__error">{{ latestImport.errorMessage }}</p>
            <div class="recent__actions">
              <button
                v-if="latestImport.status === 'failed' || latestImport.status === 'abandoned' || latestImport.status === 'cancelled'"
                class="link link--primary"
                type="button"
                @click="importVisible = true"
              >
                <PhArrowsClockwise :size="14" /> {{ latestImport.status === 'failed' ? tt('baseModel.retry', '重试') : tt('baseModel.rerun', '重新运行') }}
              </button>
              <button
                v-if="latestImport.status === 'pending' || latestImport.status === 'running'"
                class="link link--muted"
                type="button"
                :disabled="actionBusy"
                @click="onPauseImport(latestImport.id)"
              >
                <PhPause :size="14" /> {{ tt('dataset.pauseImport', '暂停') }}
              </button>
              <button
                v-if="latestImport.status === 'paused'"
                class="link link--muted"
                type="button"
                :disabled="actionBusy"
                @click="onResumeImport(latestImport.id)"
              >
                <PhPlay :size="14" /> {{ tt('dataset.resumeImport', '恢复') }}
              </button>
              <span
                v-if="latestImport.status === 'pending' || latestImport.status === 'running'"
                class="actions-sep"
                aria-hidden="true"
              ></span>
              <button
                v-if="latestImport.status === 'pending' || latestImport.status === 'running'"
                class="link link--danger"
                type="button"
                :disabled="actionBusy"
                @click="onCancelImport(latestImport.id)"
              >
                <PhX :size="14" /> {{ tt('baseModel.cancel', '取消') }}
              </button>
            </div>
          </template>
          <EmptyState
            v-else
            :title="tt('datasetDetail.noImport', '暂无导入任务')"
            :description="tt('datasetDetail.noImportDesc', '点击导入新版本开始')"
            :action-text="tt('dataset.importNew', '导入新版本')"
            @action="importVisible = true"
          />
        </section>

        <section class="panel">
          <h3 class="panel__title">{{ tt('datasetDetail.storage', '存储与校验') }}</h3>
          <dl class="kv kv--rows">
            <div><dt>{{ tt('datasetDetail.storageUri', '存储地址') }}</dt><dd>
              <span class="mono break">{{ dataset?.storageUri || '-' }}</span>
              <CopyButton :text="dataset?.storageUri || ''" />
            </dd></div>
            <div><dt>{{ tt('baseModel.checksum', '校验和') }}</dt><dd>
              <span class="mono break">{{ dataset?.checksum || '-' }}</span>
              <CopyButton :text="dataset?.checksum || ''" />
            </dd></div>
            <div><dt>{{ tt('baseModel.size', '大小') }}</dt><dd>{{ formatBytes(dataset?.sizeBytes) }}</dd></div>
            <div><dt>{{ tt('common.updatedAt', '更新时间') }}</dt><dd>{{ formatDate(dataset?.updatedAt) }}</dd></div>
          </dl>
        </section>

        <section class="panel preview-cta">
          <button
            class="preview-cta__head"
            type="button"
            :aria-expanded="previewExpanded"
            @click="togglePreview"
          >
            <span class="preview-cta__icon"><PhFolderOpen :size="22" weight="fill" /></span>
            <div class="preview-cta__text">
              <h3 class="panel__title">{{ tt('preview.browseTitle', '文件预览') }}</h3>
              <p class="preview-cta__hint muted">
                {{ (dataset?.status === 'syncing' || hasActiveImport)
                  ? tt('preview.partialHint', '导入进行中，可预览已上传文件（自动刷新）')
                  : tt('preview.browseHint', '按目录浏览并预览文件内容，无需下载') }}
              </p>
            </div>
            <PhCaretDown class="preview-cta__caret" :class="{ 'is-open': previewExpanded }" :size="16" />
          </button>
          <div v-show="previewExpanded" class="preview-cta__body">
            <FileBrowser
              :fetch-tree="(p: string, sys?: boolean) => listDatasetTree(id, p, sys)"
              allow-system
              :loader="datasetFileLoader(id)"
              :url-loader="datasetFileUrlLoader(id)"
              :archive-loader="datasetArchiveLoader(id)"
              :parquet-loader="datasetParquetLoader(id)"
              :auto-refresh="dataset?.status === 'syncing' || hasActiveImport"
            />
          </div>
        </section>
      </div>

      <DatasetSearchPanel v-if="!loading" :dataset-id="id" />

      <!-- 版本列表 -->
      <section v-if="!loading" class="panel">
        <button class="panel__toggle" type="button" @click="versionsExpanded = !versionsExpanded">
          <PhCaretDown :size="14" :class="{ 'is-open': versionsExpanded }" />
          {{ tt('datasetDetail.versions', '版本列表') }}（{{ versions.length }}）
        </button>
        <div v-if="versionsExpanded" class="panel__body">
          <DataTable
            :columns="versionColumns"
            :rows="versions"
            :loading="versionsLoading"
            :empty-title="tt('datasetDetail.noVersions', '暂无版本')"
          >
            <template #cell-version="{ row }">
              <span class="mono">{{ row.version }}</span>
              <span v-if="row.isLatest" class="latest">latest</span>
            </template>
            <template #cell-status="{ value }">
              <StatusTag :status="String(value)" type="dataset" />
            </template>
            <template #cell-importedAt="{ row }">
              <span class="cell-time">{{ shortDateTime(row.importedAt) }}</span>
            </template>
            <template #cell-actions="{ row }">
              <div class="row-actions">
                <button class="link link--muted" type="button" @click="openVersion(row.id)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
              </div>
            </template>
          </DataTable>
        </div>
      </section>

      <!-- 导入记录 -->
      <section v-if="!loading" class="panel">
        <button class="panel__toggle" type="button" @click="importsExpanded = !importsExpanded">
          <PhCaretDown :size="14" :class="{ 'is-open': importsExpanded }" />
          {{ tt('datasetDetail.importRecords', '导入记录') }}（{{ imports.length }}）
        </button>
        <div v-if="importsExpanded" class="panel__body">
          <DataTable
            :columns="importColumns"
            :rows="imports"
            :empty-title="tt('datasetDetail.noImports', '暂无导入记录')"
          >
            <template #cell-status="{ value }">
              <StatusTag :status="String(value)" type="pull-task" />
            </template>
            <template #cell-progress="{ row }">
              <PullProgress
                compact
                :progress="row.progress"
                :status="row.status"
                :downloaded-bytes="row.downloadedBytes"
                :total-bytes="row.totalBytes"
                :reused-bytes="row.reusedBytes"
                :completed-files="row.completedFiles"
                :total-files="row.totalFiles"
                :rate="progressRate.rateOf(row.id)"
                :eta="progressRate.etaOf(row.id, row.totalBytes || 0)"
              />
            </template>
            <template #cell-actions="{ row }">
              <button
                v-if="row.status === 'pending' || row.status === 'running'"
                class="link link--danger"
                type="button"
                @click="onCancelImport(row.id)"
              >
                {{ tt('baseModel.cancel', '取消') }}
              </button>
            </template>
          </DataTable>
        </div>
      </section>
      </template>

      <template v-else-if="tab === 'scan'">
        <DatasetScanPanel :dataset-id="id" @open-detail="scanDetailVisible = true" />
      </template>

      <DatasetSubsetsTab v-else-if="tab === 'subsets'" :dataset-id="id" @derive="openDerive" />
      <DatasetLineageTab v-else :dataset-id="id" @derive="openDerive" />
    </template>

    <ImportDialog :visible="importVisible" :dataset="dataset" @close="importVisible = false" @success="onImportSuccess" />
    <EditDatasetMetadataDialog :visible="editMetadataVisible" :dataset="dataset" @close="editMetadataVisible = false" @success="(updated) => { dataset = updated; editMetadataVisible = false }" />
    <UploadFilesDialog :visible="appendVisible" :dataset="dataset" @close="appendVisible = false" @success="onAppendSuccess" />

    <DatasetTransformDialog v-model:visible="transformVisible" :dataset-id="id" />
    <DatasetScanDialog v-model:visible="scanDetailVisible" :dataset-id="id" />

    <ConfirmDialog
      v-model:visible="restoreVisible"
      :title="tt('dataset.restoreTitle', '恢复数据版本')"
      :message="tt('dataset.restoreConfirm', '确定恢复「{name}」？恢复后可再次用于新任务。', { name: dataset?.name || '' })"
      @confirm="onRestore"
    />
    <ConfirmDialog
      v-model:visible="withdrawVisible"
      :title="tt('dataset.withdrawTitle', '撤回数据版本')"
      :message="tt('dataset.withdrawConfirm', '确定撤回「{name}」？撤回后不可再用于新训练任务。', { name: dataset?.name || '' })"
      danger
      @confirm="onWithdraw"
    />
    <ConfirmDialog
      v-model:visible="confirmVisible"
      :title="tt('dataset.deleteTitle', '删除数据集')"
      :message="tt('dataset.deleteConfirm', '确定删除「{name}」？删除后不可恢复。', { name: dataset?.name || '' })"
      danger
      @confirm="onDelete"
    />
  </div>
</template>

<style scoped>
.tv-panel { margin-bottom: var(--space-4); }
.tv-chips { display: flex; flex-wrap: wrap; gap: var(--space-2); }
.tv-chip { display: inline-flex; align-items: center; padding: 4px 10px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); background: var(--bg-surface); }
.tv-chip--warn { border-color: rgba(245, 158, 11, 0.45); color: #f59e0b; }
.overview-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  margin-bottom: var(--space-4);
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-inline-start: 3px solid var(--color-neutral);
  border-radius: var(--radius-lg);
  font-size: var(--fs-small);
}
.overview-bar.tone-success { border-inline-start-color: var(--color-success); }
.overview-bar.tone-info { border-inline-start-color: var(--color-info); }
.overview-bar.tone-warning { border-inline-start-color: var(--color-warning); }
.overview-bar.tone-danger { border-inline-start-color: var(--color-danger); }
.overview-bar.tone-primary { border-inline-start-color: var(--color-primary); }
.overview-bar__sep { width: 1px; height: 16px; background: var(--border); }
.overview-bar__meta { color: var(--text-secondary); }
.overview-bar__meta b { color: var(--text-tertiary); font-weight: var(--fw-normal); margin-inline-end: var(--space-1); }
.overview-bar__conclusion { margin-inline-start: auto; font-weight: var(--fw-medium); color: var(--text-primary); }
.overview-bar.tone-success .overview-bar__conclusion { color: var(--color-success); }
.overview-bar.tone-info .overview-bar__conclusion { color: var(--color-info); }
.overview-bar.tone-warning .overview-bar__conclusion { color: var(--color-warning); }
.overview-bar.tone-danger .overview-bar__conclusion { color: var(--color-danger); }
.overview-bar.tone-primary .overview-bar__conclusion { color: var(--color-primary); }
.overview-bar.tone-neutral .overview-bar__conclusion { color: var(--text-secondary); }
.grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-4);
  margin-bottom: var(--space-4);
  align-items: stretch;
}
@media (max-width: 900px) {
  .grid {
    grid-template-columns: 1fr;
  }
}
.panel {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-5);
  margin-bottom: var(--space-4);
}
.tf-head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); }
.tf-actions { display: flex; gap: var(--space-3); }
.tf-status { display: flex; flex-wrap: wrap; gap: var(--space-3); font-size: var(--fs-small); margin: var(--space-2) 0 0; }
.tf-status .danger { color: var(--color-danger); }
.panel__title {
  margin: 0 0 var(--space-3);
  font-size: var(--fs-h3);
}
.panel--accent { border-inline-start: 3px solid var(--color-neutral); }
.panel--accent.tone-primary { border-inline-start-color: var(--color-primary); }
.panel--accent.tone-success { border-inline-start-color: var(--color-success); }
.panel--accent.tone-warning { border-inline-start-color: var(--color-warning); }
.panel--accent.tone-danger { border-inline-start-color: var(--color-danger); }
.panel--accent.tone-info { border-inline-start-color: var(--color-info); }
.kv {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: var(--space-2) var(--space-5);
  margin: 0;
}
.kv > div {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
  min-width: 0;
  border-bottom: 1px dashed var(--border);
  padding-bottom: var(--space-1);
}
.kv dt {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.kv dd {
  min-width: 0;
  margin: 0;
  color: var(--text-primary);
  overflow-wrap: anywhere;
  word-break: break-word;
  text-align: right;
}
.kv--meta { margin-bottom: var(--space-3); }
.kv--time { margin-top: var(--space-2); }
.kv__full {
  grid-column: 1 / -1;
  display: block !important;
}
.kv__full dt { display: flex; }
.kv__full dd { margin-top: var(--space-1); text-align: left; }
.license-text { white-space: normal; overflow-wrap: anywhere; word-break: break-word; }
.description { display: flex; gap: var(--space-2); margin: var(--space-3) 0 0; font-size: var(--fs-small); }
.description b { flex: none; color: var(--text-tertiary); font-weight: 500; }
.description span { min-width: 0; overflow-wrap: anywhere; }
.tags-block { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); margin-top: var(--space-3); font-size: var(--fs-small); }
.tags-block > b { color: var(--text-tertiary); font-weight: 500; }
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-mono);
}
.tags {
  display: flex;
  gap: var(--space-2);
  margin: var(--space-3) 0 0;
  flex-wrap: wrap;
}
.tag {
  padding: 1px 6px;
  border-radius: var(--radius-sm);
  background: var(--bg-muted);
  color: var(--text-secondary);
  font-size: var(--fs-small);
}
.recent {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}
.recent__error {
  margin: 0 0 var(--space-2);
  color: var(--color-danger);
  font-size: var(--fs-small);
  word-break: break-word;
}
.recent__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  margin-top: var(--space-3);
}
.recent__actions .link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: var(--fs-small);
}
.recent__actions .link svg { width: 13px; height: 13px; }
.actions-sep { width: 1px; height: 14px; background: var(--border); }
.recent__meta {
  font-size: var(--fs-small);
  margin: var(--space-2) 0 0;
}
.panel__toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  border: none;
  background: transparent;
  color: var(--text-primary);
  font-size: var(--fs-h3);
  cursor: pointer;
}
.panel__toggle svg {
  transition: transform var(--transition-fast);
}
.panel__toggle svg.is-open {
  transform: rotate(180deg);
}
.panel__body {
  margin-top: var(--space-3);
}
.latest {
  margin-inline-start: var(--space-2);
  padding: 0 4px;
  border-radius: var(--radius-sm);
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-size: 10px;
}
.link {
  border: none;
  background: none;
  color: var(--color-primary);
  cursor: pointer;
}
.btn {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  cursor: pointer;
}
.preview-cta {
  border-color: color-mix(in srgb, var(--color-primary) 45%, var(--border));
  background: color-mix(in srgb, var(--color-primary) 4%, var(--bg-surface));
}
.preview-cta__head {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  width: 100%;
  margin-bottom: 0;
  padding: 0;
  border: none;
  background: transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
}
.preview-cta__head[aria-expanded='true'] {
  margin-bottom: var(--space-4);
}
.preview-cta__text {
  flex: 1;
}
.preview-cta__caret {
  color: var(--text-tertiary);
  flex: none;
  transition: transform var(--transition-fast);
}
.preview-cta__caret.is-open {
  transform: rotate(180deg);
}
.preview-cta__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--color-primary) 14%, transparent);
  color: var(--color-primary);
  flex: none;
}
.preview-cta__text .panel__title {
  margin: 0;
}
.preview-cta__hint {
  margin: 4px 0 0;
  font-size: var(--fs-small);
  line-height: 1.5;
}
.btn--primary {
  background: var(--color-primary);
  border-color: var(--color-primary);
  color: var(--color-text-inverse);
}
.btn--danger {
  border-color: var(--color-danger);
  color: var(--color-danger);
}
.hidden-input {
  display: none;
}
.kv--rows {
  grid-template-columns: 1fr;
}
.kv--rows dd {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
}
.kv--rows dd .break {
  word-break: break-all;
  min-width: 0;
}
.cell-time { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
@media (max-width: 760px) {
  .kv, .kv--time { grid-template-columns: 1fr; }
  .kv > div { align-items: flex-start; }
  .kv dd { text-align: left; }
}
.row-actions { display: inline-flex; align-items: center; justify-content: flex-end; gap: var(--space-2); }
.row-actions .link { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); }
.row-actions .link svg { width: 13px; height: 13px; }
.action-sep { width: 1px; height: 22px; flex: none; background: var(--border); }
</style>
