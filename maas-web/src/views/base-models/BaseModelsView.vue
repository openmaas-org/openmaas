<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * BaseModelsView 基座模型 —— 对照规划文档 §2.2
 *
 * FilterBar（搜索/来源/状态/系列/重置）+ DataTable（排序/多选/固定列）+ PaginationBar；
 * 行操作按状态条件渲染；批量重试/删除；拉取对话框。
 */
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  PhArrowClockwise,
  PhArrowsClockwise,
  PhCloudArrowDown,
  PhEye,
  PhMagnifyingGlass,
  PhPause,
  PhPlay,
  PhPlus,
  PhTrash,
  PhX
} from '@phosphor-icons/vue'
import {
  ConfirmDialog,
  DataTable,
  FilterDropdown,
  InfoHint,
  PageHeader,
  PaginationBar,
  RefreshControl,
  SearchInput,
  StatusTag,
  PullProgress
} from '@/components/common'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { usePageSize } from '@/composables/usePageSize'
import { useProgressRate } from '@/composables/useProgressRate'
import { useEventStream } from '@/composables/useEventStream'
import { announce } from '@/utils/announcer'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import PullDialog from './PullDialog.vue'
import ModelTabs from '@/components/basemodel/ModelTabs.vue'
import RegisterBaseModelDialog from './RegisterBaseModelDialog.vue'
import {
  deleteBaseModel,
  listBaseModels,
  pullBaseModel,
  retryPullTask,
  pausePullTask,
  resumePullTask,
  getAssetMetrics,
  triggerAssetScan,
  type AssetMetrics
} from '@/api/baseModels'
import { cancelPullTask } from '@/api/pullTasks'
import { canCancelPull, canPausePull, canResumePull, canRetryPull, canRepoPull as allowRepoPull } from '@/utils/pullLifecycle'
import { ConflictError } from '@/api/client'
import type { BaseModel, PullTaskBrief } from '@/api/types'
import type { ColumnDef, SortOrder } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { freshBytes } from '@/utils/pullRate'

const router = useRouter()
const toast = useToast()
const { formatBytes, formatDate } = useLocale()

const rows = ref<BaseModel[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('baseModels', 10)
const loading = ref(false)
const metrics = ref<AssetMetrics | null>(null)
const rate = useProgressRate()

async function loadMetrics(): Promise<void> {
  try { metrics.value = await getAssetMetrics(7) } catch { metrics.value = null }
}

onMounted(() => { void loadMetrics() })

function fmtSec(v: number | null | undefined): string {
  return v == null ? '-' : `${v.toFixed(1)}s`
}

/** 资产健康显示开关（持久化到 localStorage，默认显示）。 */
const HEALTH_KEY = 'maas.baseModels.health'
function readShowHealth(): boolean {
  try {
    const v = localStorage.getItem(HEALTH_KEY)
    return v == null ? true : v === '1'
  } catch {
    return true
  }
}
const showHealth = ref(readShowHealth())
watch(showHealth, (v) => {
  try { localStorage.setItem(HEALTH_KEY, v ? '1' : '0') } catch { /* ignore */ }
})
const failed = ref(false)

const keyword = ref('')
const source = ref<string | number | null>(null)
const status = ref<string | number | null>(null)
const family = ref<string | number | null>(null)
const selected = ref<Array<string | number>>([])

const sortBy = ref('')
const sortOrder = ref<SortOrder>(null)

const pullVisible = ref(false)
const pullModel = ref<BaseModel | null>(null)
const registerVisible = ref(false)

const confirm = ref<{
  visible: boolean
  title: string
  message: string
  danger: boolean
  onConfirm: () => void
}>({ visible: false, title: '', message: '', danger: false, onConfirm: () => {} })

const sourceOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: 'HuggingFace', value: 'hf' },
  { label: 'ModelScope', value: 'modelscope' }
]
const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('baseModel.status.registered', '已注册'), value: 'registered' },
  { label: tt('baseModel.status.available', '已就绪'), value: 'available' },
  { label: tt('baseModel.status.offline', '离线'), value: 'offline' },
  { label: tt('baseModel.status.deprecated', '已废弃'), value: 'deprecated' }
]
const familyOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: 'Qwen', value: 'Qwen' },
  { label: 'Llama', value: 'Llama' },
  { label: 'DeepSeek', value: 'DeepSeek' },
  { label: 'GLM', value: 'GLM' }
]

