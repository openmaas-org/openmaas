<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * ArtifactsView 模型制品列表 —— 对照制品模块 第 2 步
 *
 * 筛选（名称/类型/阶段/状态）+ 分页 + 阶段晋级（DEV→STAGING→PROD）+ 四态。
 */
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowUp, PhArrowsClockwise, PhEye } from '@phosphor-icons/vue'
import {
  ConfirmDialog,
  DataTable,
  ErrorState,
  FilterDropdown,
  PageHeader,
  PaginationBar,
  RefreshControl,
  SearchInput,
  StatusTag
} from '@/components/common'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { usePageSize } from '@/composables/usePageSize'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useAppStore } from '@/stores/app'
import { listArtifacts, promoteArtifact } from '@/api/artifacts'
import { listBaseModels } from '@/api/baseModels'
import type { Artifact, ArtifactStage, ArtifactStatus, ArtifactType } from '@/api/artifacts'
import type { ColumnDef, SortOrder } from '@/types/ui'
import { cachedLookup } from '@/utils/lookupCache'
import { tt } from '@/utils/i18nText'

/** 列表行（附加基座模型名称）。 */
interface ArtifactRow extends Artifact {
  baseModelName?: string
  evaluationPresent: boolean
  modelCardComplete: boolean
  releaseReady: boolean
}

const router = useRouter()
const toast = useToast()
const appStore = useAppStore()
const { formatBytes, formatDate } = useLocale()

const rows = ref<ArtifactRow[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('artifacts', 10)
const loading = ref(false)
const failed = ref(false)

const keyword = ref('')
const artifactType = ref<string | number | null>(null)
const stage = ref<string | number | null>(null)
const status = ref<string | number | null>(null)
const missing = ref<string | number | null>(null)
const selected = ref<Array<string | number>>([])
const sortBy = ref('')
const sortOrder = ref<SortOrder>(null)

const confirm = ref<{ visible: boolean; id: string; name: string; from: ArtifactStage; target: ArtifactStage }>({
  visible: false, id: '', name: '', from: 'DEV', target: 'STAGING'
})

const typeOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('artifactType.adapter', 'LoRA 适配器'), value: 'adapter' },
  { label: tt('artifactType.fused', '融合模型'), value: 'fused' },
  { label: tt('artifactType.quantized', '量化模型'), value: 'quantized' },
  { label: tt('artifactType.merged', '合并模型'), value: 'merged' },
  { label: tt('artifactType.base_copy', '基座模型副本'), value: 'base_copy' }
]
const stageOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('artifactStage.DEV', '开发'), value: 'DEV' },
  { label: tt('artifactStage.STAGING', '预发布'), value: 'STAGING' },
  { label: tt('artifactStage.PROD', '生产'), value: 'PROD' }
]
const missingOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('governance.missingEval', '缺评测'), value: 'eval' },
  { label: tt('governance.missingCard', '缺模型卡'), value: 'modelCard' },
  { label: tt('governance.missingAny', '任意缺失'), value: 'any' }
]
const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('artifactStatus.registered', '已注册'), value: 'registered' },
  { label: tt('artifactStatus.available', '可用'), value: 'available' },
  { label: tt('artifactStatus.deprecated', '已弃用'), value: 'deprecated' },
  { label: tt('artifactStatus.deleted', '已删除'), value: 'deleted' }
]

