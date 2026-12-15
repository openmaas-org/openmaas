<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * DatasetsView 数据集列表 —— 对照数据集规划 第 2 步
 *
 * 复用：PageHeader/SearchInput/FilterDropdown/DataTable/PaginationBar/EmptyState/ErrorState/ConfirmDialog/StatusTag/ProgressBar。
 * 状态/来源/数据类型筛选（后端仅支持 keyword/status/taskType，其余前端过滤）。
 */
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  PhArrowsClockwise,
  PhCheckCircle,
  PhEye,
  PhPause,
  PhPlay,
  PhPlus,
  PhTrash,
  PhUploadSimple,
  PhX
} from '@phosphor-icons/vue'
import {
  ConfirmDialog,
  DataTable,
  ErrorState,
  FilterDropdown,
  PageHeader,
  PullProgress,
  RefreshControl,
  PaginationBar,
  SearchInput,
  StatusTag
} from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { useProgressRate } from '@/composables/useProgressRate'
import { useEventStream } from '@/composables/useEventStream'
import { mergeById } from '@/utils/mergeRows'
import { announce } from '@/utils/announcer'
import { usePageSize } from '@/composables/usePageSize'
import { useAssistantContext } from '@/composables/useAssistantContext'
import { pageFacts } from '@/components/assistant/contextSchema'
import RegisterDatasetDialog from './RegisterDatasetDialog.vue'
import QuickImportDatasetDialog from './QuickImportDatasetDialog.vue'
import ImportDialog from './ImportDialog.vue'
import UploadFilesDialog from './UploadFilesDialog.vue'
import { deleteDataset, importDataset, listDatasets } from '@/api/datasets'
import {
  cancelDatasetImport,
  createNextDatasetVersion,
  pauseDatasetImport,
  resumeDatasetImport,
  validateDataset
} from '@/api/datasets'
import {
  canCancelImport as allowCancelImport,
  canAppendFiles as allowAppendFiles,
  canImport as allowImport,
  canNewVersion as allowNewVersion,
  canPauseImport as allowPauseImport,
  canResumeImport as allowResumeImport,
  canRetryImport as allowRetryImport,
  canValidate as allowValidate
} from '@/utils/datasetLifecycle'
import type { Dataset, DatasetStatus } from '@/api/types'
import type { ColumnDef, SortOrder } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { freshBytes } from '@/utils/pullRate'

const router = useRouter()
const toast = useToast()
const { formatBytes, formatNumber, formatDate } = useLocale()
const progressRate = useProgressRate()

const rows = ref<Dataset[]>([])
type DatasetViewMode = 'flat' | 'grouped'
const viewMode = ref<DatasetViewMode>(readViewMode())

function readViewMode(): DatasetViewMode {
  try {
    return localStorage.getItem('maas.dataset.viewMode') === 'grouped' ? 'grouped' : 'flat'
  } catch {
    return 'flat'
  }
}
function setViewMode(mode: DatasetViewMode): void {
  if (viewMode.value === mode) return
  viewMode.value = mode
  try { localStorage.setItem('maas.dataset.viewMode', mode) } catch { /* ignore */ }
  page.value = 1
  void fetchList()
}

// SSE 实时更新（轮询兜底）
const stream = useEventStream(['dataset-import'], (e) => {
  const d = e.data as Record<string, unknown>
  const row = rows.value.find((r) => r.id === String(d.datasetId))
  const t = row?.latestImportTask
  if (!t || String(t.id) !== String(d.id)) return
  const prev = t.status
  if (typeof d.status === 'string') t.status = d.status as typeof t.status
  if (prev !== t.status) announce(tt('common.announceStatus', '状态已更新：{status}', { status: String(t.status) }))
  if (typeof d.progress === 'number') t.progress = d.progress
  if (d.downloadedBytes != null) t.downloadedBytes = Number(d.downloadedBytes)
  if (d.totalBytes != null) t.totalBytes = Number(d.totalBytes)
  if (d.reusedBytes != null) t.reusedBytes = Number(d.reusedBytes)
  if (d.completedFiles != null) t.completedFiles = Number(d.completedFiles)
  if (d.totalFiles != null) t.totalFiles = Number(d.totalFiles)
  progressRate.track(t.id, freshBytes(t.downloadedBytes, t.reusedBytes), d.speedBps as number | undefined)
})
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('datasets', 10)
const loading = ref(false)
const failed = ref(false)