/** 最近拉取的完整提示文本（列内单行 + 气泡展示全文）。 */
function pullTitle(t: PullTaskBrief): string {
  const parts = [`${formatBytes(t.downloadedBytes)} / ${formatBytes(t.totalBytes)}`]
  if (t.completedFiles != null && t.totalFiles != null) parts.push(`${t.completedFiles}/${t.totalFiles}`)
  if (t.reusedBytes) parts.push(tt('pullTask.reused', '含已存在 {size}', { size: formatBytes(t.reusedBytes) }))
  if (t.retryCount) parts.push(tt('pullTask.retriedTimes', '已重试 {n} 次', { n: t.retryCount }))
  return parts.join(' · ')
}

const columns: ColumnDef<BaseModel>[] = [
  { key: 'name', label: tt('baseModel.name', '名称'), width: 240, fixed: 'left', sortable: true },
  { key: 'sourceRepoId', label: tt('baseModel.source', '来源'), width: 64 },
  { key: 'weightFormat', label: tt('baseModel.weightFormat', '权重格式'), width: 94 },
  { key: 'sizeBytes', label: tt('baseModel.size', '大小'), width: 80, align: 'right', sortable: true, formatter: (v) => formatBytes(v as number) },
  { key: 'status', label: tt('common.status', '状态'), width: 92, align: 'center', sortable: true },
  { key: 'latestPullTask', label: tt('baseModel.latestPull', '最近拉取'), width: 340, align: 'center' },
  { key: 'updatedAt', label: tt('baseModel.updatedAt', '更新时间'), width: 143, align: 'center', sortable: true, formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 320, fixed: 'right', align: 'right' }
]

/** 客户端排序（后端暂不支持排序参数）。 */
const sortedRows = computed(() => {
  if (!sortBy.value || !sortOrder.value) return rows.value
  const dir = sortOrder.value === 'asc' ? 1 : -1
  return [...rows.value].sort((a, b) => {
    const av = a[sortBy.value as keyof BaseModel]
    const bv = b[sortBy.value as keyof BaseModel]
    if (av === bv) return 0
    return (av ?? '') > (bv ?? '') ? dir : -dir
  })
})

const baseModelList = useResourceList({
  namespace: 'baseModels:v2',
  keyParts: () => [page.value, size.value, keyword.value, family.value, status.value, source.value].join('|'),
  fetch: async () => {
    const res = await listBaseModels({
      page: page.value,
      size: size.value,
      keyword: keyword.value || undefined,
      family: family.value ? String(family.value) : undefined,
      status: status.value ? String(status.value) : undefined,
      source: source.value ? String(source.value) : undefined
    })
    return { items: res.items as BaseModel[], total: res.total }
  },
  apply: (items, totalCount, silent) => {
    failed.value = false
    if (silent) {
      const byId = new Map(rows.value.map((r) => [r.id, r]))
      rows.value = items.map((r) => {
        const old = byId.get(r.id)
        if (old) { Object.assign(old, r); return old }
        return r
      })
    } else {
      rows.value = items
      selected.value = []
    }
    total.value = totalCount
    rows.value.forEach((r) => {
      const lp = r.latestPullTask
      if (lp) {
        if (lp.status !== 'failed' && lp.status !== 'abandoned') lp.errorMessage = undefined
        if (lp.status === 'running' || lp.status === 'paused') {
        rate.track(lp.id, freshBytes(lp.downloadedBytes, lp.reusedBytes))
      }
      }
    })
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (v) => { loading.value = v },
  onError: (e) => { failed.value = true; toast.error((e as Error).message) }
})
const fetchList = (silent = false, manual = false) => baseModelList.refresh(silent, manual)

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
  source.value = null
  status.value = null
  family.value = null
  page.value = 1
  void fetchList()
}

function onPageChange(p: number): void {
  page.value = p
  void fetchList()
}

function onSizeChange(s: number): void {
  size.value = s
  page.value = 1
  void fetchList()
}

