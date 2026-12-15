<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * PullTasksView 拉取任务列表 —— 对照规划文档 §2.4
 *
 * 自动轮询（3s，存在进行中任务时）、失焦暂停；进度条/状态标签/行操作。
 *
 * 后端缺口：无全局任务列表接口，listPullTasks 指向规划端点，当前会 404 → 错误态。
 */
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowsClockwise, PhEye, PhPause, PhPlay, PhTrash, PhX } from '@phosphor-icons/vue'
import {
  ConfirmDialog,
  DataTable,
  ErrorState,
  FilterDropdown,
  PageHeader,
  RefreshControl,
  PaginationBar,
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
import ModelTabs from '@/components/basemodel/ModelTabs.vue'
import { cancelPullTask, deletePullTask, listPullTasks, pausePullTask, resumePullTask, retryPullTask } from '@/api/pullTasks'
import { pullBaseModel } from '@/api/baseModels'
import { canCancelPull, canPausePull, canResumePull, canRetryPull, canRepoPull as allowRepoPull, isPullFailed, needsFastRefresh } from '@/utils/pullLifecycle'
import type { PullTask } from '@/api/types'
import type { ColumnDef, SortOrder } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { freshBytes } from '@/utils/pullRate'

const router = useRouter()
const toast = useToast()
const { formatDate } = useLocale()
const rate = useProgressRate()

const rows = ref<PullTask[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('pullTasks', 10)
const loading = ref(false)
const failed = ref(false)

const selected = ref<Array<string | number>>([])
const keyword = ref('')
const status = ref<string | number | null>(null)
const source = ref<string | number | null>(null)
const sortBy = ref('')
const sortOrder = ref<SortOrder>(null)

const confirmVisible = ref(false)
const confirmTarget = ref<PullTask | null>(null)
const deleteVisible = ref(false)
const deleteBatch = ref(false)
const deleteTarget = ref<PullTask | null>(null)

const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('pullTask.status.pending', '等待中'), value: 'pending' },
  { label: tt('pullTask.status.running', '下载中'), value: 'running' },
  { label: tt('pullTask.status.succeeded', '成功'), value: 'succeeded' },
  { label: tt('pullTask.status.failed', '失败'), value: 'failed' },
  { label: tt('pullTask.status.cancelled', '已取消'), value: 'cancelled' },
  { label: tt('pullTask.status.paused', '已暂停'), value: 'paused' },
  { label: tt('pullTask.status.abandoned', '已放弃'), value: 'abandoned' }
]
const sourceOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: 'HuggingFace', value: 'hf' },
  { label: 'ModelScope', value: 'modelscope' }
]

const columns: ColumnDef<PullTask>[] = [
  { key: 'baseModelName', label: tt('pullTask.modelName', '基座模型名称'), width: 260, fixed: 'left', formatter: (v) => (v ? String(v) : '—') },
  { key: 'source', label: tt('pullTask.source', '来源'), width: 72, align: 'center' },
  { key: 'progress', label: tt('common.progress', '进度'), width: 360, align: 'center' },
  { key: 'status', label: tt('common.status', '状态'), width: 140, align: 'center' },
  { key: 'createdAt', label: tt('pullTask.startedAt', '开始时间'), width: 180, align: 'center', formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 210, fixed: 'right', align: 'right' }
]

/** 来源图标文字：hf→HF，modelscope→MS，其余取首字母。 */
function sourceIcon(source: string | undefined): string {
  const s = (source ?? '').toLowerCase()
  if (s === 'hf' || s === 'huggingface') return 'HF'
  if (s === 'modelscope' || s === 'ms') return 'MS'
  if (s === 'upload') return 'UP'
  return (source ?? '?').slice(0, 2).toUpperCase()
}

const sortedRows = computed(() => {
  if (!sortBy.value || !sortOrder.value) return rows.value
  const dir = sortOrder.value === 'asc' ? 1 : -1
  return [...rows.value].sort((a, b) => {
    const av = a[sortBy.value as keyof PullTask] ?? ''
    const bv = b[sortBy.value as keyof PullTask] ?? ''
    return av > bv ? dir : -dir
  })
})

const hasRunning = computed(() => rows.value.some((t) => needsFastRefresh(t.status)))

