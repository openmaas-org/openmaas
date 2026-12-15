<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * EvalView 模型评测列表 —— 对照评测模块 第 2 步
 *
 * 两个 Tab：评测任务（列表/创建/状态筛选）与金标集（列表/注册）。
 */
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowsClockwise, PhEye, PhPlus } from '@phosphor-icons/vue'
import {
  DataTable,
  ErrorState,
  FilterDropdown,
  PageHeader,
  PaginationBar,
  RefreshControl,
  SearchInput,
  StatusTag
} from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { usePageSize } from '@/composables/usePageSize'
import CreateEvalTaskDialog from './CreateEvalTaskDialog.vue'
import RegisterEvalSetDialog from './RegisterEvalSetDialog.vue'
import { listEvalSets, listEvalTasks } from '@/api/eval'
import { listArtifacts } from '@/api/artifacts'
import { listInferences } from '@/api/inference'
import type { EvalSet, EvalStatus, EvalTask, InferenceInstance } from '@/api/types'
import type { ColumnDef, SortOrder } from '@/types/ui'
import { useQueryState } from '@/composables/useQueryState'
import { cachedLookup } from '@/utils/lookupCache'
import { tt } from '@/utils/i18nText'

const toast = useToast()
const router = useRouter()
const route = useRoute()
const { formatDate } = useLocale()

const tab = ref<'tasks' | 'sets'>('tasks')

/* ---------- 评测任务 ---------- */
const tasks = ref<EvalTask[]>([])
const taskTotal = ref(0)
const taskPage = ref(1)
const { size: taskSize } = usePageSize('eval.tasks', 10)
const taskLoading = ref(false)
const taskFailed = ref(false)
const taskKeyword = ref('')
const taskStatus = ref<string | number | null>(null)
const taskSelected = ref<Array<string | number>>([])
const taskSortBy = ref('')
const taskSortOrder = ref<SortOrder>(null)

/* ---------- 金标集 ---------- */
const sets = ref<EvalSet[]>([])
const setTotal = ref(0)
const setPage = ref(1)
const { size: setSize } = usePageSize('eval.sets', 10)

/** 列表状态 ↔ URL query 同步（子列表/分页，刷新与返回保持）。 */
const { sync: syncQuery } = useQueryState(
  { tab, taskPage, taskSize, setPage, setSize },
  { tab: 'tasks', taskPage: 1, taskSize: 10, setPage: 1, setSize: 10 }
)
const setLoading = ref(false)
const setFailed = ref(false)
const setKeyword = ref('')
const setSelected = ref<Array<string | number>>([])

/* ---------- 显示名映射 ---------- */
const artifactNames = ref<Record<string, string>>({})
const inferenceNames = ref<Record<string, string>>({})
const evalSetNames = ref<Record<string, string>>({})

const createTaskVisible = ref(false)
const registerSetVisible = ref(false)

const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('evalStatus.pending', '等待中'), value: 'pending' },
  { label: tt('evalStatus.running', '评测中'), value: 'running' },
  { label: tt('evalStatus.succeeded', '成功'), value: 'succeeded' },
  { label: tt('evalStatus.failed', '失败'), value: 'failed' },
  { label: tt('evalStatus.cancelled', '已取消'), value: 'cancelled' }
]

const taskColumns: ColumnDef<EvalTask>[] = [
  { key: 'name', label: tt('eval.taskName', '任务名称'), width: 190, fixed: 'left', sortable: true },
  { key: 'artifactId', label: tt('eval.artifact', '制品'), width: 170, formatter: (v) => (v == null ? '—' : artifactNames.value[String(v)] || String(v)) },
  { key: 'inferenceInstanceId', label: tt('eval.inference', '推理实例'), width: 160, formatter: (v) => (v == null ? '—' : inferenceNames.value[String(v)] || String(v)) },
  { key: 'evalSetId', label: tt('eval.evalSet', '金标集'), width: 160, formatter: (v) => (v == null ? '—' : evalSetNames.value[String(v)] || String(v)) },
  { key: 'score', label: tt('eval.score', '分数'), width: 90, align: 'right', sortable: true, formatter: (v) => (v == null ? '—' : `${(Number(v) * 100).toFixed(1)}%`) },
  { key: 'gatePassed', label: tt('eval.gate', '门禁'), width: 90, align: 'center', formatter: (v) => (v == null ? '—' : tt(v ? 'eval.gatePassed' : 'eval.gateFailed', v ? '通过' : '未通过')) },
  { key: 'status', label: tt('common.status', '状态'), width: 100, align: 'center', sortable: true },
  { key: 'createdAt', label: tt('training.createdAt', '创建时间'), width: 140, align: 'center', sortable: true, formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 120, fixed: 'right', align: 'right' }
]