/* ---------- 行操作 ---------- */
function canPull(): boolean {
  return true
}
function canCancel(row: BaseModel): boolean {
  return canCancelPull(row.latestPullTask?.status)
}
function canRetry(row: BaseModel): boolean {
  return canRetryPull(row.latestPullTask?.status)
}
function canPause(row: BaseModel): boolean {
  return canPausePull(row.latestPullTask?.status)
}
function canResume(row: BaseModel): boolean {
  return canResumePull(row.latestPullTask?.status)
}
function canRepoPull(row: BaseModel): boolean {
  return allowRepoPull(row.latestPullTask?.status)
}
/** 批量取消/暂停/恢复 */
async function batchAction(kind: 'cancel' | 'pause' | 'resume'): Promise<void> {
  const targets = rows.value.filter((r) => selected.value.includes(r.id) && r.latestPullTask?.id)
  for (const t of targets) {
    const id = String(t.latestPullTask?.id)
    try {
      if (kind === 'cancel') await cancelPullTask(id)
      else if (kind === 'pause') await pausePullTask(id)
      else await resumePullTask(id)
    } catch (e) {
      toast.error(`${t.name}: ${(e as Error).message}`)
    }
  }
  const label = kind === 'cancel' ? '取消' : kind === 'pause' ? '暂停' : '恢复'
  toast.success(`${tt('baseModel.batch', '批量')}${label}`)
  await fetchList()
}

function openPull(row: BaseModel): void {
  pullModel.value = row
  pullVisible.value = true
}

/** 重试：复用同任务（保留进度/staging）。 */
async function onRetry(row: BaseModel): Promise<void> {
  const taskId = row.latestPullTask?.id
  if (!taskId) { openPull(row); return }
  try {
    await retryPullTask(String(taskId))
    toast.success(tt('baseModel.retrySubmitted', '已重试，复用原任务继续拉取'))
    void router.push({ path: '/pull-tasks', query: { focus: String(taskId) } })
  } catch (e) { toast.error((e as Error).message) }
}

/** 来源图标文字：hf→HF，modelscope→MS，builtin/uploaded/import 各自缩写。 */
function sourceIcon(src?: string): string {
  const s = (src ?? '').toLowerCase()
  if (s === 'hf' || s === 'huggingface') return 'HF'
  if (s === 'modelscope' || s === 'ms') return 'MS'
  if (s === 'uploaded' || s === 'upload') return 'UP'
  if (s === 'builtin') return 'BI'
  if (s === 'import') return 'IM'
  return (src ?? '?').slice(0, 2).toUpperCase()
}

function onPullSuccess(taskId: string): void {
  pullVisible.value = false
  toast.success(tt('baseModel.pullCreated', '拉取任务已创建'))
  void router.push({ path: '/pull-tasks', query: { focus: taskId } })
}

function onRegisterSuccess(model: BaseModel, taskId?: string): void {
  registerVisible.value = false
  if (taskId) {
    void router.push({ path: '/pull-tasks', query: { focus: taskId } })
    return
  }
  void router.push(`/base-models/${model.id}`)
}

function onRegisterOpen(id: string): void {
  registerVisible.value = false
  void router.push(`/base-models/${id}`)
}

function onRegisterPulled(taskId: string): void {
  registerVisible.value = false
  toast.success(tt('baseModel.pullCreated', '拉取任务已创建'))
  void router.push({ path: '/pull-tasks', query: { focus: taskId } })
}

function askCancel(row: BaseModel): void {
  if (!row.latestPullTask) return
  const taskId = row.latestPullTask.id
  confirm.value = {
    visible: true,
    title: tt('pullTask.cancelTitle', '取消任务'),
    message: tt('pullTask.cancelConfirm', '确定要取消任务 {taskId} 吗？', { taskId }),
    danger: true,
    onConfirm: async () => {
      try {
        await cancelPullTask(taskId)
        toast.success(tt('pullTask.cancelled', '任务已取消'))
        await fetchList()
      } catch (e) {
        toast.error((e as Error).message)
      }
    }
  }
}

function askDelete(row: BaseModel): void {
  confirm.value = {
    visible: true,
    title: tt('baseModel.deleteTitle', '删除基座模型'),
    message: `${tt('baseModel.deleteConfirm', '仅删除注册记录，已下载文件不受影响。')}`,
    danger: true,
    onConfirm: async () => {
      try {
        await deleteBaseModel(row.id)
        toast.success(tt('common.delete', '删除') + ' OK')
        await fetchList()
      } catch (e) {
        if (e instanceof ConflictError) toast.error(tt('errors.code40902', '存在进行中任务，请先取消'))
        else toast.error((e as Error).message)
      }
    }
  }
}

