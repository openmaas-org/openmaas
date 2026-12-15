<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * CompressView 模型压缩列表 —— 对照压缩模块 第 2 步
 *
 * 筛选（名称/方法/状态）+ 分页 + 条件取消 + 创建对话框 + 四态。
 */
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowsClockwise, PhEye, PhFunnelSimple, PhPlus } from '@phosphor-icons/vue'
import {
  ConfirmDialog,
  CopyButton,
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
import { useReferenceResolver, type ReferenceKind } from '@/composables/useReferenceResolver'
import CreateCompressionDialog from './CreateCompressionDialog.vue'
import CompressionPlanCompareDialog from './CompressionPlanCompareDialog.vue'
import { cancelCompressJob, listCompressJobs } from '@/api/compress'
import { cloneCompressionPlan } from '@/api/compressionPlan'
import type { CompressMethod, CompressStatus, CompressionJob } from '@/api/types'
import type { ColumnDef, SortOrder } from '@/types/ui'
import { tt } from '@/utils/i18nText'

const toast = useToast()
const route = useRoute()
const router = useRouter()
const { formatDate } = useLocale()

const rows = ref<CompressionJob[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('compress', 10)
const loading = ref(false)
const failed = ref(false)

const keyword = ref('')
const method = ref<string | number | null>(null)
const status = ref<string | number | null>(null)
const createdFrom = ref('')
const createdTo = ref('')
const selected = ref<Array<string | number>>([])
const sortBy = ref('')
const sortOrder = ref<SortOrder>(null)

// 列表筛选/分页从 URL 恢复；useQueryState 不适用：create 深链也使用 method。
const queryPage = Number(route.query.page)
const querySize = Number(route.query.size)
if (Number.isFinite(queryPage) && queryPage > 0) page.value = queryPage
if (Number.isFinite(querySize) && querySize > 0) size.value = querySize
keyword.value = route.query.q ? String(route.query.q) : ''
method.value = route.query.fm ? String(route.query.fm) : null
status.value = route.query.fs ? String(route.query.fs) : null
createdFrom.value = route.query.ff ? String(route.query.ff) : ''
createdTo.value = route.query.ft ? String(route.query.ft) : ''

const initialCreate = ref({
  sourceArtifactId: route.query.sourceArtifactId ? String(route.query.sourceArtifactId) : '',
  calibrationDatasetId: route.query.calibrationDatasetId ? String(route.query.calibrationDatasetId) : '',
  method: route.query.method ? String(route.query.method) : ''
})
const createVisible = ref(Boolean(initialCreate.value.sourceArtifactId
  || initialCreate.value.calibrationDatasetId || initialCreate.value.method))
const confirm = ref<{ visible: boolean; id: string; name: string }>({ visible: false, id: '', name: '' })
const compareVisible = ref(false)
const advancedFiltersVisible = ref(false)
const copyConfirm = ref<{ visible: boolean; row: CompressionJob | null }>({ visible: false, row: null })
const references = useReferenceResolver()
const batchCancelVisible = ref(false)
const batchCancelling = ref(false)
const selectedPlanIds = computed(() => [...new Set(rows.value
  .filter((row) => selected.value.includes(row.id) && row.planId)
  .map((row) => String(row.planId))) ])
const canCompare = computed(() => selectedPlanIds.value.length >= 2 && selectedPlanIds.value.length <= 5)
const selectedCancelable = computed(() => rows.value.filter((row) =>
  selected.value.includes(row.id) && canCancel(row)))

/** 打开批量取消确认。 */
function askBatchCancel(): void {
  if (!selectedCancelable.value.length) return
  batchCancelVisible.value = true
}

/** 批量取消压缩任务；部分失败展示结果。 */
async function doBatchCancel(): Promise<void> {
  const targets = [...selectedCancelable.value]
  batchCancelling.value = true
  const results = await Promise.allSettled(targets.map((row) => cancelCompressJob(row.id)))
  const ok = results.filter((r) => r.status === 'fulfilled').length
  batchCancelling.value = false
  batchCancelVisible.value = false
  if (ok === targets.length) {
    toast.success(tt('compress.batchCancelled', '已取消 {ok} 个任务', { ok }))
  } else {
    toast.error(tt('compress.batchCancelPartial', '已取消 {ok}/{total}，部分失败', {
      ok, total: targets.length
    }))
  }
  await fetchList()
}

/** 打开方案对比。 */
function openCompare(): void {
  if (!canCompare.value) {
    toast.error(tt('compressCompare.selectHint', '请选择 2–5 个带执行计划的压缩任务'))
    return
  }
  compareVisible.value = true
}

const methodOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: 'AWQ', value: 'awq' },
  { label: 'GPTQ', value: 'gptq' },
  { label: 'GGUF', value: 'gguf' },
  { label: tt('compressMethod.prune', '剪枝'), value: 'prune' }
]
const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('compressStatus.pending', '等待中'), value: 'pending' },
  { label: tt('compressStatus.queued', '排队中'), value: 'queued' },
  { label: tt('compressStatus.running', '压缩中'), value: 'running' },
  { label: tt('compressStatus.succeeded', '成功'), value: 'succeeded' },
  { label: tt('compressStatus.failed', '失败'), value: 'failed' },
  { label: tt('compressStatus.cancelled', '已取消'), value: 'cancelled' }
]