const columns = computed<ColumnDef<ArtifactRow>[]>(() => {
  void appStore.locale // 依赖语言：切换语言时重算表头
  return [
    { key: 'name', label: tt('artifact.name', '名称'), width: 250, fixed: 'left', sortable: true },
    { key: 'artifactType', label: tt('artifact.type', '类型'), width: 130, sortable: true, formatter: (v) => tt(`artifactType.${v}`, String(v)) },
    { key: 'stage', label: tt('artifact.stage', '阶段'), width: 110, align: 'center', sortable: true },
    { key: 'status', label: tt('common.status', '状态'), width: 110, align: 'center', sortable: true },
    { key: 'sourceType', label: tt('artifact.sourceType', '来源'), width: 110, formatter: (v) => (v ? tt(`artifactSource.${v}`, String(v)) : '—') },
    { key: 'sizeBytes', label: tt('baseModel.size', '大小'), width: 100, align: 'right', sortable: true, formatter: (v) => (v == null ? '—' : formatBytes(Number(v))) },
    { key: 'baseModelName', label: tt('training.baseModel', '基座模型'), width: 180, formatter: (v) => (v ? String(v) : '—') },
    { key: 'evaluationPresent', label: tt('governance.eval', '评测'), width: 90, align: 'center', formatter: (v) => v ? tt('governance.present', '已有') : tt('governance.missing', '缺失') },
    { key: 'modelCardComplete', label: tt('governance.card', '模型卡'), width: 90, align: 'center', formatter: (v) => v ? tt('releaseGate.complete', '完整') : tt('releaseGate.incomplete', '待补') },
    { key: 'releaseReady', label: tt('governance.gate', '门禁'), width: 90, align: 'center', formatter: (v) => v ? tt('governance.ready', '可晋级') : tt('governance.blocked', '待补') },
    { key: 'createdAt', label: tt('training.createdAt', '创建时间'), width: 140, align: 'center', sortable: true, formatter: (v) => formatDate(v as string) },
    { key: 'actions', label: tt('common.actions', '操作'), width: 240, fixed: 'right', align: 'right' }
  ]
})