function openDetail(row: BaseModel): void {
  const q: Record<string, string> = { lp: String(page.value), ls: String(size.value) }
  if (keyword.value) q.lk = keyword.value
  void router.push({ path: `/base-models/${row.id}`, query: q })
}

function hasAnalysis(row: BaseModel): boolean {
  return (row.assetSummary?.total ?? 0) > 0
}
/** 列表行：开始/重新分析。 */
function onAnalyze(row: BaseModel): void {
  if (!hasAnalysis(row)) {
    void doAnalyze(row)
    return
  }
  confirm.value = {
    visible: true,
    title: tt('baseModel.asset.reanalyze', '重新分析'),
    message: tt('baseModel.asset.reanalyzeConfirm', '将重新分析与扫描，报告与变体数据会覆盖更新（历史事件保留）。是否继续？'),
    danger: false,
    onConfirm: async () => { await doAnalyze(row) }
  }
}
async function doAnalyze(row: BaseModel): Promise<void> {
  try {
    await triggerAssetScan(row.id)
    toast.success(tt('baseModel.asset.analysisStarted', '已开始分析'))
    await fetchList(true)
  } catch (e) { toast.error((e as Error).message) }
}

function onRowAction(row: BaseModel, key: string): void {
  if (key === 'detail') openDetail(row)
  else if (key === 'delete') askDelete(row)
  else if (key === 'pause') void onPause(row)
}

/** 暂停：停止传输，保留断点。 */
async function onPause(row: BaseModel): Promise<void> {
  const taskId = row.latestPullTask?.id
  if (!taskId) return
  try { await pausePullTask(String(taskId)); if (row.latestPullTask) row.latestPullTask.status = 'paused'; toast.success(tt('baseModel.paused', '已暂停')); await fetchList(true) } catch (e) { toast.error((e as Error).message) }
}

/** 恢复：从断点继续。 */
async function onResume(row: BaseModel): Promise<void> {
  const taskId = row.latestPullTask?.id
  if (!taskId) return
  try { await resumePullTask(String(taskId)); if (row.latestPullTask) row.latestPullTask.status = 'running'; toast.success(tt('baseModel.resumed', '已恢复')); await fetchList(true) } catch (e) { toast.error((e as Error).message) }
}

async function batchRetry(): Promise<void> {
  const targets = rows.value.filter((r) => selected.value.includes(r.id) && canRetry(r))
  for (const t of targets) {
    try {
      if (canRetry(t) && t.latestPullTask?.id) {
        await retryPullTask(String(t.latestPullTask.id))
      } else {
        await pullBaseModel(t.id, { source: (t.source as 'hf' | 'modelscope') ?? 'hf', repoId: t.sourceRepoId })
      }
    } catch (e) {
      toast.error((e as Error).message)
    }
  }
  toast.success(tt('baseModel.batchRetryDone', '已提交批量重试'))
  await fetchList()
}

function batchDelete(): void {
  const targets = rows.value.filter((r) => selected.value.includes(r.id))
  confirm.value = {
    visible: true,
    title: tt('baseModel.batchDeleteTitle', '批量删除'),
    message: tt('baseModel.batchDeleteConfirm', '确定删除所选基座模型注册记录？'),
    danger: true,
    onConfirm: async () => {
      for (const t of targets) {
        try {
          await deleteBaseModel(t.id)
        } catch (e) {
          if (e instanceof ConflictError) toast.error(tt('errors.code40902', '存在进行中任务，请先取消'))
        }
      }
      await fetchList()
    }
  }
}