/** 拉取任务列表统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const pullList = useResourceList<PullTask>({
  namespace: 'pullTasks:v1',
  keyParts: () => `${page.value}|${size.value}|${keyword.value}|${status.value}|${source.value}`,
  fetch: async () => {
    failed.value = false
    const res = await listPullTasks({
      page: page.value,
      size: size.value,
      keyword: keyword.value || undefined,
      status: status.value ? String(status.value) : undefined,
      source: source.value ? String(source.value) : undefined
    })
    return { items: res.items, total: res.total }
  },
  apply: (items, totalCount, silent) => {
    if (silent) {
      const byId = new Map(rows.value.map((x) => [String(x.id), x]))
      rows.value = items.map((x) => {
        const old = byId.get(String(x.id))
        if (old) { Object.assign(old, x); return old }
        return x
      })
    } else {
      rows.value = items
      selected.value = []
    }
    rows.value.forEach((x) => {
      if (x.status !== 'failed' && x.status !== 'abandoned') x.errorMessage = ''
      if (x.status === 'running' || x.status === 'paused') rate.track(x.id, freshBytes(x.downloadedBytes, x.reusedBytes))
    })
    total.value = totalCount
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (value) => {
    loading.value = value
  },
  onError: (e) => {
    failed.value = true
    if (import.meta.env.DEV) console.warn('[PULL-TASKS] load failed:', (e as Error).message)
  }
})

/** 拉取数据（silent=后台静默；manual=手动刷新显示加载态）。 */
async function fetchList(silent = false, manual = false): Promise<void> {
  await pullList.refresh(silent, manual)
}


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
  status.value = null
  source.value = null
  page.value = 1
  void fetchList()
}