const setColumns: ColumnDef<EvalSet>[] = [
  { key: 'code', label: tt('eval.setCode', '编码'), width: 160, fixed: 'left', sortable: true },
  { key: 'name', label: tt('eval.setName', '名称'), width: 200, sortable: true },
  { key: 'taskType', label: tt('registerEvalSet.taskType', '任务类型'), width: 110, align: 'center', formatter: (v) => (v ? String(v) : '—') },
  { key: 'version', label: tt('registerEvalSet.version', '版本'), width: 80, align: 'right', sortable: true },
  { key: 'rowCount', label: tt('registerEvalSet.rowCount', '样本数'), width: 100, align: 'right', sortable: true, formatter: (v) => (v == null ? '—' : String(v)) },
  { key: 'datasetId', label: tt('registerEvalSet.datasetId', '平台数据集'), width: 120, align: 'center', formatter: (v) => (v == null ? '—' : String(v)) },
  { key: 'storageUri', label: tt('eval.storageUri', '存储地址'), width: 300, formatter: (v) => (v == null ? '—' : String(v)) },
  { key: 'status', label: tt('common.status', '状态'), width: 100, align: 'center' },
  { key: 'createdAt', label: tt('training.createdAt', '创建时间'), width: 140, align: 'center', sortable: true, formatter: (v) => formatDate(v as string) }
]

/** ISO 时间 → `YYYY-MM-DD HH:MM:SS`（去毫秒与时区）。 */
function shortDateTime(iso?: string): string {
  if (!iso) return '—'
  const d = new Date(iso)
  const p = (n: number): string => String(n).padStart(2, '0')
  if (Number.isNaN(d.getTime())) return String(iso).replace('T', ' ').slice(0, 19)
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}
/** 重置筛选。 */
function resetTaskFilter(): void { taskKeyword.value = ''; taskStatus.value = null; taskPage.value = 1; void fetchTasks() }
function resetSetFilter(): void { setKeyword.value = ''; setPage.value = 1; void fetchSets() }

const sortedTasks = computed(() => {
  if (!taskSortBy.value || !taskSortOrder.value) return tasks.value
  const dir = taskSortOrder.value === 'asc' ? 1 : -1
  return [...tasks.value].sort((a, b) => {
    const av = a[taskSortBy.value as keyof EvalTask] ?? ''
    const bv = b[taskSortBy.value as keyof EvalTask] ?? ''
    return av > bv ? dir : -dir
  })
})

/** 最近一次刷新是否静默（用于错误提示：仅非静默才弹 toast）。 */
let lastSilent = false

/** 评测任务列表统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const taskList = useResourceList<EvalTask>({
  namespace: 'evalTasks:v1',
  keyParts: () => `${taskPage.value}|${taskSize.value}|${taskKeyword.value}|${taskStatus.value}`,
  fetch: async () => {
    taskFailed.value = false
    const res = await listEvalTasks({
      page: taskPage.value,
      size: taskSize.value,
      keyword: taskKeyword.value || undefined,
      status: (taskStatus.value as EvalStatus) || undefined
    })
    return { items: res.items, total: res.total }
  },
  apply: (items, totalCount, silent) => {
    tasks.value = items
    taskTotal.value = totalCount
    if (!silent) taskSelected.value = []
  },
  hasRows: () => tasks.value.length > 0,
  setLoading: (value) => {
    taskLoading.value = value
  },
  onError: (e) => {
    if (lastSilent) {
      if (import.meta.env.DEV) console.warn('[Polling] fetch failed:', e)
    } else {
      taskFailed.value = true
      toast.error((e as Error).message)
    }
  }
})

/** 金标集列表统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const setList = useResourceList<EvalSet>({
  namespace: 'evalSets:v1',
  keyParts: () => `${setPage.value}|${setSize.value}|${setKeyword.value}`,
  fetch: async () => {
    setFailed.value = false
    const res = await listEvalSets({ page: setPage.value, size: setSize.value, keyword: setKeyword.value || undefined })
    return { items: res.items, total: res.total }
  },
  apply: (items, totalCount) => {
    sets.value = items
    setTotal.value = totalCount
    setSelected.value = []
  },
  hasRows: () => sets.value.length > 0,
  setLoading: (value) => {
    setLoading.value = value
  },
  onError: (e) => {
    setFailed.value = true
    toast.error((e as Error).message)
  }
})

async function fetchTasks(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await taskList.refresh(silent, manual)
}

async function fetchSets(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await setList.refresh(silent, manual)
}

async function loadNames(): Promise<void> {
  try {
    const [a, i, s] = await Promise.all([
      cachedLookup('options:artifacts', 60_000, () => listArtifacts({ page: 1, size: 200 })),
      cachedLookup('options:inferences', 60_000, () => listInferences({ page: 1, size: 200 }) as Promise<{ items: InferenceInstance[] }>),
      cachedLookup('options:evalSets', 60_000, () => listEvalSets({ page: 1, size: 200 }))
    ])
    artifactNames.value = Object.fromEntries(a.items.map((x) => [x.id, x.name]))
    inferenceNames.value = Object.fromEntries(i.items.map((x) => [x.id, x.name]))
    evalSetNames.value = Object.fromEntries(s.items.map((x) => [x.id, x.name]))
  } catch {
    /* 名称解析失败时回退显示 ID */
  }
}