const stream = useEventStream(['pull-task'], (e) => {
  const d = e.data as Record<string, unknown>
  const bm = String(d.baseModelId ?? '')
  const row = rows.value.find((r) => r.id === bm)
  const lp = row?.latestPullTask
  if (!lp || String(lp.id) !== String(d.id)) return
  const prev = lp.status
  if (typeof d.status === 'string') lp.status = d.status as typeof lp.status
  if (prev !== lp.status) announce(tt('pullTask.announce', '拉取任务 {id}：{status}', { id: String(lp.id).slice(-6), status: String(lp.status) }))
  if (typeof d.progress === 'number') lp.progress = d.progress
  if (d.downloadedBytes != null) lp.downloadedBytes = Number(d.downloadedBytes)
  if (d.totalBytes != null) lp.totalBytes = Number(d.totalBytes)
  if (d.reusedBytes != null) lp.reusedBytes = Number(d.reusedBytes)
  if (d.completedFiles != null) lp.completedFiles = Number(d.completedFiles)
  if (d.totalFiles != null) lp.totalFiles = Number(d.totalFiles)
  if (d.retryCount != null) lp.retryCount = Number(d.retryCount)
  if (lp.status !== 'failed' && lp.status !== 'abandoned') lp.errorMessage = undefined
  if (lp.status === 'running' || lp.status === 'paused') {
    rate.track(lp.id, freshBytes(lp.downloadedBytes, lp.reusedBytes), d.speedBps as number | undefined)
  }
})

const hasRunning = computed(() => rows.value.some((r) => {
  const s = r.latestPullTask?.status
  return s === 'running' || s === 'paused'
}))
const auto = useAutoRefresh({ key: 'baseModels', fetch: (silent) => fetchList(silent), defaultInterval: 10, fastWhen: () => hasRunning.value && !stream.connected.value, fastInterval: 2 })

// SSE 实时更新（失败不影响：轮询持续兜底）

</script>

