<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * TrainingView 训练任务列表 —— 对照训练规划 第 2 步
 *
 * 筛选（名称/方法/状态）+ 分页 + 条件行操作（取消）+ 创建对话框；四态齐全。
 */
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowsClockwise, PhEye, PhPlus } from '@phosphor-icons/vue'
import {
  ConfirmDialog,
  DataTable,
  DropdownMenu,
  ErrorState,
  FilterDropdown,
  PageHeader,
  PaginationBar,
  RefreshControl,
  ProgressBar,
  SearchInput,
  StatusTag
} from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { usePageSize } from '@/composables/usePageSize'
import { useQueryState } from '@/composables/useQueryState'
import { cachedLookup } from '@/utils/lookupCache'
import { useEventStream } from '@/composables/useEventStream'
import { mergeById } from '@/utils/mergeRows'
import { announce } from '@/utils/announcer'
import { getTrainerRecipes, listTrainingJobs, type TrainerControlCapability, type TrainerRecipe } from '@/api/training'
import { listBaseModels } from '@/api/baseModels'
import { listDatasets } from '@/api/datasets'
import {
  BATCH_STATUSES,
  lifecycleActions,
  rowActionItems,
  runLifecycle
} from '@/composables/useTrainingLifecycle'
import type { TrainingJob, TrainingMethod, TrainingStatus } from '@/api/types'
import type { ColumnDef, SortOrder } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { useAssistantContext } from '@/composables/useAssistantContext'
import { pageFacts } from '@/components/assistant/contextSchema'

/** 列表行（附加基座模型/数据集名称与用时）。 */
interface TrainingRow extends TrainingJob {
  baseModelName?: string
  datasetName?: string
  durationSeconds?: number
}

const router = useRouter()
const route = useRoute()
const toast = useToast()
const { formatDate } = useLocale()

const rows = ref<TrainingRow[]>([])
const recipes = ref<TrainerRecipe[]>([])

const DEFAULT_CONTROL: TrainerControlCapability = {
  level: 'custom', cancel: true, pause: true, saveCheckpoint: true,
  periodicCheckpoint: true, resume: true, dynamicLr: true
}
const controlByTrainer = computed<Record<string, TrainerControlCapability>>(() => {
  const map: Record<string, TrainerControlCapability> = {}
  for (const r of recipes.value) {
    const c = r.capabilities?.control
    if (c) map[r.id] = c
  }
  return map
})

/** 行对应配方控制能力；未知配方按全能力兜底（兼容旧任务）。 */
function controlOf(row: TrainingJob): TrainerControlCapability {
  return controlByTrainer.value[String(row.trainerId ?? '')] ?? DEFAULT_CONTROL
}

/** 生命周期动作是否受配方能力支持。 */
function actionAllowed(row: TrainingJob, key: string): boolean {
  const c = controlOf(row)
  if (key === 'pause' || key === 'resume') return !!(c.pause || c.resume)
  if (key === 'cancel') return !!c.cancel
  return true
}

async function loadRecipes(): Promise<void> {
  try {
    recipes.value = await getTrainerRecipes()
  } catch {
    recipes.value = []
  }
}

// SSE 实时更新（轮询兜底）
const stream = useEventStream(['training-job'], (e) => {
  const d = e.data as Record<string, unknown>
  const row = rows.value.find((r) => String(r.id) === String(d.id))
  if (!row) return
  const prev = row.status
  if (typeof d.status === 'string') row.status = d.status as typeof row.status
  if (prev !== row.status) announce(tt('common.announceStatus', '状态已更新：{status}', { status: String(row.status) }))
  if (typeof d.progress === 'number') row.progress = d.progress
  if (d.retryCount != null) row.retryCount = Number(d.retryCount)
  if (typeof d.errorMessage === 'string') row.errorMessage = d.errorMessage
})
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('training', 10)
const loading = ref(false)
const failed = ref(false)

const VALID_TABS = ['all', 'active', 'failed', 'finished'] as const
const keyword = ref('')
const method = ref<string | null>(null)
const selected = ref<Array<string | number>>([])
const sortBy = ref('')
const sortOrder = ref<SortOrder>(null)

