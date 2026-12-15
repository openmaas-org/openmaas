<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 压缩方案列表：名称/模型/状态/方法/日期筛选 + 批量删除草稿。 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowLeft, PhPlus } from '@phosphor-icons/vue'
import { ConfirmDialog, DataTable, ErrorState, FilterDropdown, PageHeader, PaginationBar, RefreshControl, SearchInput, StatusTag } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { usePageSize } from '@/composables/usePageSize'
import { useResourceList } from '@/composables/useResourceList'
import { archiveCompressionPlan, deleteCompressionPlan, listCompressionPlans, unarchiveCompressionPlan, type CompressionPlanListItem } from '@/api/compressionPlan'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'

const router = useRouter()
const toast = useToast()
const { formatDate } = useLocale()
const { size } = usePageSize('compressPlans', 10)
const rows = ref<CompressionPlanListItem[]>([])
const selected = ref<Array<string | number>>([])
const total = ref(0)
const page = ref(1)
const keyword = ref('')
const status = ref<string | number | null>(null)
const method = ref<string | number | null>(null)
const scope = ref<string | number>('default')
const sort = ref<string | number>('updated_desc')
const createdFrom = ref('')
const createdTo = ref('')
const loading = ref(false)
const failed = ref(false)
const batchVisible = ref(false)
const batchDeleting = ref(false)
const batchArchiveVisible = ref(false)
const batchArchiveMode = ref<'archive' | 'unarchive'>('archive')
const batchArchiving = ref(false)

const scopeOptions = [
  { label: tt('compressPlans.scope.default', '默认视图'), value: 'default' },
  { label: tt('compressPlans.scope.mine', '我的任务'), value: 'mine' },
  { label: tt('compressPlans.scope.failed', '失败任务'), value: 'failed' },
  { label: tt('compressPlans.scope.recentSuccess', '最近成功'), value: 'recent_success' },
  { label: tt('compressPlans.scope.archived', '已归档'), value: 'archived' },
  { label: tt('compressPlans.scope.all', '全部'), value: 'all' }
]
const sortOptions = [
  { label: tt('compressPlans.sort.updated', '最近更新'), value: 'updated_desc' },
  { label: tt('compressPlans.sort.createdDesc', '创建时间（新→旧）'), value: 'created_desc' },
  { label: tt('compressPlans.sort.createdAsc', '创建时间（旧→新）'), value: 'created_asc' },
  { label: tt('compressPlans.sort.status', '状态') , value: 'status' }
]

const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('compressPlan.status.draft', '草稿'), value: 'draft' },
  { label: tt('compressPlan.status.validated', '已校验'), value: 'validated' },
  { label: tt('compressPlan.status.running', '执行中'), value: 'running' },
  { label: tt('compressPlan.status.succeeded', '成功'), value: 'succeeded' },
  { label: tt('compressPlan.status.failed', '失败'), value: 'failed' },
  { label: tt('compressPlan.status.cancelled', '已取消'), value: 'cancelled' }
]
const methodOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: 'AWQ', value: 'awq' }, { label: 'GPTQ', value: 'gptq' },
  { label: 'GGUF', value: 'gguf' }, { label: tt('compressMethod.prune', '剪枝'), value: 'prune' }
]
const columns: ColumnDef<CompressionPlanListItem>[] = [
  { key: 'name', label: tt('compressPlan.name', '方案名称'), width: 220, fixed: 'left' },
  { key: 'sourceName', label: tt('compressPlan.sourceModel', '源模型'), width: 200, formatter: (v) => v ? String(v) : '—' },
  { key: 'createdByName', label: tt('compressPlans.creator', '创建人'), width: 120, formatter: (v) => v ? String(v) : '—' },
  { key: 'status', label: tt('common.status', '状态'), width: 100, align: 'center' },
  { key: 'templateId', label: tt('compressPlan.template', '模板'), width: 150, formatter: (v) => v ? String(v) : '—' },
  { key: 'createdAt', label: tt('training.createdAt', '创建时间'), width: 150, align: 'center', formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 130, fixed: 'right', align: 'right' }
]

const selectedDrafts = computed(() => rows.value.filter((row) =>
  selected.value.includes(row.id) && row.status === 'draft'))
const selectedArchivable = computed(() => rows.value.filter((row) =>
  selected.value.includes(row.id) && !row.archivedAt && row.status !== 'running'))
const selectedArchived = computed(() => rows.value.filter((row) =>
  selected.value.includes(row.id) && Boolean(row.archivedAt)))