const keyword = ref('')
const dataType = ref<string | number | null>(null)
const purpose = ref<string | number | null>(null)
const status = ref<string | number | null>(null)
const source = ref<string | number | null>(null)
const selected = ref<Array<string | number>>([])
const sortBy = ref('')
const sortOrder = ref<SortOrder>(null)

const registerVisible = ref(false)
const quickImportVisible = ref(false)
const importVisible = ref(false)
const importTarget = ref<Dataset | null>(null)
const appendVisible = ref(false)
const appendTarget = ref<Dataset | null>(null)

const confirm = ref<{
  visible: boolean
  title: string
  message: string
  danger: boolean
  onConfirm: () => void
}>({ visible: false, title: '', message: '', danger: false, onConfirm: () => {} })

const dataTypeOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('dataType.text', '文本'), value: 'text' },
  { label: tt('dataType.multimodal', '多模态'), value: 'multimodal' },
  { label: tt('dataType.audio', '音频'), value: 'audio' },
  { label: tt('dataType.image', '图像'), value: 'image' },
  { label: tt('dataType.tabular', '表格'), value: 'tabular' },
  { label: tt('dataType.robot', '机器人'), value: 'robot' },
  { label: tt('dataType.other', '其他'), value: 'other' }
]
const purposeOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('datasetPurpose.calibration', '校准'), value: 'calibration' },
  { label: tt('datasetPurpose.golden', '金标'), value: 'golden' },
  { label: tt('datasetPurpose.fidelity', '保真评测'), value: 'fidelity' },
  { label: tt('datasetPurpose.knowledge', '知识库'), value: 'knowledge' },
  { label: tt('datasetPurpose.source', '源数据'), value: 'source' },
  { label: tt('datasetPurpose.regression', '回归'), value: 'regression' },
  { label: tt('datasetPurpose.safety', '安全'), value: 'safety' },
  { label: tt('datasetPurpose.training', '训练'), value: 'training' },
  { label: tt('datasetPurpose.testFixture', '测试夹具'), value: 'test-fixture' }
]
const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('datasetStatus.registered', '已注册'), value: 'registered' },
  { label: tt('datasetStatus.syncing', '导入中'), value: 'syncing' },
  { label: tt('datasetStatus.ready', '可用'), value: 'ready' },
  { label: tt('datasetStatus.failed', '导入失败'), value: 'failed' },
  { label: tt('datasetStatus.archived', '已归档'), value: 'archived' }
]
const sourceOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: 'HuggingFace', value: 'huggingface' },
  { label: 'ModelScope', value: 'modelscope' },
  { label: tt('datasetSource.local', '本地'), value: 'local' },
  { label: 'OSS', value: 'oss' }
]