const hasTransitioning = computed(() =>
  tasks.value.some((t) => t.status === 'pending' || t.status === 'running')
)

const auto = useAutoRefresh({
  key: 'eval',
  fetch: (silent, manual) => (tab.value === 'tasks' ? fetchTasks(silent, manual) : fetchSets(silent, manual)),
  defaultInterval: 10,
  fastWhen: () => tab.value === 'tasks' && hasTransitioning.value,
  fastInterval: 3
})

function onTaskSearch(): void {
  taskPage.value = 1
  void fetchTasks()
}
function onTaskFilter(): void {
  taskPage.value = 1
  void fetchTasks()
}
function openDetail(row: EvalTask): void {
  void router.push({ path: `/eval/${row.id}`, query: route.query })
}

function switchTab(next: 'tasks' | 'sets'): void {
  tab.value = next
  syncQuery()
}

onMounted(() => {
  void loadNames()
  if (route.query.artifactId) {
    tab.value = 'tasks'
    createTaskVisible.value = true
  }
})
</script>

<template>
  <div>
    <PageHeader :title="tt('eval.title', '模型评测')" :subtitle="tt('eval.subtitle', '用金标集评测制品质量并做门禁判断')">
      <template #actions>
        <button v-if="tab === 'tasks'" class="btn btn--primary" type="button" @click="createTaskVisible = true">
          <PhPlus :size="16" weight="bold" /> {{ tt('eval.createTask', '创建评测任务') }}
        </button>
        <button v-else class="btn btn--primary" type="button" @click="registerSetVisible = true">
          <PhPlus :size="16" weight="bold" /> {{ tt('eval.registerSet', '注册金标集') }}
        </button>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="tab === 'tasks' ? taskLoading : setLoading" @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <div class="tabs">
      <button class="tabs__item" :class="{ 'is-active': tab === 'tasks' }" type="button" @click="switchTab('tasks')">
        {{ tt('eval.tabTasks', '评测任务') }}
      </button>
      <button class="tabs__item" :class="{ 'is-active': tab === 'sets' }" type="button" @click="switchTab('sets')">
        {{ tt('eval.tabSets', '金标集') }}
      </button>
    </div>

    <!-- 评测任务 -->
    <template v-if="tab === 'tasks'">
      <div class="toolbar">
        <SearchInput v-model="taskKeyword" :placeholder="tt('eval.searchTask', '搜索任务名称')" @update:model-value="onTaskSearch" />
        <span class="toolbar-sep" aria-hidden="true"></span>
        <FilterDropdown v-model="taskStatus" :options="statusOptions" :label="tt('common.status', '状态')" @update:model-value="onTaskFilter" />
        <button class="btn" type="button" @click="resetTaskFilter"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
      </div>

      <ErrorState v-if="taskFailed && !taskLoading" :message="tt('common.loadFailed', '数据加载失败')" @retry="() => fetchTasks()" />

      <template v-else>
        <DataTable
          v-model:selected="taskSelected"
          v-model:sort-by="taskSortBy"
          v-model:sort-order="taskSortOrder"
          :columns="taskColumns"
          :rows="sortedTasks"
          :loading="taskLoading"
          :selectable="true"
          :empty-title="tt('eval.emptyTasks', '暂无评测任务')"
          :empty-description="tt('eval.emptyTasksDesc', '创建您的第一个评测任务')"
          :empty-action-text="tt('eval.createTask', '创建评测任务')"
          @empty-action="createTaskVisible = true"
        >
          <template #cell-name="{ value, row }">
            <div class="cell-main" :title="String(value)">
              <router-link class="link cell-main__link" :to="`/eval/${row.id}`">{{ value }}</router-link>
              <span class="cell-sub">{{ row.evalType || '-' }}</span>
            </div>
          </template>
          <template #cell-score="{ value }">
            <span>{{ value == null ? '—' : `${(Number(value) * 100).toFixed(1)}%` }}</span>
          </template>
          <template #cell-gatePassed="{ value }">
            <span v-if="value == null">—</span>
            <span v-else :class="value ? 'gate--pass' : 'gate--fail'">
              {{ tt(value ? 'eval.gatePassed' : 'eval.gateFailed', value ? '通过' : '未通过') }}
            </span>
          </template>
          <template #cell-status="{ value }">
            <StatusTag :status="String(value)" type="eval" />
          </template>
          <template #cell-createdAt="{ row }">
            <span class="cell-time">{{ shortDateTime(row.createdAt) }}</span>
          </template>
          <template #cell-actions="{ row }">
            <button class="link link--muted" type="button" @click.stop="openDetail(row)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
          </template>
        </DataTable>

        <PaginationBar
          :total="taskTotal"
          :page="taskPage"
          :size="taskSize"
          @update:page="(p) => { taskPage = p; syncQuery() }"
          @update:size="(s) => { taskSize = s; taskPage = 1; syncQuery() }"
        />
      </template>
    </template>

    <!-- 金标集 -->
    <template v-else>
      <div class="toolbar">
        <SearchInput v-model="setKeyword" :placeholder="tt('eval.searchSet', '搜索金标集名称/编码')" @update:model-value="() => { setPage = 1; fetchSets() }" />
        <button class="btn" type="button" @click="resetSetFilter"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
      </div>

      <ErrorState v-if="setFailed && !setLoading" :message="tt('common.loadFailed', '数据加载失败')" @retry="() => fetchSets()" />

      <template v-else>
        <DataTable
          v-model:selected="setSelected"
          :columns="setColumns"
          :rows="sets"
          :loading="setLoading"
          :selectable="true"
          :empty-title="tt('eval.emptySets', '暂无金标集')"
          :empty-description="tt('eval.emptySetsDesc', '注册您的第一个金标集（JSONL）')"
          :empty-action-text="tt('eval.registerSet', '注册金标集')"
          @empty-action="registerSetVisible = true"
        >
          <template #cell-storageUri="{ value }">
            <code class="mono">{{ value }}</code>
          </template>
          <template #cell-status="{ value }">
            <StatusTag :status="String(value)" type="eval-set" />
          </template>
          <template #cell-createdAt="{ row }">
            <span class="cell-time">{{ shortDateTime(row.createdAt) }}</span>
          </template>
        </DataTable>

        <PaginationBar
          :total="setTotal"
          :page="setPage"
          :size="setSize"
          @update:page="(p) => { setPage = p; syncQuery() }"
          @update:size="(s) => { setSize = s; setPage = 1; syncQuery() }"
        />
      </template>
    </template>

    <CreateEvalTaskDialog :visible="createTaskVisible" :initial-artifact-id="String(route.query.artifactId || '')" @close="createTaskVisible = false" @success="() => { createTaskVisible = false; fetchTasks() }" />
    <RegisterEvalSetDialog :visible="registerSetVisible" @close="registerSetVisible = false" @success="() => { registerSetVisible = false; fetchSets() }" />
  </div>
</template>

<style scoped>
.tabs {
  display: flex;
  gap: var(--space-1);
  border-bottom: 1px solid var(--border);
  margin-bottom: var(--space-4);
}
.tabs__item {
  border: none;
  background: none;
  padding: var(--space-2) var(--space-4);
  color: var(--text-secondary);
  cursor: pointer;
  border-bottom: 2px solid transparent;
  margin-bottom: -1px;
}
.tabs__item.is-active {
  color: var(--color-primary);
  border-bottom-color: var(--color-primary);
  font-weight: var(--fw-medium);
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
.gate--pass {
  color: var(--color-success);
}
.gate--fail {
  color: var(--color-danger);
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-mono);
  color: var(--text-secondary);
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
.toolbar-sep { width: 1px; height: 18px; background: var(--border); }
.cell-time { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
.row-actions { display: inline-flex; align-items: center; justify-content: flex-end; gap: var(--space-2); }
.row-actions .link { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); }
.row-actions .link svg { width: 13px; height: 13px; }
:deep(.data-table__table tbody td) { font-size: 13px; }
:deep(.data-table__table th:last-child),
:deep(.data-table__table td:last-child) { padding-inline-end: var(--space-2); }
</style>