/** 创建入口：统一走向导。 */
function openCreate(): void {
  void router.push('/training/create')
}
const confirm = ref<{ visible: boolean; name: string; id: string }>({ visible: false, name: '', id: '' })
/** 生命周期动作确认（key 决定标题/文案/危险色/成功提示）。 */
const lifecycle = ref<{ visible: boolean; key: string; name: string; id: string }>({ visible: false, key: '', name: '', id: '' })

const methodOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: 'LoRA', value: 'lora' },
  { label: 'QLoRA', value: 'qlora' },
  { label: tt('trainingMethod.full', '全量微调'), value: 'full' },
  { label: 'DPO', value: 'dpo' },
  { label: tt('trainingMethod.pretrain', '预训练'), value: 'pretrain' }
]

/** 状态分组标签。 */
type StatusTab = 'all' | 'active' | 'failed' | 'finished'
const tab = ref<StatusTab>('all')
const tabOptions: Array<{ key: StatusTab; label: string }> = [
  { key: 'all', label: tt('training.tabAll', '全部') },
  { key: 'active', label: tt('training.tabActive', '进行中') },
  { key: 'failed', label: tt('training.tabFailed', '失败') },
  { key: 'finished', label: tt('training.tabFinished', '已结束') }
]
const TAB_STATUSES: Record<StatusTab, TrainingStatus[]> = {
  all: [],
  active: ['pending', 'queued', 'running', 'paused'],
  failed: ['failed'],
  finished: ['succeeded', 'cancelled', 'abandoned']
}

// 列表状态 ↔ URL query 双向同步（route.query 为单一事实源；配合路由 meta.queryKey 重挂载恢复）
const { sync: syncQuery } = useQueryState(
  { page, tab, keyword, method, size },
  { page: 1, tab: 'all', keyword: '', method: null, size: 10 }
)
// 非法 tab 兜底（URL 可被手工篡改）
if (!(VALID_TABS as readonly string[]).includes(tab.value)) tab.value = 'all'

const columns: ColumnDef<TrainingRow>[] = [
  { key: 'name', label: tt('training.name', '名称'), width: 153, fixed: 'left', sortable: true },
  { key: 'method', label: tt('training.method', '训练方法'), width: 90, sortable: true, formatter: (v) => tt(`trainingMethod.${v}`, String(v)) },
  { key: 'baseModelName', label: tt('training.baseModel', '基座模型'), width: 140, hideBelow: 1200, formatter: (v) => (v ? String(v) : '—') },
  { key: 'datasetName', label: tt('training.dataset', '数据集'), width: 130, hideBelow: 1280, formatter: (v) => (v ? String(v) : '—') },
  { key: 'status', label: tt('common.status', '状态'), width: 86, align: 'center', sortable: true },
  { key: 'mode', label: tt('training.mode', '运行模式'), width: 96, align: 'center', hideBelow: 1024 },
  { key: 'progress', label: tt('common.progress', '进度'), width: 72, align: 'center' },
  { key: 'durationSeconds', label: tt('training.duration', '用时'), width: 54, align: 'center', hideBelow: 1280, formatter: (v) => (v ? formatDuration(Number(v)) : '—') },
  { key: 'attempt', label: tt('training.attempt', '尝试'), width: 48, align: 'center' },
  { key: 'autoRetry', label: tt('training.autoRetry', '自动重试'), width: 63, align: 'center' },
  { key: 'checkpoint', label: tt('training.checkpoint', '检查点'), width: 63, align: 'center', hideBelow: 1100 },
  { key: 'createdAt', label: tt('training.createdAt', '创建时间'), width: 132, align: 'center', hideBelow: 1100, sortable: true, formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 120, fixed: 'right', align: 'right' }
]