/** ISO 时间 → `YYYY-MM-DD HH:MM:SS`（去毫秒与时区）。 */
function shortDateTime(iso?: string): string {
  if (!iso) return '—'
  const d = new Date(iso)
  const p = (n: number): string => String(n).padStart(2, '0')
  if (Number.isNaN(d.getTime())) return String(iso).replace('T', ' ').slice(0, 19)
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

const sortedRows = computed(() => {
  if (!sortBy.value || !sortOrder.value) return rows.value
  const dir = sortOrder.value === 'asc' ? 1 : -1
  return [...rows.value].sort((a, b) => {
    const av = a[sortBy.value as keyof ArtifactRow] ?? ''
    const bv = b[sortBy.value as keyof ArtifactRow] ?? ''
    return av > bv ? dir : -dir
  })
})

/** 最近一次刷新是否静默（用于错误提示）。 */
let lastSilent = false

/** 制品列表统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const artifactList = useResourceList<ArtifactRow>({
  namespace: 'artifacts:v1',
  keyParts: () => `${page.value}|${size.value}|${keyword.value}|${artifactType.value}|${stage.value}|${status.value}|${missing.value}`,
  fetch: async () => {
    failed.value = false
    const res = await listArtifacts({
      page: page.value,
      size: size.value,
      keyword: keyword.value || undefined,
      artifactType: (artifactType.value as ArtifactType) || undefined,
      stage: (stage.value as ArtifactStage) || undefined,
      status: (status.value as ArtifactStatus) || undefined,
      missing: (missing.value as 'eval' | 'modelCard' | 'any') || undefined
    })
    return { items: await enrich(res.items), total: res.total }
  },
  apply: (items, totalCount) => {
    rows.value = items
    total.value = totalCount
    selected.value = []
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

/** 拉取数据（silent=后台静默；manual=手动刷新显示加载态）。 */
async function fetchList(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await artifactList.refresh(silent, manual)
}

/** 并行拉取基座模型列表，映射 baseModelId → name。 */
async function enrich(items: Artifact[]): Promise<ArtifactRow[]> {
  const bm = await cachedLookup('options:baseModels', 60_000, () => listBaseModels({ page: 1, size: 200 }).catch(() => ({ items: [] })))
  const map = new Map(bm.items.map((m) => [m.id, m.name]))
  return items.map((a) => ({ ...a, baseModelName: a.baseModelId ? map.get(a.baseModelId) : undefined,
    evaluationPresent: Boolean(a.evalSummaryJson), modelCardComplete: Boolean(a.modelCardComplete),
    releaseReady: Boolean(a.releaseReady) }))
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
  artifactType.value = null
  stage.value = null
  status.value = null
  missing.value = null
  page.value = 1
  void fetchList()
}

/** 可晋级目标（只前进：DEV→STAGING→PROD）。 */
function nextStage(s: ArtifactStage): ArtifactStage | null {
  if (s === 'DEV') return 'STAGING'
  if (s === 'STAGING') return 'PROD'
  return null
}

function promoteLabel(s: ArtifactStage): string {
  return nextStage(s) === 'STAGING'
    ? tt('artifacts.promoteToStaging', '晋级 STAGING')
    : tt('artifacts.promoteToProd', '晋级 PROD')
}

function askPromote(row: Artifact): void {
  const target = nextStage(row.stage)
  if (!target) return
  confirm.value = { visible: true, id: row.id, name: row.name, from: row.stage, target }
}

async function doPromote(): Promise<void> {
  const { id, target } = confirm.value
  try {
    await promoteArtifact(id, target)
    toast.success(tt('artifacts.promoteSuccess', '已晋级至 {stage}', { stage: target }))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    confirm.value.visible = false
  }
}

const auto = useAutoRefresh({ key: 'artifacts', fetch: (silent, manual) => fetchList(silent, manual), defaultInterval: 10 })
</script>

<template>
  <div>
    <PageHeader :title="tt('artifacts.title', '模型制品')" :subtitle="tt('artifacts.subtitle', '制品管理与阶段晋级')">
      <template #actions>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('artifacts.searchPlaceholder', '搜索制品名称')" @update:model-value="onSearch" />
      <span class="toolbar-sep" aria-hidden="true"></span>
      <FilterDropdown v-model="artifactType" :options="typeOptions" :label="tt('artifacts.type', '制品类型')" @update:model-value="onFilter" />
      <FilterDropdown v-model="stage" :options="stageOptions" :label="tt('artifacts.stage', '阶段')" @update:model-value="onFilter" />
      <FilterDropdown v-model="status" :options="statusOptions" :label="tt('common.status', '状态')" @update:model-value="onFilter" />
      <FilterDropdown v-model="missing" :options="missingOptions" :label="tt('governance.filter', '治理缺失')" @update:model-value="onFilter" />
      <button class="btn" type="button" @click="onReset"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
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
        :empty-title="tt('artifacts.emptyTitle', '暂无制品')"
        :empty-description="tt('artifacts.emptyDesc', '训练完成后将自动生成制品')"
      >
        <template #cell-name="{ value, row }">
          <button class="link-text" type="button" @click="router.push(`/artifacts/${row.id}`)">{{ value }}</button>
        </template>
        <template #cell-stage="{ value }">
          <StatusTag :status="String(value)" type="stage" />
        </template>
        <template #cell-status="{ value }">
          <StatusTag :status="String(value)" type="artifact" />
        </template>
        <template #cell-createdAt="{ row }">
          <span class="cell-time">{{ shortDateTime(row.createdAt) }}</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link link--muted" type="button" @click.stop="router.push(`/artifacts/${row.id}`)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
            <button
              v-if="nextStage(row.stage)"
              class="link link--primary"
              type="button"
              @click.stop="askPromote(row)"
            ><PhArrowUp :size="14" /> {{ promoteLabel(row.stage) }}</button>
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
    </template>

    <ConfirmDialog
      v-model:visible="confirm.visible"
      :title="tt('artifacts.promoteTitle', '晋级制品')"
      :message="tt('artifacts.promoteConfirm', '确定将「{name}」从 {from} 晋级至 {to}？', { name: confirm.name, from: confirm.from, to: confirm.target })"
      @confirm="doPromote"
    />
  </div>
</template>

<style scoped>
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
.toolbar-sep { width: 1px; height: 18px; background: var(--border); }
.cell-time { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
.row-actions {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
}
.row-actions .link { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); }
.row-actions .link svg { width: 13px; height: 13px; }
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
</style>