const columns: ColumnDef<Dataset>[] = [
  { key: 'name', label: tt('dataset.name', '名称'), width: 240, fixed: 'left', sortable: true },
  { key: 'taskType', label: tt('dataset.taskType', '任务类型'), width: 96, align: 'center', sortable: true, formatter: (v) => (v ? tt(`taskType.${v}`, String(v)) : '—') },
  { key: 'purpose', label: tt('dataset.purpose', '数据用途'), width: 96, align: 'center', sortable: true, formatter: (v) => purposeLabel(v as string) },
  { key: 'source', label: tt('common.source', '来源'), width: 58, align: 'center' },
  { key: 'sizeBytes', label: tt('baseModel.size', '大小'), width: 90, align: 'right', sortable: true, formatter: (v) => formatBytes(Number(v)) },
  { key: 'sampleCount', label: tt('dataset.sampleCount', '样本数'), width: 72, align: 'center', sortable: true, formatter: (v) => (v == null ? '—' : formatNumber(Number(v))) },
  { key: 'status', label: tt('common.status', '状态'), width: 88, align: 'center', sortable: true },
  { key: 'latestImportTask', label: tt('dataset.latestImport', '最近导入'), width: 250, align: 'center' },
  { key: 'updatedAt', label: tt('baseModel.updatedAt', '更新时间'), width: 128, align: 'center', sortable: true, formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 333, fixed: 'right', align: 'right' }
]

/** 数据用途展示文案。 */
function purposeLabel(value?: string): string {
  if (!value) return '—'
  const key = value === 'test-fixture' ? 'testFixture' : value
  return tt(`datasetPurpose.${key}`, value)
}

/** 来源短徽标（HF/MS/LOCAL/OSS…）。 */
function sourceShort(source?: string): string {
  switch (source) {
    case 'huggingface': return 'HF'
    case 'modelscope': return 'MS'
    case 'local': return 'LOCAL'
    case 'host': return 'HOST'
    case 'oss': return 'OSS'
    case 'http': return 'HTTP'
    case 'sftp': return 'SFTP'
    default: return (source ?? '?').slice(0, 4).toUpperCase()
  }
}

/** 最近导入完整提示（列内单行 + 气泡）。 */
function importTitle(t: NonNullable<Dataset['latestImportTask']>): string {
  const parts = [`${formatBytes(t.downloadedBytes)} / ${formatBytes(t.totalBytes)}`]
  if (t.completedFiles != null && t.totalFiles != null) parts.push(`${t.completedFiles}/${t.totalFiles}`)
  if (t.reusedBytes) parts.push(tt('pullTask.reused', '含已存在 {size}', { size: formatBytes(t.reusedBytes) }))
  return parts.join(' · ')
}

const sortedRows = computed(() => {
  if (!sortBy.value || !sortOrder.value) return rows.value
  const dir = sortOrder.value === 'asc' ? 1 : -1
  return [...rows.value].sort((a, b) => {
    const av = a[sortBy.value as keyof Dataset] ?? ''
    const bv = b[sortBy.value as keyof Dataset] ?? ''
    return av > bv ? dir : -dir
  })
})