const columns: ColumnDef<CompressionJob>[] = [
  { key: 'name', label: tt('compress.name', '任务'), width: 220, fixed: 'left', sortable: true },
  { key: 'method', label: tt('compress.compression', '压缩'), width: 140, align: 'center', sortable: true },
  { key: 'status', label: tt('compress.statusProgress', '状态/进度'), width: 150, align: 'center', sortable: true },
  { key: 'sourceArtifactId', label: tt('compress.source', '源'), width: 230, hideBelow: 900 },
  { key: 'calibrationDatasetId', label: tt('compress.calibration', '校准集'), width: 210, hideBelow: 1100 },
  { key: 'outputArtifactId', label: tt('compress.outputArtifact', '产物'), width: 210, hideBelow: 1200 },
  { key: 'createdAt', label: tt('training.createdAt', '创建时间'), width: 140, align: 'center', sortable: true, hideBelow: 760, formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 82, fixed: 'right', align: 'right' }
]

/** ISO 时间 → `YYYY-MM-DD HH:MM:SS`（去毫秒与时区）。 */
function shortDateTime(iso?: string): string {
  if (!iso) return '—'
  const d = new Date(iso)
  const p = (n: number): string => String(n).padStart(2, '0')
  if (Number.isNaN(d.getTime())) return String(iso).replace('T', ' ').slice(0, 19)
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

/** 源类型：优先制品，其次基模。 */
function sourceKind(row: CompressionJob): ReferenceKind {
  return row.sourceArtifactId ? 'artifact' : 'model'
}

/** 源 ID：制品优先，退回基模。 */
function sourceId(row: CompressionJob): string {
  return row.sourceArtifactId || row.sourceModelId || ''
}

/** 资源短 ID；完整 ID 放到 tooltip / 复制按钮。 */
function shortId(id: string): string {
  return id.length > 14 ? `${id.slice(0, 6)}…${id.slice(-4)}` : id
}

/** 资源显示名；未解析时保留可识别的 ID。 */
function refName(kind: ReferenceKind, id?: string): string {
  if (!id) return ''
  return references.get(kind, id)?.name || `#${shortId(id)}`
}

/** 资源名称是否仍在解析。 */
function refPending(kind: ReferenceKind, id?: string): boolean {
  return Boolean(id && !references.get(kind, id) && !references.isFailed(kind, id))
}

/** 资源 tooltip：名称 + 完整 ID + 类型。 */
function refTooltip(kind: ReferenceKind, id?: string): string {
  if (!id) return ''
  const label = kind === 'artifact'
    ? tt('compress.sourceArtifact', '源制品')
    : kind === 'dataset'
      ? tt('compress.calibration', '校准集')
      : tt('compress.sourceModel', '源基模')
  const name = references.get(kind, id)?.name
  if (!name) {
    return references.isFailed(kind, id)
      ? `${label} #${id}（名称解析失败，点击查看详情）`
      : `${label} #${id}`
  }
  return `${label}：${name}
#${id}`
}

/** 跳转资源详情。 */
function refRoute(kind: ReferenceKind, id: string): string {
  if (kind === 'dataset') return `/datasets/${id}`
  if (kind === 'model') return `/base-models/${id}`
  return `/artifacts/${id}`
}

/** 批量补齐当前页资源名称；不阻塞列表渲染。 */
function enrichReferences(items: CompressionJob[]): void {
  const refs: Array<{ kind: ReferenceKind; id: string }> = []
  for (const row of items) {
    const source = sourceId(row)
    if (source) refs.push({ kind: sourceKind(row), id: source })
    if (row.calibrationDatasetId) {
      refs.push({ kind: 'dataset', id: row.calibrationDatasetId })
    }
    if (row.outputArtifactId) {
      refs.push({ kind: 'artifact', id: row.outputArtifactId })
    }
  }
  references.enqueue(refs)
}

/** 方法/精度合并后的说明。 */
function methodTooltip(row: CompressionJob): string {
  const method = row.method ? tt(`compressMethod.${row.method}`, row.method) : '—'
  const quant = row.targetQuant ? tt(`targetQuant.${row.targetQuant}`, row.targetQuant) : ''
  return quant ? `${method} · ${quant}` : method
}

/** 方法与精度展示。 */
function methodLabel(row: CompressionJob): string {
  const method = row.method ? tt(`compressMethod.${row.method}`, String(row.method)) : '—'
  const quant = row.targetQuant ? tt(`targetQuant.${row.targetQuant}`, String(row.targetQuant)) : ''
  return quant ? `${method} · ${quant}` : method
}

/** 行操作菜单：次要操作收纳，避免按钮堆叠。 */
function rowMenuItems(row: CompressionJob) {
  const items = [
    ...(row.planId ? [{ key: 'view-plan', label: tt('compress.viewPlan', '查看方案') }] : []),
    ...(row.planId && row.status !== 'running'
      ? [{ key: 'copy-plan', label: tt('compress.copyPlan', '复制方案') }]
      : []),
    ...(canCancel(row) ? [{ key: 'cancel', label: tt('compress.cancel', '取消任务'), danger: true }] : [])
  ]
  return items
}

function onRowMenu(row: CompressionJob, key: string): void {
  if (key === 'view-plan' && row.planId) {
    void router.push(`/compress/plans/${row.planId}`)
  } else if (key === 'copy-plan') {
    askCopyPlan(row)
  } else if (key === 'cancel') {
    ask(row)
  }
}

const sortedRows = computed(() => {
  if (!sortBy.value || !sortOrder.value) return rows.value
  const dir = sortOrder.value === 'asc' ? 1 : -1
  return [...rows.value].sort((a, b) => {
    const av = a[sortBy.value as keyof CompressionJob] ?? ''
    const bv = b[sortBy.value as keyof CompressionJob] ?? ''
    return av > bv ? dir : -dir
  })
})

/** 最近一次刷新是否静默（用于错误提示：仅非静默才弹 toast）。 */
let lastSilent = false

/** 压缩任务列表统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const compressList = useResourceList<CompressionJob>({
  namespace: 'compressJobs:v1',
  keyParts: () => `${page.value}|${size.value}|${keyword.value}|${method.value}|${status.value}|${createdFrom.value}|${createdTo.value}`,
  fetch: async () => {
    failed.value = false
    const res = await listCompressJobs({
      page: page.value,
      size: size.value,
      keyword: keyword.value || undefined,
      method: (method.value as CompressMethod) || undefined,
      status: (status.value as CompressStatus) || undefined,
      createdFrom: createdFrom.value || undefined,
      createdTo: createdTo.value || undefined
    })
    return { items: res.items, total: res.total }
  },
  apply: (items, totalCount, silent) => {
    rows.value = items
    total.value = totalCount
    enrichReferences(items)
    if (!silent) selected.value = []
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (value) => {
    loading.value = value
  },
  onError: (e) => {
    if (lastSilent) {
      if (import.meta.env.DEV) console.warn('[Polling] fetch failed:', e)
    } else {
      failed.value = true
      toast.error((e as Error).message)
    }
  }
})

async function fetchList(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await compressList.refresh(silent, manual)
}

/** 处于过渡态（需轮询）的任务。 */
const hasTransitioning = computed(() =>
  rows.value.some((j) => j.status === 'pending' || j.status === 'queued' || j.status === 'running')
)

const auto = useAutoRefresh({
  key: 'compress',
  fetch: (silent, manual) => fetchList(silent, manual),
  defaultInterval: 10,
  fastWhen: () => hasTransitioning.value,
  fastInterval: 3
})

/** 筛选/分页写回 URL；create 深链参数保持不变。 */
function syncQuery(): void {
  const query: Record<string, string> = { ...route.query } as Record<string, string>
  for (const key of ['page', 'size', 'q', 'fm', 'fs', 'ff', 'ft']) delete query[key]
  if (page.value !== 1) query.page = String(page.value)
  if (size.value !== 10) query.size = String(size.value)
  if (keyword.value) query.q = keyword.value
  if (method.value) query.fm = String(method.value)
  if (status.value) query.fs = String(status.value)
  if (createdFrom.value) query.ff = createdFrom.value
  if (createdTo.value) query.ft = createdTo.value
  void router.replace({ query })
}

// 浏览器前进/后退时反向恢复筛选；与自身写回相同则跳过，避免重复请求。
watch(() => route.query, (q) => {
  const nextPage = Number(q.page) > 0 ? Number(q.page) : 1
  const nextSize = Number(q.size) > 0 ? Number(q.size) : 10
  const nextKeyword = q.q ? String(q.q) : ''
  const nextMethod = q.fm ? String(q.fm) : null
  const nextStatus = q.fs ? String(q.fs) : null
  const nextFrom = q.ff ? String(q.ff) : ''
  const nextTo = q.ft ? String(q.ft) : ''
  if (nextPage === page.value && nextSize === size.value && nextKeyword === keyword.value
    && nextMethod === (method.value == null ? null : String(method.value))
    && nextStatus === (status.value == null ? null : String(status.value))
    && nextFrom === createdFrom.value && nextTo === createdTo.value) return
  page.value = nextPage
  size.value = nextSize
  keyword.value = nextKeyword
  method.value = nextMethod
  status.value = nextStatus
  createdFrom.value = nextFrom
  createdTo.value = nextTo
  void fetchList()
})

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
function onReset(): void {
  keyword.value = ''
  method.value = null
  status.value = null
  createdFrom.value = ''
  createdTo.value = ''
  page.value = 1
  syncQuery()
  void fetchList()
}

function canCancel(row: CompressionJob): boolean {
  return row.status === 'pending' || row.status === 'queued' || row.status === 'running'
}
function ask(row: CompressionJob): void {
  confirm.value = { visible: true, id: row.id, name: row.name }
}
async function doCancel(): Promise<void> {
  try {
    await cancelCompressJob(confirm.value.id)
    toast.success(tt('compress.cancelSuccess', '已取消'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    confirm.value.visible = false
  }
}
function openDetail(row: CompressionJob): void {
  void router.push(`/compress/${row.id}`)
}

/** 复制方案前确认；复制的是方案草稿，不是任务/产物。 */
function askCopyPlan(row: CompressionJob): void {
  if (!row.planId) return
  copyConfirm.value = { visible: true, row }
}

/** 确认后复制方案并进入画布编辑。 */
async function doCopyPlan(): Promise<void> {
  const row = copyConfirm.value.row
  if (!row?.planId) return
  try {
    const cloned = await cloneCompressionPlan(row.planId)
    toast.success(tt('compress.planCopied', '方案已复制，请确认后运行'))
    void router.push(`/compress/plans/${cloned.plan.id}/edit`)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    copyConfirm.value = { visible: false, row: null }
  }
}

/** 关闭创建弹窗并清理深链预填，避免下次重复带入。 */
function closeCreate(): void {
  createVisible.value = false
  initialCreate.value = { sourceArtifactId: '', calibrationDatasetId: '', method: '' }
}

onMounted(() => {
  if (initialCreate.value.sourceArtifactId
      || initialCreate.value.calibrationDatasetId || initialCreate.value.method) {
    void router.replace({ path: '/compress' })
  }
})


</script>

<template>
  <div>
    <PageHeader :title="tt('compress.title', '压缩任务')" :subtitle="tt('compress.subtitle', '量化/剪枝/蒸馏生成压缩制品')">
      <template #actions>
        <button class="btn btn--primary" type="button" @click="createVisible = true">
          <PhPlus :size="16" weight="bold" /> {{ tt('compress.create', '创建压缩任务') }}
        </button>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <nav class="section-tabs" :aria-label="tt('compress.sections', '压缩功能')">
      <RouterLink to="/compress" exact-active-class="is-active">{{ tt('compress.tab.jobs', '压缩任务') }}</RouterLink>
      <RouterLink to="/compress/plans" active-class="is-active">{{ tt('compressPlans.entry', '压缩方案') }}</RouterLink>
      <RouterLink to="/compress/templates" active-class="is-active">{{ tt('compressTemplate.entry', '方案模板') }}</RouterLink>
      <RouterLink to="/compress/quality" active-class="is-active">{{ tt('compressQuality.entry', '质量中心') }}</RouterLink>
    </nav>

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('compress.searchPlaceholder', '搜索任务名称或 ID')" @update:model-value="onSearch" />
      <FilterDropdown v-model="method" :options="methodOptions" :label="tt('compress.filterMethod', '方法')" @update:model-value="onFilter" />
      <FilterDropdown v-model="status" :options="statusOptions" :label="tt('compress.filterStatus', '状态')" @update:model-value="onFilter" />
      <button class="btn btn--ghost" type="button" @click="advancedFiltersVisible = !advancedFiltersVisible">
        <PhFunnelSimple :size="14" /> {{ tt('compress.moreFilters', '更多筛选') }}
      </button>
      <template v-if="advancedFiltersVisible">
        <label class="date-filter"><span>{{ tt('compress.filterFrom', '从') }}</span><input v-model="createdFrom" type="date" @change="onFilter"></label>
        <label class="date-filter"><span>{{ tt('compress.filterTo', '至') }}</span><input v-model="createdTo" type="date" @change="onFilter"></label>
        <button class="btn btn--ghost" type="button" @click="onReset"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
      </template>
    </div>

    <div v-if="selected.length" class="bulk-bar">
      <span class="bulk-bar__count">{{ tt('compress.selected', '已选 {count} 项', { count: selected.length }) }}</span>
      <button v-if="selectedPlanIds.length" class="btn btn--small" type="button" :disabled="!canCompare" @click="openCompare">
        {{ tt('compressCompare.entry', '对比方案') }}<span v-if="selectedPlanIds.length"> {{ selectedPlanIds.length }}</span>
      </button>
      <button v-if="selectedCancelable.length" class="btn btn--small btn--danger" type="button" @click="askBatchCancel">
        {{ tt('compress.batchCancel', '批量取消') }}<span> {{ selectedCancelable.length }}</span>
      </button>
      <button class="btn btn--small btn--ghost" type="button" @click="selected = []">{{ tt('common.clearSelection', '取消选择') }}</button>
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
        :empty-title="tt('compress.emptyTitle', '暂无压缩任务')"
        :empty-description="tt('compress.emptyDesc', '创建您的第一个压缩任务')"
        :empty-action-text="tt('compress.create', '创建压缩任务')"
        @empty-action="createVisible = true"
      >
        <template #cell-name="{ value, row }">
          <router-link class="link-text" :to="`/compress/${row.id}`" :title="String(value)">{{ value }}</router-link>
        </template>
        <template #cell-method="{ row }">
          <span class="method-label" :title="methodTooltip(row)">{{ methodLabel(row) }}</span>
        </template>
        <template #cell-status="{ row }">
          <div class="status-progress" :title="row.errorMessage || ''">
            <StatusTag :status="String(row.status)" type="compress" />
            <ProgressBar v-if="row.status === 'running' || row.status === 'queued'" :value="row.progress" :status="row.status === 'queued' ? 'pending' : 'running'" :height="3" />
          </div>
        </template>
        <template #cell-sourceArtifactId="{ row }">
          <div v-if="sourceId(row)" class="ref-cell">
            <router-link class="ref-link" :to="refRoute(sourceKind(row), sourceId(row))" :title="refTooltip(sourceKind(row), sourceId(row))">
              <span class="ref-name" :class="{ 'ref-name--pending': refPending(sourceKind(row), sourceId(row)) }">{{ refName(sourceKind(row), sourceId(row)) }}</span>
              <span class="ref-id">#{{ shortId(sourceId(row)) }}</span>
            </router-link>
            <CopyButton :text="sourceId(row)" :title="tt('compress.copyId', '复制 ID')" />
          </div>
          <span v-else class="muted">—</span>
        </template>
        <template #cell-calibrationDatasetId="{ row }">
          <div v-if="row.calibrationDatasetId" class="ref-cell">
            <router-link class="ref-link" :to="refRoute('dataset', row.calibrationDatasetId)" :title="refTooltip('dataset', row.calibrationDatasetId)">
              <span class="ref-name" :class="{ 'ref-name--pending': refPending('dataset', row.calibrationDatasetId) }">{{ refName('dataset', row.calibrationDatasetId) }}</span>
              <span class="ref-id">#{{ shortId(row.calibrationDatasetId) }}</span>
            </router-link>
            <CopyButton :text="row.calibrationDatasetId" :title="tt('compress.copyId', '复制 ID')" />
          </div>
          <span v-else class="muted">{{ row.method === 'gguf' ? tt('compress.notNeeded', '不需要') : '—' }}</span>
        </template>
        <template #cell-outputArtifactId="{ row }">
          <div v-if="row.outputArtifactId" class="ref-cell">
            <router-link class="ref-link" :to="refRoute('artifact', row.outputArtifactId)" :title="refTooltip('artifact', row.outputArtifactId)">
              <span class="ref-name" :class="{ 'ref-name--pending': refPending('artifact', row.outputArtifactId) }">{{ refName('artifact', row.outputArtifactId) }}</span>
              <span class="ref-id">#{{ shortId(row.outputArtifactId) }}</span>
            </router-link>
            <CopyButton :text="row.outputArtifactId" :title="tt('compress.copyId', '复制 ID')" />
          </div>
          <span v-else class="muted">{{ row.status === 'succeeded' ? '—' : tt('compress.outputPending', '生成后可用') }}</span>
        </template>
        <template #cell-createdAt="{ row }">
          <span class="cell-time" :title="row.createdAt || ''">{{ shortDateTime(row.createdAt) }}</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link link--muted" type="button" @click.stop="openDetail(row)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
            <DropdownMenu :items="rowMenuItems(row)" @select="(k) => onRowMenu(row, k)" />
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

    <CompressionPlanCompareDialog :visible="compareVisible" :plan-ids="selectedPlanIds" @close="compareVisible = false" />

    <CreateCompressionDialog
      :visible="createVisible"
      :initial-source-artifact-id="initialCreate.sourceArtifactId"
      :initial-calibration-dataset-id="initialCreate.calibrationDatasetId"
      :initial-method="initialCreate.method"
      @close="closeCreate"
      @success="() => { closeCreate(); fetchList() }"
    />

    <ConfirmDialog
      v-model:visible="batchCancelVisible"
      :title="tt('compress.batchCancel', '批量取消')"
      :message="tt('compress.batchCancelConfirm', '确定取消选中的 {count} 个运行中/排队任务？', { count: selectedCancelable.length })"
      :danger="true"
      @confirm="doBatchCancel" />

    <ConfirmDialog
      v-model:visible="confirm.visible"
      :title="tt('compress.cancel', '取消')"
      :message="tt('compress.cancelConfirm', '确定取消压缩任务「{name}」？', { name: confirm.name })"
      :danger="true"
      @confirm="doCancel"
    />

    <ConfirmDialog
      v-model:visible="copyConfirm.visible"
      :title="tt('compress.copyPlanTitle', '复制压缩方案')"
      :message="tt('compress.copyPlanConfirm', '将基于「{name}」创建新的方案草稿，不会复制任务状态、产物或运行结果。是否继续？', { name: copyConfirm.row?.name || '' })"
      :confirm-text="tt('compress.copyPlanAction', '复制并编辑')"
      @confirm="doCopyPlan"
    />
  </div>
</template>

<style scoped>
.section-tabs {
  display: flex;
  gap: var(--space-5);
  margin: 0 0 var(--space-4);
  border-bottom: 1px solid var(--border);
}
.section-tabs a {
  padding: 0 0 var(--space-2);
  border-bottom: 2px solid transparent;
  color: var(--text-secondary);
  text-decoration: none;
  font-size: var(--fs-small);
}
.section-tabs a:hover { color: var(--text-primary); }
.section-tabs a.is-active {
  color: var(--color-primary);
  border-bottom-color: var(--color-primary);
  font-weight: 600;
}
.bulk-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin: 0 0 var(--space-3);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
}
.bulk-bar__count { color: var(--text-secondary); font-size: var(--fs-small); }
.btn--small { height: 30px; padding: 0 var(--space-3); font-size: var(--fs-small); }
.btn--ghost { background: transparent; }
.ref-cell {
  display: flex;
  align-items: center;
  gap: 2px;
  min-width: 0;
}
.ref-link {
  display: flex;
  flex-direction: column;
  min-width: 0;
  color: var(--color-primary);
  text-decoration: none;
  line-height: 1.25;
}
.ref-link:hover .ref-name { text-decoration: underline; }
.ref-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ref-name--pending { color: var(--text-tertiary); }
.ref-id {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-tertiary);
  font-family: var(--font-mono, monospace);
  font-size: 11px;
}
.method-label { font-size: var(--fs-small); }
@media (hover: hover) and (pointer: fine) {
  .ref-cell .copy-btn {
    opacity: 0;
    transition: opacity 0.12s ease;
  }
  .ref-cell:hover .copy-btn,
  .ref-cell:focus-within .copy-btn {
    opacity: 1;
  }
}
.status-progress {
  display: inline-flex;
  flex-direction: column;
  align-items: center;
  gap: 3px;
  min-width: 90px;
}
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
.toolbar-sep { width: 1px; height: 18px; background: var(--border); }
.date-filter { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); color: var(--text-secondary); }
.date-filter input { height: var(--control-height); padding: 0 6px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.cell-time { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
.row-actions { display: inline-flex; align-items: center; justify-content: flex-end; gap: var(--space-2); }
.row-actions .link { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); }
.row-actions .link svg { width: 13px; height: 13px; }
.actions-sep { width: 1px; height: 14px; background: var(--border); }
:deep(.data-table__table tbody td) { font-size: 13px; }
:deep(.data-table__table th:last-child),
:deep(.data-table__table td:last-child) { padding-inline-end: var(--space-2); }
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
@media (max-width: 760px) {
  .section-tabs {
    gap: var(--space-4);
    overflow-x: auto;
    white-space: nowrap;
  }
  .toolbar {
    align-items: stretch;
  }
  .bulk-bar {
    align-items: flex-start;
  }
}
</style>