let lastSilent = false
const list = useResourceList<CompressionPlanListItem>({
  namespace: 'compressPlans:v1',
  keyParts: () => `${page.value}|${size.value}|${keyword.value}|${status.value}|${method.value}|${scope.value}|${sort.value}|${createdFrom.value}|${createdTo.value}`,
  fetch: async () => {
    failed.value = false
    return listCompressionPlans({
      page: page.value, size: size.value, keyword: keyword.value || undefined,
      status: status.value ? String(status.value) : undefined,
      method: method.value ? String(method.value) : undefined,
      scope: String(scope.value),
      sort: String(sort.value),
      createdFrom: createdFrom.value || undefined, createdTo: createdTo.value || undefined
    })
  },
  apply: (items, totalCount, silent) => {
    rows.value = items
    total.value = totalCount
    if (!silent) selected.value = []
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (value) => { loading.value = value },
  onError: (e) => {
    if (!lastSilent) { failed.value = true; toast.error((e as Error).message) }
  }
})

async function refresh(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await list.refresh(silent, manual)
}

function onFilter(): void { page.value = 1; void refresh() }
function reset(): void {
  keyword.value = ''; status.value = null; method.value = null
  scope.value = 'default'; sort.value = 'updated_desc'
  createdFrom.value = ''; createdTo.value = ''; page.value = 1; void refresh()
}

/** 切换快速视图。 */
function setScope(next: string): void {
  scope.value = next
  page.value = 1
  void refresh()
}

/** 归档/恢复单条方案。 */
async function toggleArchive(row: CompressionPlanListItem): Promise<void> {
  const archiving = !row.archivedAt
  if (archiving && !window.confirm(tt('compressPlans.archiveConfirm', '确定归档「{name}」？归档只影响列表可见性。', { name: row.name }))) return
  try {
    if (archiving) await archiveCompressionPlan(row.id)
    else await unarchiveCompressionPlan(row.id)
    toast.success(archiving ? tt('compressPlans.archived', '已归档') : tt('compressPlans.unarchived', '已恢复'))
    await refresh()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 批量归档/恢复。 */
async function batchArchive(): Promise<void> {
  const targets = batchArchiveMode.value === 'archive' ? [...selectedArchivable.value] : [...selectedArchived.value]
  batchArchiving.value = true
  const results = await Promise.allSettled(targets.map((row) => batchArchiveMode.value === 'archive'
    ? archiveCompressionPlan(row.id) : unarchiveCompressionPlan(row.id)))
  batchArchiving.value = false
  batchArchiveVisible.value = false
  const ok = results.filter((r) => r.status === 'fulfilled').length
  if (ok === targets.length) {
    toast.success(batchArchiveMode.value === 'archive'
      ? tt('compressPlans.batchArchived', '已归档 {count} 个方案', { count: ok })
      : tt('compressPlans.batchUnarchived', '已恢复 {count} 个方案', { count: ok }))
  } else {
    toast.error(tt('compressPlans.archivePartial', '成功 {ok}/{total}', { ok, total: targets.length }))
  }
  await refresh()
}

async function batchDelete(): Promise<void> {
  const targets = [...selectedDrafts.value]
  batchDeleting.value = true
  const results = await Promise.allSettled(targets.map((row) => deleteCompressionPlan(row.id)))
  const ok = results.filter((r) => r.status === 'fulfilled').length
  batchDeleting.value = false
  batchVisible.value = false
  if (ok === targets.length) toast.success(tt('compressPlans.deleted', '已删除 {count} 个草稿', { count: ok }))
  else toast.error(tt('compressPlans.deletePartial', '已删除 {ok}/{total}，部分失败', { ok, total: targets.length }))
  await refresh()
}

onMounted(() => refresh())
</script>

<template>
  <div>
    <PageHeader :title="tt('compressPlans.title', '压缩方案')"
      :subtitle="tt('compressPlans.subtitle', '按名称/模型/状态/方法/日期筛选；仅 draft 可批量删除')">
      <template #actions>
        <button class="btn btn--primary" type="button" @click="router.push('/compress/plans/new')"><PhPlus :size="15" />{{ tt('compressPlanWizard.entry', '创建压缩方案') }}</button>
        <button class="btn" type="button" @click="router.push('/compress')"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
        <RefreshControl :enabled="true" :interval="10" :loading="loading" @refresh="refresh(false, true)" />
      </template>
    </PageHeader>

    <div class="quick-filters">
      <button v-for="item in scopeOptions" :key="String(item.value)" class="quick-filter"
        :class="{ 'is-active': scope === item.value }" type="button" @click="setScope(String(item.value))">
        {{ item.label }}
      </button>
    </div>

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('compressPlans.search', '搜索方案名称/源模型/创建人')" @update:model-value="onFilter" />
      <FilterDropdown v-model="status" :options="statusOptions" :label="tt('common.status', '状态')" @update:model-value="onFilter" />
      <FilterDropdown v-model="method" :options="methodOptions" :label="tt('compress.filterMethod', '方法')" @update:model-value="onFilter" />
      <FilterDropdown v-model="sort" :options="sortOptions" :label="tt('compressPlans.sortLabel', '排序')" @update:model-value="onFilter" />
      <label class="date-filter"><span>{{ tt('compress.filterFrom', '从') }}</span><input v-model="createdFrom" type="date" @change="onFilter"></label>
      <label class="date-filter"><span>{{ tt('compress.filterTo', '至') }}</span><input v-model="createdTo" type="date" @change="onFilter"></label>
      <button class="btn" type="button" @click="reset">{{ tt('common.reset', '重置') }}</button>
      <button v-if="scope !== 'archived'" class="btn" type="button" :disabled="!selectedArchivable.length"
        @click="batchArchiveMode = 'archive'; batchArchiveVisible = true">
        {{ tt('compressPlans.batchArchive', '批量归档') }}<span v-if="selectedArchivable.length">{{ selectedArchivable.length }}</span>
      </button>
      <button v-else class="btn" type="button" :disabled="!selectedArchived.length"
        @click="batchArchiveMode = 'unarchive'; batchArchiveVisible = true">
        {{ tt('compressPlans.batchUnarchive', '批量恢复') }}<span v-if="selectedArchived.length">{{ selectedArchived.length }}</span>
      </button>
      <button class="btn btn--danger" type="button" :disabled="!selectedDrafts.length" @click="batchVisible = true">
        {{ tt('compressPlans.batchDelete', '批量删除') }}<span v-if="selectedDrafts.length">{{ selectedDrafts.length }}</span>
      </button>
    </div>

    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="refresh()" />
    <template v-else>
      <DataTable v-model:selected="selected" :columns="columns" :rows="rows" :loading="loading" selectable
        :empty-title="tt('compressPlans.empty', '暂无压缩方案')"
        :empty-description="tt('compressPlans.emptyDesc', '从快速压缩、向导或画布创建方案')">
        <template #cell-name="{ value, row }">
          <router-link class="link" :to="`/compress/plans/${row.id}`">{{ value }}</router-link>
          <span v-if="row.archivedAt" class="archived-tag">{{ tt('compressPlans.archivedTag', '已归档') }}</span>
        </template>
        <template #cell-status="{ value }"><StatusTag :status="String(value)" /></template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <router-link class="link" :to="`/compress/plans/${row.id}`">{{ tt('common.detail', '详情') }}</router-link>
            <button class="link" type="button" @click="toggleArchive(row)">
              {{ row.archivedAt ? tt('compressPlans.unarchive', '恢复') : tt('compressPlans.archive', '归档') }}
            </button>
          </div>
        </template>
      </DataTable>
      <PaginationBar :total="total" :page="page" :size="size"
        @update:page="(p) => { page = p; refresh() }"
        @update:size="(s) => { size = s; page = 1; refresh() }" />
    </template>

    <ConfirmDialog v-model:visible="batchVisible" :title="tt('compressPlans.batchDelete', '批量删除')"
      :message="tt('compressPlans.deleteConfirm', '确定删除选中的 {count} 个草稿方案？', { count: selectedDrafts.length })"
      danger @confirm="batchDelete" />

    <ConfirmDialog v-model:visible="batchArchiveVisible"
      :title="batchArchiveMode === 'archive' ? tt('compressPlans.batchArchive', '批量归档') : tt('compressPlans.batchUnarchive', '批量恢复')"
      :message="batchArchiveMode === 'archive'
        ? tt('compressPlans.batchArchiveConfirm', '确定归档选中的 {count} 个方案？归档只影响列表可见性。', { count: selectedArchivable.length })
        : tt('compressPlans.batchUnarchiveConfirm', '确定恢复选中的 {count} 个方案？', { count: selectedArchived.length })"
      @confirm="batchArchive" />
  </div>
</template>

<style scoped>
.quick-filters { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: var(--space-3); }
.quick-filter { height: 28px; padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: 999px; background: var(--bg-surface); color: var(--text-secondary); cursor: pointer; font-size: var(--fs-small); }
.quick-filter.is-active { border-color: var(--color-primary); color: var(--color-primary); background: var(--color-primary-soft); }
.toolbar { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-bottom: var(--space-4); }
.date-filter { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); color: var(--text-secondary); }
.date-filter input { height: var(--control-height); padding: 0 6px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.btn { display: inline-flex; align-items: center; gap: 4px; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn--danger { color: var(--color-danger); border-color: var(--color-danger); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
.link { color: var(--color-primary); text-decoration: none; }
.row-actions { display: inline-flex; gap: var(--space-2); align-items: center; }
.archived-tag { margin-left: 6px; padding: 1px 6px; border-radius: 999px; background: var(--bg-hover); color: var(--text-tertiary); font-size: var(--fs-small); }
</style>