function canCancel(row: PullTask): boolean {
  return canCancelPull(row.status)
}
function canPause(row: PullTask): boolean {
  return canPausePull(row.status)
}
function canResume(row: PullTask): boolean {
  return canResumePull(row.status)
}
function canRetry(row: PullTask): boolean {
  return canRetryPull(row.status)
}
function canRepoPull(row: PullTask): boolean {
  return allowRepoPull(row.status)
}
function isFailed(row: PullTask): boolean {
  return isPullFailed(row.status)
}
/** 放弃后重新拉取：以原基模触发新任务。 */
async function onRepoPull(row: PullTask): Promise<void> {
  try {
    await pullBaseModel(String(row.baseModelId), {})
    toast.success(tt('baseModel.pullCreated', '拉取任务已创建'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function batchAction(kind: 'cancel' | 'pause' | 'resume' | 'retry'): Promise<void> {
  const targets = rows.value.filter((r) => selected.value.includes(r.id))
  for (const r of targets) {
    try {
      if (kind === 'cancel') await cancelPullTask(r.id)
      else if (kind === 'pause') await pausePullTask(r.id)
      else if (kind === 'resume') await resumePullTask(r.id)
      else await retryPullTask(r.id)
    } catch (e) { toast.error(`${r.id}: ${(e as Error).message}`) }
  }
  const label: Record<string, string> = { cancel: '取消', pause: '暂停', resume: '恢复', retry: '重试' }
  toast.success(`${tt('baseModel.batch', '批量')}${label[kind]} OK`)
  await fetchList()
}

function askBatchDelete(): void {
  deleteBatch.value = true
  deleteTarget.value = null
  deleteVisible.value = true
}

function askCancel(row: PullTask): void {
  confirmTarget.value = row
  confirmVisible.value = true
}

async function doCancel(): Promise<void> {
  const task = confirmTarget.value
  if (!task) return
  try {
    await cancelPullTask(task.id)
    toast.success(tt('pullTask.cancelled', '任务已取消'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    confirmVisible.value = false
    confirmTarget.value = null
  }
}

/** 暂停（保留断点）。 */
async function onPause(row: PullTask): Promise<void> {
  try { await pausePullTask(row.id); toast.success(tt('baseModel.paused', '已暂停')); await fetchList() } catch (e) { toast.error((e as Error).message) }
}
/** 恢复（从断点继续）。 */
async function onResume(row: PullTask): Promise<void> {
  try { await resumePullTask(row.id); toast.success(tt('baseModel.resumed', '已恢复')); await fetchList() } catch (e) { toast.error((e as Error).message) }
}
/** 删除：先确认。 */
function askDelete(row: PullTask): void {
  deleteTarget.value = row
  deleteVisible.value = true
}
async function doDelete(): Promise<void> {
  const task = deleteTarget.value
  deleteVisible.value = false
  if (!task) return
  try { await deletePullTask(task.id); toast.success(tt('common.deleted', '已删除')); await fetchList() } catch (e) { toast.error((e as Error).message) } finally { deleteTarget.value = null }
}

async function retry(row: PullTask): Promise<void> {
  try {
    await retryPullTask(row.id)
    toast.success(tt('baseModel.retrySubmitted', '已重试，复用原任务继续拉取'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

const stream = useEventStream(['pull-task'], (e) => {
  const d = e.data as Record<string, unknown>
  const row = rows.value.find((r) => String(r.id) === String(d.id))
  if (!row) return
  const prev = row.status
  if (typeof d.status === 'string') row.status = d.status as typeof row.status
  if (prev !== row.status) announce(tt('pullTask.announce', '拉取任务 {id}：{status}', { id: String(row.id).slice(-6), status: String(row.status) }))
  if (typeof d.progress === 'number') row.progress = d.progress
  if (d.downloadedBytes != null) row.downloadedBytes = Number(d.downloadedBytes)
  if (d.totalBytes != null) row.totalBytes = Number(d.totalBytes)
  if (d.reusedBytes != null) row.reusedBytes = Number(d.reusedBytes)
  if (d.completedFiles != null) row.completedFiles = Number(d.completedFiles)
  if (d.totalFiles != null) row.totalFiles = Number(d.totalFiles)
  if (d.retryCount != null) row.retryCount = Number(d.retryCount)
  if (row.status !== 'failed' && row.status !== 'abandoned') row.errorMessage = ''
  if (row.status === 'running' || row.status === 'paused') {
    rate.track(String(row.id), freshBytes(row.downloadedBytes, row.reusedBytes), d.speedBps as number | undefined)
  }
})

const auto = useAutoRefresh({ key: 'pullTasks', fetch: (silent, manual) => fetchList(silent, manual), defaultInterval: 15, fastWhen: () => hasRunning.value && !stream.connected.value, fastInterval: 2 })

// SSE 实时更新（轮询兜底）

</script>

<template>
  <div>
    <PageHeader
      :title="tt('pullTask.title', '拉取任务')"
      :subtitle="tt('pullTask.subtitle', '查看下载进度与状态')"
    >
      <template #actions>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v) => (auto.enabled.value = v)"
          @update:interval="(v) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <ModelTabs />

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('pullTask.searchPlaceholder', '搜索任务ID/仓库')" @update:model-value="onSearch" />
      <FilterDropdown v-model="status" :options="statusOptions" :label="tt('common.status', '状态')" @update:model-value="onFilter" />
      <FilterDropdown v-model="source" :options="sourceOptions" :label="tt('common.source', '来源')" @update:model-value="onFilter" />
      <button class="btn" type="button" @click="onReset">{{ tt('common.reset', '重置') }}</button>
    </div>

    <ErrorState v-if="failed && !loading" @retry="fetchList" />

    <template v-else>
      <DataTable
      v-model:selected="selected"
      :selectable="true"
      v-model:sort-by="sortBy"
      v-model:sort-order="sortOrder"
      :columns="columns"
      :rows="sortedRows"
      :loading="loading"
      :empty-title="tt('pullTask.emptyTitle', '还没有拉取任务')"
      :empty-description="tt('pullTask.emptyDesc', '去基座模型发起第一次拉取')"
      :empty-action-text="tt('pullTask.goBaseModels', '前往基座模型')"
      @empty-action="router.push('/base-models')"
    >
      <template #cell-baseModelName="{ value, row }">
        <div class="cell-main" :title="value || row.repoId || ''">
          <router-link class="link cell-main__link name-link" :to="`/base-models/${row.baseModelId}`">{{ value || '—' }}</router-link>
          <span v-if="row.repoId" class="cell-sub">{{ row.repoId }}</span>
        </div>
      </template>
      <template #cell-source="{ row }">
        <span class="source-badge" :title="row.source === 'modelscope' ? 'ModelScope' : 'HuggingFace'">
          <span class="source-badge__icon">{{ sourceIcon(row.source) }}</span>
        </span>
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
          :retry-count="row.retryCount"
          :rate="rate.rateOf(row.id)"
          :eta="rate.etaOf(row.id, row.totalBytes || 0)"
        />
      </template>
      <template #cell-status="{ row }">
        <StatusTag :status="String(row.status)" type="pull-task" />
        <span v-if="isFailed(row)" class="muted auto-retry">{{ tt('pullTask.autoRetrying', '自动重试中') }}</span>
      </template>
      <template #cell-actions="{ row }">
        <div class="row-actions">
          <button class="link link--muted" type="button" @click="router.push(`/pull-tasks/${row.id}`)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
          <span v-if="canRepoPull(row) || canRetry(row) || canPause(row) || canResume(row) || canCancel(row)" class="actions-sep" aria-hidden="true"></span>
          <button v-if="canRepoPull(row)" class="link link--primary" type="button" @click="onRepoPull(row)"><PhArrowsClockwise :size="14" /> {{ tt('baseModel.rerun', '重新运行') }}</button>
          <button v-if="canRetry(row)" class="link link--primary" type="button" @click="retry(row)"><PhArrowsClockwise :size="14" /> {{ tt('baseModel.retry', '重试') }}</button>
          <button v-if="canPause(row)" class="link link--muted" type="button" @click="onPause(row)"><PhPause :size="14" /> {{ tt('baseModel.pause', '暂停') }}</button>
          <button v-if="canResume(row)" class="link link--muted" type="button" @click="onResume(row)"><PhPlay :size="14" /> {{ tt('baseModel.resume', '恢复') }}</button>
          <button v-if="canCancel(row)" class="link link--danger" type="button" @click="askCancel(row)"><PhX :size="14" /> {{ tt('baseModel.cancel', '取消') }}</button>
          <span class="actions-sep" aria-hidden="true"></span>
          <button class="link link--danger" type="button" @click="askDelete(row)"><PhTrash :size="14" /> {{ tt('common.delete', '删除') }}</button>
        </div>
      </template>
    </DataTable>

      <div v-if="selected.length" class="batch-bar">
        <span class="muted">{{ tt('common.selected', '已选') }} {{ selected.length }}</span>
        <button class="btn" type="button" @click="batchAction('pause')">{{ tt('baseModel.batchPause', '批量暂停') }}</button>
        <button class="btn" type="button" @click="batchAction('resume')">{{ tt('baseModel.batchResume', '批量恢复') }}</button>
        <button class="btn btn--danger" type="button" @click="batchAction('cancel')">{{ tt('baseModel.batchCancel', '批量取消') }}</button>
        <button class="btn btn--primary" type="button" @click="batchAction('retry')">{{ tt('baseModel.batchRetry', '批量重试') }}</button>
        <button class="btn btn--danger" type="button" @click="askBatchDelete">{{ tt('baseModel.batchDelete', '批量删除') }}</button>
        <button class="btn" type="button" @click="selected = []">{{ tt('common.clearSelection', '取消选择') }}</button>
      </div>

      <PaginationBar
        :total="total"
        :page="page"
        :size="size"
        @update:page="(p) => { page = p; fetchList() }"
        @update:size="(s) => { size = s; page = 1; fetchList() }"
      />
    </template>

    <ConfirmDialog
      v-model:visible="confirmVisible"
      :title="tt('pullTask.cancelTitle', '取消任务')"
      :message="tt('pullTask.cancelConfirm', '确定要取消任务 {taskId} 吗？', { taskId: confirmTarget?.id ?? '' })"
      danger
      @confirm="doCancel"
    />
    <ConfirmDialog
      v-model:visible="deleteVisible"
      :title="tt('common.delete', '删除')"
      :message="tt('pullTask.deleteConfirm', '确定删除拉取任务 {taskId} 吗？进行中任务会先被取消。', { taskId: deleteTarget?.id ?? '' })"
      danger
      @confirm="doDelete"
    />
  </div>
</template>

<style scoped>
.progress-cell { display: flex; flex-direction: column; gap: 2px; }
.progress-cell__meta { font-size: 11px; white-space: nowrap; }
.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}
.source-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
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
.name-link {
  color: var(--color-primary);
  text-decoration: none;
}
.name-link:hover {
  text-decoration: underline;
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
/* 操作列靠右紧凑：减少末尾内边距 */
:deep(.data-table__table th:last-child),
:deep(.data-table__table td:last-child) { padding-inline-end: var(--space-2); }
/* 次级列（开始时间）与操作按钮字号收细，提升设计感 */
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
.auto-retry { font-size: var(--fs-small); margin-left: var(--space-1); }
.batch-bar { display: flex; align-items: center; gap: var(--space-3); margin: var(--space-3) 0; flex-wrap: wrap; }
</style>