<template>
  <div>
    <PageHeader
      :title="tt('baseModel.title', '基座模型')"
      :subtitle="tt('baseModel.subtitle', '注册、拉取与维护基座模型')"
    >
      <template #actions>
        <button class="btn btn--primary" type="button" @click="registerVisible = true">
          <PhPlus :size="16" weight="bold" />
          {{ tt('baseModel.create', '注册基座模型') }}
        </button>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v) => (auto.enabled.value = v)"
          @update:interval="(v) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <ModelTabs />

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('baseModel.searchPlaceholder', '搜索名称/仓库')" @update:model-value="onSearch" />
      <FilterDropdown v-model="source" :options="sourceOptions" :label="tt('common.source', '来源')" @update:model-value="onFilter" />
      <FilterDropdown v-model="status" :options="statusOptions" :label="tt('common.status', '状态')" @update:model-value="onFilter" />
      <FilterDropdown v-model="family" :options="familyOptions" :label="tt('baseModel.family', '系列')" @update:model-value="onFilter" />
      <button class="btn" type="button" @click="onReset">
        <PhArrowClockwise :size="15" />
        {{ tt('common.reset', '重置') }}
      </button>
      <label class="health-toggle">
        <input v-model="showHealth" type="checkbox" />
        <span>{{ tt('baseModel.health.toggle', '资产健康') }}</span>
      </label>
      <span
        v-if="showHealth && metrics"
        class="health-inline"
        role="status"
        aria-live="polite"
      >
        <span class="health-inline__title">
          {{ tt('baseModel.health.title', '资产健康（近 7 天）') }}
          <InfoHint :text="tt('baseModel.health.globalHint', '全部模型，不随筛选变化')" />
        </span>
        <span class="health-inline__item">{{ tt('baseModel.health.models', '基模') }} <b>{{ metrics.models?.total ?? 0 }}</b></span>
        <span class="health-inline__item">{{ tt('baseModel.health.variants', '变体') }} <b>{{ metrics.variants.total }}</b></span>
        <span class="health-inline__item">{{ tt('baseModel.health.quarantined', '隔离') }} <b class="danger">{{ metrics.variants.byStatus['quarantined'] ?? 0 }}</b></span>
        <span class="health-inline__item">{{ tt('baseModel.health.blocked', '阻止') }} <b class="danger">{{ metrics.variants.byStatus['blocked'] ?? 0 }}</b></span>
        <span class="health-inline__item">{{ tt('baseModel.health.warn', '待确认') }} <b class="warning">{{ metrics.variants.byStatus['warn'] ?? 0 }}</b></span>
        <span class="health-inline__item">{{ tt('baseModel.health.tasks', '扫描任务') }} <b>{{ metrics.scanTasks.total }}</b></span>
        <span class="health-inline__item">{{ tt('baseModel.health.p50', 'P50') }} <b>{{ fmtSec(metrics.scanTasks.p50Seconds) }}</b></span>
        <span class="health-inline__item">{{ tt('baseModel.health.p95', 'P95') }} <b>{{ fmtSec(metrics.scanTasks.p95Seconds) }}</b></span>
      </span>
    </div>

    <ErrorState
      v-if="failed && !loading"
      :message="tt('common.loadFailed', '数据加载失败')"
      @retry="fetchList"
    />

    <template v-else>
      <DataTable
        v-model:selected="selected"
        v-model:sort-by="sortBy"
        v-model:sort-order="sortOrder"
        :columns="columns"
        :rows="sortedRows"
        :loading="loading"
        :selectable="true"
        :empty-title="tt('baseModel.emptyTitle', '还没有基座模型')"
        :empty-description="tt('baseModel.emptyDesc', '注册一个 HuggingFace 仓库或上传本地权重即可开始')"
        :empty-action-text="tt('baseModel.create', '注册基座模型')"
        @empty-action="registerVisible = true"
      >
        <template #cell-name="{ value, row }">
          <div class="cell-main" :title="String(value)">
            <button class="link cell-main__link" type="button" @click="openDetail(row)">{{ value }}</button>
            <span class="cell-sub">{{ row.family || '-' }} · {{ row.parameterScale || row.provider || '-' }}</span>
          </div>
        </template>
        <template #cell-sourceRepoId="{ row }">
          <span class="source-badge" :title="row.source || ''">
            <span class="source-badge__icon">{{ sourceIcon(row.source) }}</span>
          </span>
        </template>
        <template #cell-status="{ value, row }">
          <StatusTag :status="String(value)" type="base-model" />
          <span
            v-if="row.assetSummary && row.assetSummary.total > 0 && row.assetSummary.schedulable === 0"
            class="asset-warn"
            :title="tt('baseModel.assetUnavailable', '无可调度变体（已阻止/隔离或待确认）')"
          >⚠</span>
        </template>
        <template #cell-latestPullTask="{ row }">
          <div v-if="row.latestPullTask" class="latest-pull" :title="pullTitle(row.latestPullTask)">
            <PullProgress
              class="latest-pull__bar"
              compact
              :progress="row.latestPullTask.progress"
              :status="row.latestPullTask.status"
              :downloaded-bytes="row.latestPullTask.downloadedBytes"
              :total-bytes="row.latestPullTask.totalBytes"
              :reused-bytes="row.latestPullTask.reusedBytes"
              :completed-files="row.latestPullTask.completedFiles"
              :total-files="row.latestPullTask.totalFiles"
              :retry-count="row.latestPullTask.retryCount"
              :rate="rate.rateOf(row.latestPullTask.id)"
              :eta="rate.etaOf(row.latestPullTask.id, row.latestPullTask.totalBytes || 0)"
            />
          </div>
          <span v-else>-</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link link--muted" type="button" @click.stop="onRowAction(row, 'detail')"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
            <span class="actions-sep" aria-hidden="true"></span>
            <button v-if="canPull()" class="link link--primary" type="button" @click.stop="openPull(row)"><PhCloudArrowDown :size="14" /> {{ tt('baseModel.pull', '拉取') }}</button>
            <button v-if="canRepoPull(row)" class="link link--primary" type="button" @click.stop="openPull(row)"><PhArrowsClockwise :size="14" /> {{ tt('baseModel.rerun', '重新运行') }}</button>
            <button v-if="canRetry(row)" class="link link--primary" type="button" @click.stop="onRetry(row)"><PhArrowsClockwise :size="14" /> {{ tt('baseModel.retry', '重试') }}</button>
            <button v-if="canPause(row)" class="link link--muted" type="button" @click.stop="onPause(row)"><PhPause :size="14" /> {{ tt('baseModel.pause', '暂停') }}</button>
            <button v-if="canResume(row)" class="link link--muted" type="button" @click.stop="onResume(row)"><PhPlay :size="14" /> {{ tt('baseModel.resume', '恢复') }}</button>
            <button class="link link--muted" type="button" @click.stop="onAnalyze(row)"><PhMagnifyingGlass :size="14" /> {{ hasAnalysis(row) ? tt('baseModel.asset.reanalyze', '重新分析') : tt('baseModel.asset.startAnalysis', '开始分析') }}</button>
            <button v-if="canCancel(row)" class="link link--danger" type="button" @click.stop="askCancel(row)"><PhX :size="14" /> {{ tt('baseModel.cancel', '取消') }}</button>
            <span class="actions-sep" aria-hidden="true"></span>
            <button class="link link--danger" type="button" @click.stop="onRowAction(row, 'delete')"><PhTrash :size="14" /> {{ tt('common.delete', '删除') }}</button>
          </div>
        </template>
      </DataTable>

      <PaginationBar
        :total="total"
        :page="page"
        :size="size"
        @update:page="onPageChange"
        @update:size="onSizeChange"
      />

      <div v-if="selected.length" class="batch-bar">
        <span>{{ tt('common.selected', '已选') }} {{ selected.length }} {{ tt('common.items', '项') }}</span>
        <button class="btn" type="button" @click="batchAction('pause')">{{ tt('baseModel.batchPause', '批量暂停') }}</button>
        <button class="btn" type="button" @click="batchAction('resume')">{{ tt('baseModel.batchResume', '批量恢复') }}</button>
        <button class="btn btn--danger" type="button" @click="batchAction('cancel')">{{ tt('baseModel.batchCancel', '批量取消') }}</button>
        <button class="btn btn--primary" type="button" @click="batchRetry">
          {{ tt('baseModel.batchRetry', '批量重试') }}
        </button>
        <button class="btn btn--danger" type="button" @click="batchDelete">
          {{ tt('baseModel.batchDelete', '批量删除') }}
        </button>
        <button class="btn" type="button" @click="selected = []">
          {{ tt('common.clearSelection', '取消选择') }}
        </button>
      </div>
    </template>

    <PullDialog
      :visible="pullVisible"
      :model="pullModel"
      @close="pullVisible = false"
      @success="onPullSuccess"
    />

    <RegisterBaseModelDialog
      :visible="registerVisible"
      @close="registerVisible = false"
      @success="onRegisterSuccess"
      @open="onRegisterOpen"
      @pulled="onRegisterPulled"
    />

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
.health-toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  font-size: var(--fs-small);
  color: var(--text-secondary);
  cursor: pointer;
  white-space: nowrap;
}
.health-toggle input { cursor: pointer; }
.health-inline {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.health-inline__title { display: inline-flex; align-items: center; gap: var(--space-1); color: var(--text-primary); font-weight: 600; }
.health-inline__item { font-variant-numeric: tabular-nums; }
.health-inline__item b { color: var(--text-primary); font-variant-numeric: tabular-nums; }
.health-inline__item .danger { color: var(--color-danger); }
.health-inline__item .warning { color: var(--color-warning); }
.latest-pull__bar { min-width: 0; }
/* 最近拉取：列内单行不折行，超出省略 + 气泡展示全文 */
:deep(.latest-pull .pull-progress__meta) { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
/* 名称/来源/权重/大小 列字号收细（含表头内容） */
:deep(.data-table__table tbody td:nth-child(2)),
:deep(.data-table__table tbody td:nth-child(3)),
:deep(.data-table__table tbody td:nth-child(4)),
:deep(.data-table__table tbody td:nth-child(5)) { font-size: 13px; }
/* 最近拉取列内容向下对齐 */
:deep(.data-table__table tbody td:nth-child(7)) { vertical-align: bottom; }
.asset-warn {
  margin-inline-start: var(--space-1);
  color: var(--color-warning);
  cursor: help;
}
.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}
.source-badge {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
}
.source-badge__icon {
  flex: none;
  font-size: 10px;
  font-weight: var(--fw-semibold);
  padding: 1px 4px;
  border-radius: var(--radius-sm);
  background: var(--color-primary-soft);
  color: var(--color-primary);
}
.latest-pull {
  display: block;
}
.latest-pull__bytes { font-size: 10px; }
.latest-pull__pct {
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.row-actions {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
  white-space: nowrap;
}
.row-actions .link { display: inline-flex; align-items: center; gap: 4px; }
.actions-sep { width: 1px; height: 14px; background: var(--border); }
/* 次级列（更新时间）与操作按钮字号收细；操作列靠右紧凑 */
:deep(.data-table__table th:last-child),
:deep(.data-table__table td:last-child) { padding-inline-end: var(--space-2); }
:deep(.data-table__table tbody td:nth-last-child(2)) { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
:deep(.data-table__table tbody td:last-child) .link { font-size: var(--fs-small); }
:deep(.data-table__table tbody td:last-child) .link svg { width: 13px; height: 13px; }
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