/** ISO 时间 → `YYYY-MM-DD HH:MM:SS`（去毫秒与时区）。 */
function shortDateTime(iso?: string): string {
  if (!iso) return '—'
  const s = String(iso)
  const d = new Date(s)
  const p = (n: number): string => String(n).padStart(2, '0')
  if (Number.isNaN(d.getTime())) {
    return s.replace('T', ' ').replace(/\.\d+/, '').replace(/([+-]\d{2}:?\d{2}|Z)$/, '').trim()
  }
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

/** 秒 → 人类可读。 */
function formatDuration(seconds: number): string {
  if (!Number.isFinite(seconds)) return '—'
  if (seconds < 60) return `${seconds}s`
  const m = Math.floor(seconds / 60)
  const s = seconds % 60
  if (m < 60) return `${m}m${s}s`
  return `${Math.floor(m / 60)}h${m % 60}m`
}

/** 运行模式 → 展示文案。 */
function modeLabel(mode: string): string {
  const map: Record<string, string> = {
    'rocm-gpu': tt('training.modeGpu', 'GPU'),
    'cuda-gpu': tt('training.modeGpu', 'GPU'),
    cpu: 'CPU',
    'dry-run': 'Dry-run'
  }
  return map[mode] ?? mode
}

const sortedRows = computed(() => {
  if (!sortBy.value || !sortOrder.value) return rows.value
  const dir = sortOrder.value === 'asc' ? 1 : -1
  return [...rows.value].sort((a, b) => {
    const av = a[sortBy.value as keyof TrainingRow] ?? ''
    const bv = b[sortBy.value as keyof TrainingRow] ?? ''
    return av > bv ? dir : -dir
  })
})

/** 存在进行中任务（running/queued）。 */
const hasRunning = computed(() => rows.value.some((r) => r.status === 'running' || r.status === 'queued'))

/** 最近一次刷新是否静默（用于错误提示：仅非静默才弹 toast）。 */
let lastSilent = false

/** 训练任务列表统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const trainingList = useResourceList<TrainingRow>({
  namespace: 'trainingJobs:v1',
  keyParts: () => `${tab.value}|${page.value}|${size.value}|${keyword.value}|${method.value}`,
  fetch: async () => {
    failed.value = false
    const res = await listTrainingJobs({
      page: page.value,
      size: size.value,
      keyword: keyword.value || undefined,
      method: (method.value as TrainingMethod) || undefined,
      statuses: TAB_STATUSES[tab.value].length ? TAB_STATUSES[tab.value] : undefined
    })
    return { items: await enrich(res.items), total: res.total }
  },
  apply: (items, totalCount, silent) => {
    rows.value = silent ? mergeById(rows.value, items, (r) => String(r.id)) : items
    total.value = totalCount
    if (!silent) selected.value = []
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (value) => {
    loading.value = value
  },
  onError: (e) => {
    if (!lastSilent) {
      failed.value = true
      toast.error((e as Error).message)
    }
  }
})

async function fetchList(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await trainingList.refresh(silent, manual)
}

const auto = useAutoRefresh({
  key: 'training',
  fetch: (silent, manual) => fetchList(silent, manual),
  defaultInterval: 10,
  fastWhen: () => hasRunning.value && !stream.connected.value,
  fastInterval: 3
})

/** 合同基座模型/数据集名称；计算用时。 */
async function enrich(items: TrainingJob[]): Promise<TrainingRow[]> {
  const [bm, ds] = await Promise.all([
    cachedLookup('options:baseModels', 60_000, () => listBaseModels({ page: 1, size: 200 }).catch(() => ({ items: [] }))),
    cachedLookup('options:datasets', 60_000, () => listDatasets({ page: 1, size: 200 }).catch(() => ({ items: [] })))
  ])
  const bmMap = new Map(bm.items.map((m) => [m.id, m.name]))
  const dsMap = new Map(ds.items.map((d) => [d.id, d.name]))
  const now = Date.now()
  return items.map((j) => {
    const start = j.startedAt ? new Date(j.startedAt).getTime() : undefined
    const end = j.finishedAt ? new Date(j.finishedAt).getTime() : j.status === 'running' ? now : undefined
    return {
      ...j,
      baseModelName: bmMap.get(j.baseModelId),
      datasetName: dsMap.get(j.datasetId),
      durationSeconds: start && end ? Math.max(0, Math.round((end - start) / 1000)) : undefined
    }
  })
}

function onSearch(): void {
  page.value = 1
  syncQuery()
  void fetchList()
}
function onFilter(): void {
  page.value = 1
  syncQuery()
  void fetchList()
}

function onTab(value: StatusTab): void {
  tab.value = value
  page.value = 1
  syncQuery()
  void fetchList()
}
function onReset(): void {
  keyword.value = ''
  method.value = null
  tab.value = 'all'
  page.value = 1
  void syncQuery()
  void fetchList()
}
function askLifecycle(row: TrainingJob, key: string): void {
  lifecycle.value = { visible: true, key, name: row.name, id: row.id }
}

const lifecycleMeta = computed(() => {
  const row = rows.value.find((r) => r.id === lifecycle.value.id)
  const action = row ? lifecycleActions(row).find((a) => a.key === lifecycle.value.key) : undefined
  return action
})

async function doLifecycle(): Promise<void> {
  const meta = lifecycleMeta.value
  if (!meta) return
  try {
    await runLifecycle(meta.key, lifecycle.value.id)
    toast.success(meta.toast)
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    lifecycle.value.visible = false
  }
}

async function doCancel(): Promise<void> {
  // 兼容既有调用：统一走 doLifecycle
  lifecycle.value = { ...lifecycle.value, key: 'cancel' }
  await doLifecycle()
}

const TERMINAL = ['succeeded', 'cancelled', 'abandoned']
function menuItems(row: TrainingJob): Array<{ key: string; label: string; danger?: boolean }> {
  const items = rowActionItems(row).filter((item) => item.key === 'detail' || actionAllowed(row, item.key))
  items.splice(items.length - 1, 0, TERMINAL.includes(row.status)
    ? { key: 'view', label: tt('training.viewConfig', '查看配置') }
    : { key: 'edit', label: tt('common.edit', '编辑') })
  return items
}

function openDetail(jobId: string | number): void {
  void router.push({ path: `/training/${jobId}`, query: route.query })
}

function openEdit(row: TrainingJob): void {
  void router.push({ name: 'trainingCreate', query: { edit: row.id } })
}

function openView(row: TrainingJob): void {
  void router.push({ name: 'trainingCreate', query: { view: row.id } })
}

function onRowAction(row: TrainingJob, key: string): void {
  if (key === 'detail') void openDetail(row.id)
  else if (key === 'edit') openEdit(row)
  else if (key === 'view') openView(row)
  else askLifecycle(row, key)
}

/** 批量：动作→适用状态。 */
const batchBusy = ref(false)
const batchConfirm = ref<{ visible: boolean; key: string }>({ visible: false, key: '' })
const selectedRows = computed(() => rows.value.filter((r) => selected.value.includes(r.id)))

function batchLabel(key: string): string {
  const map: Record<string, string> = {
    resume: tt('trainingDetail.resume', '续跑'),
    retry: tt('trainingDetail.retry', '重试'),
    revive: tt('trainingDetail.revive', '复活'),
    cancel: tt('baseModel.cancel', '取消'),
    abandon: tt('trainingDetail.abandon', '放弃')
  }
  return map[key] ?? key
}

const batchActions = computed(() =>
  Object.keys(BATCH_STATUSES).map((key) => ({
    key,
    label: batchLabel(key),
    count: selectedRows.value.filter((r) =>
      BATCH_STATUSES[key].includes(r.status) && actionAllowed(r, key)).length,
    danger: key === 'cancel' || key === 'abandon'
  }))
)

function askBatch(key: string): void {
  if (batchActions.value.find((b) => b.key === key)?.count === 0) {
    toast.info(tt('training.batchNone', '所选任务无可用操作'))
    return
  }
  batchConfirm.value = { visible: true, key }
}

async function doBatch(): Promise<void> {
  const key = batchConfirm.value.key
  const targets = selectedRows.value.filter((r) =>
    BATCH_STATUSES[key].includes(r.status) && actionAllowed(r, key))
  batchBusy.value = true
  const results = await Promise.allSettled(targets.map((r) => runLifecycle(key, r.id)))
  const ok = results.filter((r) => r.status === 'fulfilled').length
  const fail = results.length - ok
  if (fail === 0) {
    toast.success(tt('training.batchResult', '成功 {ok}，失败 {fail}', { ok, fail }))
  } else {
    toast.error(tt('training.batchResult', '成功 {ok}，失败 {fail}', { ok, fail }))
  }
  batchBusy.value = false
  batchConfirm.value.visible = false
  selected.value = []
  await fetchList()
}

onMounted(() => {
  void fetchList()
  void loadRecipes()
})
useAssistantContext('training', () => pageFacts('/training', '训练任务', 'training', 'list', [
  { key: 'count', value: total.value, label: '任务数' }
], {}))
</script>

<template>
  <div>
    <PageHeader :title="tt('training.title', '训练任务')" :subtitle="tt('training.subtitle', '创建与跟踪微调任务')">
      <template #actions>
        <button class="btn btn--primary" type="button" @click="openCreate">
          <PhPlus :size="16" weight="bold" />
          {{ tt('training.create', '创建训练任务') }}
        </button>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <div class="tabs" role="tablist">
      <button
        v-for="item in tabOptions"
        :key="item.key"
        class="tabs__item"
        :class="{ 'is-active': tab === item.key }"
        type="button"
        role="tab"
        :aria-selected="tab === item.key"
        @click="onTab(item.key)"
      >
        {{ item.label }}
      </button>
    </div>

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('training.searchPlaceholder', '搜索任务名称')" @update:model-value="onSearch" />
      <span class="toolbar-sep" aria-hidden="true"></span>
      <FilterDropdown v-model="method" :options="methodOptions" :label="tt('training.method', '训练方法')" @update:model-value="onFilter" />
      <button class="btn" type="button" @click="onReset"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
    </div>

    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="() => fetchList()" />

    <template v-else>
      <div v-if="selected.length" class="batch-bar">
        <span class="batch-bar__count">{{ tt('training.batchSelected', '已选 {count} 项', { count: selected.length }) }}</span>
        <button
          v-for="b in batchActions"
          :key="b.key"
          class="btn"
          :class="{ 'btn--danger': b.danger }"
          type="button"
          :disabled="b.count === 0 || batchBusy"
          @click="askBatch(b.key)"
        >
          {{ b.label }} ({{ b.count }})
        </button>
        <button class="btn" type="button" @click="selected = []">{{ tt('training.batchClear', '清除选择') }}</button>
      </div>
      <DataTable
        v-model:selected="selected"
        v-model:sort-by="sortBy"
        v-model:sort-order="sortOrder"
        :columns="columns"
        :rows="sortedRows"
        :loading="loading"
        :selectable="true"
        :empty-title="tt('training.emptyTitle', '暂无训练任务')"
        :empty-description="tt('training.emptyDesc', '创建您的第一个训练任务')"
        :empty-action-text="tt('training.create', '创建训练任务')"
        @empty-action="openCreate"
      >
        <template #cell-name="{ value, row }">
          <div class="cell-main" :title="String(value)">
            <button class="link cell-main__link" type="button" @click="openDetail(row.id)">{{ value }}</button>
            <span class="cell-sub">{{ row.method }} · {{ row.baseModelName || '-' }}</span>
          </div>
        </template>
        <template #cell-baseModelName="{ value }">
          <span class="ellipsis" :title="value ? String(value) : ''">{{ value ? String(value) : '—' }}</span>
        </template>
        <template #cell-datasetName="{ value }">
          <span class="ellipsis" :title="value ? String(value) : ''">{{ value ? String(value) : '—' }}</span>
        </template>
        <template #cell-status="{ value }">
          <StatusTag :status="String(value)" type="training" />
        </template>
        <template #cell-mode="{ value, row }">
          <span v-if="value" class="mode-badge ellipsis" :title="`${modeLabel(String(value))}${row.precision ? ' · ' + row.precision : ''}`" :class="`mode-badge--${String(value)}`">
            {{ modeLabel(String(value)) }}<span v-if="row.precision"> · {{ row.precision }}</span>
          </span>
          <span v-else class="muted">—</span>
        </template>
        <template #cell-progress="{ row }">
          <ProgressBar v-if="row.status === 'running' || row.status === 'queued'" :value="row.progress" :status="row.status === 'queued' ? 'pending' : 'running'" :height="4" />
          <span v-else-if="row.status === 'succeeded'" class="ok">100% ✓</span>
          <span v-else class="muted">—</span>
        </template>
        <template #cell-createdAt="{ row }">
          <span class="cell-time">{{ shortDateTime(row.createdAt) }}</span>
        </template>
        <template #cell-attempt="{ row }">
          {{ (row.retryCount ?? 0) }}/{{ (row.maxRetries ?? 3) }}
        </template>
        <template #cell-autoRetry="{ row }">
          <span :class="row.autoRetry === false ? 'muted' : 'ok'">{{ row.autoRetry === false ? tt('training.no', '否') : tt('training.yes', '是') }}</span>
        </template>
        <template #cell-checkpoint="{ row }">
          <span v-if="row.checkpointPath" :title="row.checkpointPath" class="ok">{{ tt('training.yes', '是') }}</span>
          <span v-else class="muted">—</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link link--muted" type="button" @click.stop="openDetail(row.id)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
            <DropdownMenu :items="menuItems(row)" @select="(k) => onRowAction(row, k)" />
          </div>
        </template>
      </DataTable>

      <PaginationBar
        :total="total"
        :page="page"
        :size="size"
        @update:page="(p) => { page = p; syncQuery(); fetchList() }"
        @update:size="(s) => { size = s; page = 1; syncQuery(); fetchList() }"
      />
    </template>

    <ConfirmDialog
      v-model:visible="confirm.visible"
      :title="tt('training.cancelTitle', '取消训练任务')"
      :message="tt('training.cancelConfirm', '确定取消训练任务「{name}」？', { name: confirm.name })"
      danger
      @confirm="doCancel"
    />

    <ConfirmDialog
      v-model:visible="batchConfirm.visible"
      :title="tt('training.batchTitle', '批量操作')"
      :message="tt('training.batchConfirm', '确定对所选任务执行「{action}」？共 {count} 项。', { action: batchLabel(batchConfirm.key), count: batchActions.find((b) => b.key === batchConfirm.key)?.count ?? 0 })"
      :danger="batchConfirm.key === 'cancel' || batchConfirm.key === 'abandon'"
      @confirm="doBatch"
    />

    <ConfirmDialog
      v-model:visible="lifecycle.visible"
      :title="lifecycleMeta?.title || ''"
      :message="lifecycleMeta?.message || ''"
      :danger="lifecycleMeta?.danger"
      @confirm="doLifecycle"
    />
  </div>
</template>

<style scoped>
.tabs {
  display: flex;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
  border-bottom: 1px solid var(--border);
}
.tabs__item {
  border: none;
  background: none;
  padding: var(--space-2) var(--space-3);
  color: var(--text-secondary);
  cursor: pointer;
  border-bottom: 2px solid transparent;
}
.tabs__item.is-active {
  color: var(--color-primary);
  border-bottom-color: var(--color-primary);
  font-weight: 600;
}
.batch-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  margin-bottom: var(--space-3);
  background: var(--bg-subtle, var(--bg-surface));
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
}
.batch-bar__count { color: var(--text-secondary); font-size: var(--fs-small); }
.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}
.link-text {
  border: none;
  background: none;
  color: var(--color-primary);
  cursor: pointer;
  padding: 0;
}
.link {
  border: none;
  background: none;
  color: var(--color-primary);
  cursor: pointer;
}
.link--danger {
  color: var(--color-danger);
}
.link-text.ellipsis { max-width: 150px; }
.ellipsis { display: inline-block; max-width: 130px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
.toolbar-sep { width: 1px; height: 18px; background: var(--border); }
/* 列表字号一致性；操作列靠右紧凑 */
:deep(.data-table__table tbody td) { font-size: 13px; }
:deep(.data-table__table th:last-child),
:deep(.data-table__table td:last-child) { padding-inline-end: var(--space-2); }
.cell-time { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
.row-actions {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
}
.row-actions .link { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); }
.row-actions .link svg { width: 13px; height: 13px; }
.ok {
  color: var(--color-success);
}
.muted {
  color: var(--text-tertiary);
}
.mode-badge {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 1px var(--space-2);
  border-radius: var(--radius-sm);
  font-size: var(--fs-small);
  font-weight: var(--fw-medium);
  background: var(--bg-muted);
  color: var(--text-secondary);
}
.mode-badge--rocm-gpu,
.mode-badge--cuda-gpu {
  background: var(--color-primary-soft);
  color: var(--color-primary);
}
.mode-badge--cpu {
  background: var(--color-info-soft, var(--bg-muted));
  color: var(--color-info, var(--text-secondary));
}
.mode-badge--dry-run {
  background: var(--bg-muted);
  color: var(--text-tertiary);
}

@media (max-width: 768px) {
  .tabs { overflow-x: auto; }
  .toolbar { align-items: stretch; }
  .batch-bar { align-items: stretch; }
  .row-actions { flex-wrap: wrap; }
}
</style>