const datasetList = useResourceList({
  namespace: 'datasets:v2',
  keyParts: () => [page.value, size.value, keyword.value, status.value, dataType.value, purpose.value, source.value, viewMode.value].join('|'),
  fetch: async () => {
    const res = await listDatasets({
      page: page.value,
      size: size.value,
      keyword: keyword.value || undefined,
      status: (status.value as DatasetStatus) || undefined,
      dataType: dataType.value ? String(dataType.value) : undefined,
      purpose: purpose.value ? String(purpose.value) : undefined,
      source: source.value ? String(source.value) : undefined,
      latestOnly: viewMode.value === 'grouped'
    })
    return { items: res.items as Dataset[], total: res.total }
  },
  apply: (items, totalCount, silent) => {
    failed.value = false
    rows.value = silent ? mergeById(rows.value, items, (d) => d.id) : items
    total.value = totalCount
    // 采样进行中导入的已传字节，用于速率/剩余估算
    rows.value.forEach((d) => {
      const t = d.latestImportTask
      if (t && (t.status === 'running' || t.status === 'pending')) {
        progressRate.track(t.id, freshBytes(t.downloadedBytes, t.reusedBytes))
      }
    })
    if (!silent) selected.value = []
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (v) => { loading.value = v },
  onError: (e) => { failed.value = true; toast.error((e as Error).message) }
})
const fetchList = (silent = false, manual = false) => datasetList.refresh(silent, manual)

const auto = useAutoRefresh({
  key: 'datasets',
  fetch: (silent) => fetchList(silent),
  defaultInterval: 10,
  // 校验中(syncing 且无进行中导入)无 SSE 事件，始终快速轮询；导入中仅在 SSE 断开时兜底轮询
  fastWhen: () => rows.value.some((d) => {
    const importActive = d.latestImportTask?.status === 'running' || d.latestImportTask?.status === 'pending'
    if (d.status === 'syncing' && !importActive) return true
    return !stream.connected.value && (d.status === 'syncing' || importActive)
  }),
  fastInterval: 3
})

function onSearch(): void {
  page.value = 1
  void fetchList()
}
function onFilter(): void {
  page.value = 1
  void fetchList()
}
function onReset(): void {
  keyword.value = ''
  dataType.value = null
  purpose.value = null
  status.value = null
  source.value = null
  page.value = 1
  void fetchList()
}

/* ---------- 行操作 ---------- */
function canImport(row: Dataset): boolean {
  return allowImport(row)
}
function canCancelImport(row: Dataset): boolean {
  return allowCancelImport(row)
}
function canRetryImport(row: Dataset): boolean {
  return allowRetryImport(row)
}
/** 重试/重新运行文案：失败→重试；已取消/已放弃→重新运行。 */
function importRetryLabel(row: Dataset): string {
  const s = row.latestImportTask?.status
  return s === 'failed' ? tt('baseModel.retry', '重试') : tt('baseModel.rerun', '重新运行')
}
function canValidate(row: Dataset): boolean {
  return allowValidate(row)
}
function canNewVersion(row: Dataset): boolean {
  return allowNewVersion(row)
}
function canAppendFiles(row: Dataset): boolean {
  return allowAppendFiles(row)
}
function canPauseImport(row: Dataset): boolean {
  return allowPauseImport(row)
}
function canResumeImport(row: Dataset): boolean {
  return allowResumeImport(row)
}

/** 行级操作进行中（防重复点击）。 */
const actionBusy = ref('')

function openImport(row: Dataset): void {
  importTarget.value = row
  importVisible.value = true
}

function openAppend(row: Dataset): void {
  appendTarget.value = row
  appendVisible.value = true
}

function onAppendSuccess(): void {
  appendVisible.value = false
  toast.success(tt('dataset.appendDone', '追加完成'))
  void fetchList()
}

function onImportSuccess(): void {
  importVisible.value = false
  toast.success(tt('dataset.importCreated', '导入任务已创建'))
  void fetchList()
}

/** 取消进行中的导入任务。 */
async function onCancelImport(row: Dataset): Promise<void> {
  const taskId = row.latestImportTask?.id
  if (!taskId || actionBusy.value) return
  actionBusy.value = row.id
  try {
    await cancelDatasetImport(taskId)
    toast.success(tt('dataset.importCancelled', '已取消导入'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = ''
  }
}

/** 暂停导入（保留断点）。 */
async function onPauseImport(row: Dataset): Promise<void> {
  const taskId = row.latestImportTask?.id
  if (!taskId || actionBusy.value) return
  actionBusy.value = row.id
  try {
    await pauseDatasetImport(taskId)
    toast.success(tt('dataset.importPaused', '已暂停导入'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = ''
  }
}

/** 恢复导入（断点续传）。 */
async function onResumeImport(row: Dataset): Promise<void> {
  const taskId = row.latestImportTask?.id
  if (!taskId || actionBusy.value) return
  actionBusy.value = row.id
  try {
    await resumeDatasetImport(taskId)
    toast.success(tt('dataset.importResumed', '已恢复导入'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = ''
  }
}

/** 重试失败导入：复用导入接口重新下发。 */
async function onRetryImport(row: Dataset): Promise<void> {
  if (actionBusy.value) return
  actionBusy.value = row.id
  try {
    await importDataset(row.id, {})
    toast.success(tt('dataset.retrySubmitted', '已重新提交导入'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = ''
  }
}

/** 校验存储产物。 */
async function onValidate(row: Dataset): Promise<void> {
  if (actionBusy.value) return
  actionBusy.value = row.id
  try {
    await validateDataset(row.id)
    toast.success(tt('dataset.validateStarted', '已开始校验，稍后自动刷新'))
    await fetchList()
    // 校验中需在 3s 内刷新；手动刷新不重排自动刷新定时器，这里按最新状态重排以启用快刷
    auto.reschedule()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = ''
  }
}

/** 新建下一版本。 */
async function onNewVersion(row: Dataset): Promise<void> {
  if (actionBusy.value) return
  actionBusy.value = row.id
  try {
    const created = await createNextDatasetVersion(row.id)
    toast.success(tt('dataset.versionCreated', '已创建新版本'))
    void router.push(`/datasets/${created.id}`)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    actionBusy.value = ''
  }
}

function askDelete(row: Dataset): void {
  confirm.value = {
    visible: true,
    title: tt('dataset.deleteTitle', '删除数据集'),
    message: tt('dataset.deleteConfirm', '确定删除「{name}」？删除后不可恢复。', { name: row.name }),
    danger: true,
    onConfirm: async () => {
      confirm.value.visible = false
      try {
        await deleteDataset(row.id)
        toast.success(tt('common.delete', '删除') + ' OK')
        await fetchList()
      } catch (e) {
        toast.error((e as Error).message)
      }
    }
  }
}

/** 快速导入完成后直接进入详情查看进度。 */
function onQuickImportSuccess(datasetId: string): void {
  quickImportVisible.value = false
  fetchList()
  void router.push(`/datasets/${datasetId}`)
}

/** 打开详情并携带列表过滤/分页上下文（供详情页上下翻页）。 */
function openDetail(row: Dataset): void {
  const q: Record<string, string> = {
    lp: String(page.value),
    ls: String(size.value),
    lv: viewMode.value
  }
  if (keyword.value) q.lk = keyword.value
  if (status.value) q.lst = String(status.value)
  if (dataType.value) q.ldt = String(dataType.value)
  if (purpose.value) q.lpu = String(purpose.value)
  if (source.value) q.lsrc = String(source.value)
  void router.push({ path: `/datasets/${row.id}`, query: q })
}

async function batchDelete(): Promise<void> {
  const targets = rows.value.filter((d) => selected.value.includes(d.id))
  confirm.value = {
    visible: true,
    title: tt('dataset.batchDelete', '批量删除'),
    message: tt('dataset.deleteBatchConfirm', '确定删除选中的 {count} 个数据集？', { count: targets.length }),
    danger: true,
    onConfirm: async () => {
      confirm.value.visible = false
      for (const d of targets) {
        try {
          await deleteDataset(d.id)
        } catch (e) {
          toast.error(`${d.name}: ${(e as Error).message}`)
        }
      }
      await fetchList()
    }
  }
}

async function batchImport(): Promise<void> {
  const targets = rows.value.filter((d) => selected.value.includes(d.id) && canImport(d))
  if (!targets.length) {
    toast.info(tt('dataset.batchImportNone', '所选数据集均不可导入'))
    return
  }
  for (const d of targets) {
    try {
      await importDataset(d.id, {})
    } catch (e) {
      toast.error(`${d.name}: ${(e as Error).message}`)
    }
  }
  toast.success(tt('dataset.batchImportDone', '已提交批量导入'))
  await fetchList()
}


useAssistantContext('dataset', () => pageFacts('/datasets', '数据集', 'dataset', 'list', [
  { key: 'count', value: total.value, label: '数据集数' }
], {}))
</script>

<template>
  <div>
    <PageHeader :title="tt('dataset.title', '数据集管理')" :subtitle="tt('dataset.subtitle', '注册、导入与版本管理')">
      <template #actions>
        <button class="btn btn--primary" type="button" @click="quickImportVisible = true">
          <PhPlus :size="16" weight="bold" />
          {{ tt('dataset.importRemote', '导入数据集') }}
        </button>
        <button class="btn" type="button" @click="registerVisible = true">
          {{ tt('dataset.registerManual', '手动注册') }}
        </button>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v) => (auto.enabled.value = v)"
          @update:interval="(v) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('dataset.searchPlaceholder', '搜索数据集名称')" @update:model-value="onSearch" />
      <span class="toolbar-sep" aria-hidden="true"></span>
      <FilterDropdown v-model="dataType" :options="dataTypeOptions" :label="tt('dataset.dataType', '数据类型')" @update:model-value="onFilter" />
      <FilterDropdown v-model="purpose" :options="purposeOptions" :label="tt('dataset.purpose', '数据用途')" @update:model-value="onFilter" />
      <FilterDropdown v-model="status" :options="statusOptions" :label="tt('common.status', '状态')" @update:model-value="onFilter" />
      <FilterDropdown v-model="source" :options="sourceOptions" :label="tt('common.source', '来源')" @update:model-value="onFilter" />
      <button class="btn" type="button" @click="onReset"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
      <span class="toolbar-sep" aria-hidden="true"></span>
      <div class="view-mode" role="group" :aria-label="tt('dataset.viewMode', '显示方式')">
        <button class="view-mode__btn" :class="{ 'is-active': viewMode === 'flat' }" type="button"
          @click="setViewMode('flat')">{{ tt('dataset.viewFlat', '分散') }}</button>
        <button class="view-mode__btn" :class="{ 'is-active': viewMode === 'grouped' }" type="button"
          @click="setViewMode('grouped')">{{ tt('dataset.viewGrouped', '聚合') }}</button>
      </div>
      <span v-if="viewMode === 'grouped'" class="muted view-mode__hint">{{ tt('dataset.groupedHint', '每个数据集仅显示最新版本') }}</span>
    </div>

    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="() => fetchList()" />

    <template v-else>
      <DataTable
        v-model:selected="selected"
        v-model:sort-by="sortBy"
        v-model:sort-order="sortOrder"
        :columns="columns"
        :rows="sortedRows"
        :loading="loading"
        :selectable="true"
        :empty-title="tt('dataset.emptyTitle', '暂无数据集')"
        :empty-description="tt('dataset.emptyDesc', '注册您的第一个数据集')"
        :empty-action-text="tt('dataset.importRemote', '导入数据集')"
        @empty-action="quickImportVisible = true"
      >
        <template #cell-name="{ value, row }">
          <div class="cell-main" :title="String(value)">
            <button class="link cell-main__link" type="button" @click="router.push(`/datasets/${row.id}`)">{{ row.displayName || value }}</button>
            <span class="cell-sub">{{ value }} · v{{ row.version ?? 1 }} · {{ row.releaseStatus || 'draft' }}
              <span v-if="viewMode === 'grouped'" class="latest-badge">{{ tt('dataset.latest', '最新') }}</span>
            </span>
          </div>
        </template>
        <template #cell-source="{ row }">
          <span class="source-badge" :title="tt(`datasetSource.${row.source}`, String(row.source))">{{ sourceShort(row.source) }}</span>
        </template>
        <template #cell-status="{ value }">
          <StatusTag :status="String(value)" type="dataset" />
        </template>
        <template #cell-latestImportTask="{ row }">
          <div v-if="row.latestImportTask" class="import-cell" :title="importTitle(row.latestImportTask)">
            <PullProgress
              compact
              :progress="row.latestImportTask.progress"
              :status="row.latestImportTask.status"
              :downloaded-bytes="row.latestImportTask.downloadedBytes"
              :total-bytes="row.latestImportTask.totalBytes"
              :reused-bytes="row.latestImportTask.reusedBytes"
              :completed-files="row.latestImportTask.completedFiles"
              :total-files="row.latestImportTask.totalFiles"
              :rate="progressRate.rateOf(row.latestImportTask.id)"
              :eta="progressRate.etaOf(row.latestImportTask.id, row.latestImportTask.totalBytes)"
            />
          </div>
          <span v-else>—</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link link--muted" type="button" @click.stop="openDetail(row)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
            <span class="actions-sep" aria-hidden="true"></span>
            <button v-if="canImport(row)" class="link link--primary" type="button" @click.stop="openImport(row)"><PhUploadSimple :size="14" /> {{ tt('dataset.import', '导入') }}</button>
            <button v-if="canRetryImport(row)" class="link link--primary" type="button" :disabled="actionBusy === row.id" @click.stop="onRetryImport(row)"><PhArrowsClockwise :size="14" /> {{ importRetryLabel(row) }}</button>
            <button v-if="canNewVersion(row)" class="link link--primary" type="button" :disabled="actionBusy === row.id" @click.stop="onNewVersion(row)"><PhPlus :size="14" /> {{ tt('dataset.newVersion', '新建版本') }}</button>
            <button v-if="canPauseImport(row)" class="link link--muted" type="button" :disabled="actionBusy === row.id" @click.stop="onPauseImport(row)"><PhPause :size="14" /> {{ tt('dataset.pauseImport', '暂停') }}</button>
            <button v-if="canResumeImport(row)" class="link link--muted" type="button" :disabled="actionBusy === row.id" @click.stop="onResumeImport(row)"><PhPlay :size="14" /> {{ tt('dataset.resumeImport', '恢复') }}</button>
            <button v-if="canValidate(row)" class="link link--muted" type="button" :disabled="actionBusy === row.id" @click.stop="onValidate(row)"><PhCheckCircle :size="14" /> {{ tt('dataset.validate', '校验') }}</button>
            <button v-if="canAppendFiles(row)" class="link link--muted" type="button" @click.stop="openAppend(row)"><PhPlus :size="14" /> {{ tt('dataset.appendFiles', '追加文件') }}</button>
            <span class="actions-sep" aria-hidden="true"></span>
            <button v-if="canCancelImport(row)" class="link link--danger" type="button" :disabled="actionBusy === row.id" @click.stop="onCancelImport(row)"><PhX :size="14" /> {{ tt('dataset.cancelImport', '取消导入') }}</button>
            <button class="link link--danger" type="button" @click.stop="askDelete(row)"><PhTrash :size="14" /> {{ tt('common.delete', '删除') }}</button>
          </div>
        </template>
      </DataTable>

      <PaginationBar
        :total="total"
        :page="page"
        :size="size"
        @update:page="(p) => { page = p; fetchList() }"
        @update:size="(s) => { size = s; page = 1; fetchList() }"
      />

      <div v-if="selected.length" class="batch-bar">
        <span>{{ tt('common.selected', '已选') }} {{ selected.length }} {{ tt('common.items', '项') }}</span>
        <button class="btn btn--primary" type="button" @click="batchImport">{{ tt('dataset.batchImport', '批量导入') }}</button>
        <button class="btn btn--danger" type="button" @click="batchDelete">{{ tt('dataset.batchDelete', '批量删除') }}</button>
        <button class="btn" type="button" @click="selected = []">{{ tt('common.clearSelection', '取消选择') }}</button>
      </div>
    </template>

    <RegisterDatasetDialog :visible="registerVisible" @close="registerVisible = false" @success="() => { registerVisible = false; fetchList() }" />
    <QuickImportDatasetDialog :visible="quickImportVisible" @close="quickImportVisible = false" @success="onQuickImportSuccess" />
    <ImportDialog :visible="importVisible" :dataset="importTarget" @close="importVisible = false" @success="onImportSuccess" />
    <UploadFilesDialog :visible="appendVisible" :dataset="appendTarget" @close="appendVisible = false" @success="onAppendSuccess" />

    <ConfirmDialog
      v-model:visible="confirm.visible"
      :title="confirm.title"
      :message="confirm.message"
      :danger="confirm.danger"
      @confirm="confirm.onConfirm()"
    />
  </div>
</template>

<style scoped>
.view-mode { display: inline-flex; border: 1px solid var(--border); border-radius: var(--radius-md); overflow: hidden; }
.view-mode__btn { height: var(--control-height); padding: 0 var(--space-3); border: 0; background: var(--bg-surface); color: var(--text-secondary); font-size: var(--fs-small); cursor: pointer; }
.view-mode__btn + .view-mode__btn { border-left: 1px solid var(--border); }
.view-mode__btn.is-active { background: var(--color-primary); color: var(--color-text-inverse); }
.view-mode__hint { font-size: var(--fs-small); }
.latest-badge { display: inline-block; margin-left: 6px; padding: 0 5px; border-radius: 999px; background: rgba(16, 185, 129, 0.12); color: #10b981; font-size: 10px; line-height: 16px; }
.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}
.link {
  border: none;
  background: none;
  color: var(--color-primary);
  cursor: pointer;
  padding: 0;
}
.link--danger {
  color: var(--color-danger);
}
.toolbar-sep { width: 1px; height: 18px; background: var(--border); }
.source-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 36px;
  padding: 1px 6px;
  border-radius: var(--radius-sm);
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-size: 11px;
  font-weight: var(--fw-semibold);
}
.row-actions {
  display: inline-flex;
  align-items: center;
  flex-wrap: nowrap;
  white-space: nowrap;
  justify-content: flex-end;
  gap: var(--space-2);
}
.row-actions .link { display: inline-flex; align-items: center; gap: 4px; }
.actions-sep { width: 1px; height: 14px; background: var(--border); }
/* 列对齐/字号/单行（与基座模型列表一致） */
:deep(.data-table__table th:last-child),
:deep(.data-table__table td:last-child) { padding-inline-end: var(--space-2); }
:deep(.data-table__table tbody td:nth-child(2)),
:deep(.data-table__table tbody td:nth-child(3)),
:deep(.data-table__table tbody td:nth-child(5)),
:deep(.data-table__table tbody td:nth-child(6)) { font-size: 13px; }
:deep(.data-table__table tbody td:nth-child(5)),
:deep(.data-table__table tbody td:nth-child(6)) { font-variant-numeric: tabular-nums; }
:deep(.data-table__table tbody td:nth-child(8)) { vertical-align: bottom; }
:deep(.data-table__table tbody td:nth-child(8) .import-cell) { display: block; }
/* 进度条等长、横向居中；其下文字与条左端对齐、不折行（溢出省略 + 气泡见 title） */
:deep(.data-table__table tbody td:nth-child(8) .pull-progress.is-compact) { width: 180px; max-width: 180px; margin-inline: auto; }
:deep(.data-table__table tbody td:nth-child(8) .pull-progress__meta) { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; text-align: start; }
:deep(.data-table__table tbody td:nth-child(9)) { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
:deep(.data-table__table tbody td:nth-child(10)) .link { font-size: var(--fs-small); }
:deep(.data-table__table tbody td:nth-child(10)) .link svg { width: 13px; height: 13px; }
.import-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.import-cell__meta {
  font-size: 11px;
  white-space: nowrap;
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
.btn--primary {
  background: var(--color-primary);
  border-color: var(--color-primary);
  color: var(--color-text-inverse);
}
.btn--danger {
  background: var(--color-danger);
  border-color: var(--color-danger);
  color: #fff;
}
.batch-bar {
  position: sticky;
  bottom: var(--space-4);
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-top: var(--space-3);
  padding: var(--space-3) var(--space-4);
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-md);
}
</style>