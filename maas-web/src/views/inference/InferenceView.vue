<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * InferenceView 推理服务列表 —— 对照推理模块 第 2 步
 *
 * 筛选（名称/引擎/状态）+ 分页 + 条件行操作（停止/删除）+ 创建对话框 + 四态。
 */
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  PhArrowLineDown,
  PhArrowsClockwise,
  PhArrowsLeftRight,
  PhChatCircleDots,
  PhEye,
  PhLightning,
  PhPencil,
  PhPlay,
  PhPlugsConnected,
  PhPlus,
  PhStop,
  PhTrash
} from '@phosphor-icons/vue'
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
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { usePageSize } from '@/composables/usePageSize'
import { useEventStream } from '@/composables/useEventStream'
import { mergeById } from '@/utils/mergeRows'
import { announce } from '@/utils/announcer'
import { useAssistantContext } from '@/composables/useAssistantContext'
import { pageFacts } from '@/components/assistant/contextSchema'
import InferenceFormDialog from './InferenceFormDialog.vue'
import { deleteInference, listInferences, releaseInference, startInference, stopInference } from '@/api/inference'
import { getColdTaskIds } from '@/api/gpu'
import { useGpuWake } from '@/composables/useGpuWake'
import type { InferenceEngine, InferenceInstance, InferenceStatus } from '@/api/types'
import type { ColumnDef, SortOrder } from '@/types/ui'
import { tt } from '@/utils/i18nText'

const router = useRouter()
const toast = useToast()
const { formatDate } = useLocale()

const rows = ref<InferenceInstance[]>([])

// SSE 实时更新（轮询兜底）
const stream = useEventStream(['inference-instance'], (e) => {
  const d = e.data as Record<string, unknown>
  const row = rows.value.find((r) => String(r.id) === String(d.id))
  if (!row) return
  const prev = row.status
  if (typeof d.status === 'string') row.status = d.status as typeof row.status
  if (prev !== row.status) announce(tt('common.announceStatus', '状态已更新：{status}', { status: String(row.status) }))
  if (typeof d.errorMessage === 'string') row.errorMessage = d.errorMessage
})
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('inference', 10)
const loading = ref(false)
const failed = ref(false)

const keyword = ref('')
const engine = ref<string | number | null>(null)
const status = ref<string | number | null>(null)
const selected = ref<Array<string | number>>([])
const sortBy = ref('')
const sortOrder = ref<SortOrder>(null)

const coldIds = ref<Set<string>>(new Set())
const { wake, isWaking } = useGpuWake()
const formVisible = ref(false)
const formMode = ref<'create' | 'edit'>('create')
const formInstance = ref<InferenceInstance | null>(null)
const confirm = ref<{ visible: boolean; id: string; name: string; action: 'stop' | 'delete' }>({
  visible: false, id: '', name: '', action: 'stop'
})

const engineOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('inferenceEngine.transformers', 'transformers'), value: 'transformers' },
  { label: 'vLLM', value: 'vllm' },
  { label: 'llama.cpp', value: 'llama-cpp' },
  { label: 'TGI', value: 'tgi' },
  { label: 'Ollama', value: 'ollama' }
]
const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('inferenceStatus.creating', '创建中'), value: 'creating' },
  { label: tt('inferenceStatus.deploying', '部署中'), value: 'deploying' },
  { label: tt('inferenceStatus.running', '运行中'), value: 'running' },
  { label: tt('inferenceStatus.upgrading', '升级中'), value: 'upgrading' },
  { label: tt('inferenceStatus.degraded', '降级'), value: 'degraded' },
  { label: tt('inferenceStatus.failed', '失败'), value: 'failed' },
  { label: tt('inferenceStatus.stopped', '已停止'), value: 'stopped' }
]

const columns: ColumnDef<InferenceInstance>[] = [
  { key: 'name', label: tt('inference.name', '名称'), width: 220, fixed: 'left', sortable: true },
  { key: 'baseModelId', label: tt('inference.baseModel', '基座模型'), width: 150, formatter: (v) => (v ? String(v) : '—') },
  { key: 'loraName', label: tt('inference.loraArtifact', 'LoRA'), width: 150, formatter: (v) => (v ? String(v) : '—') },
  { key: 'engine', label: tt('inference.backend', '后端'), width: 110, align: 'center', sortable: true },
  { key: 'status', label: tt('common.status', '状态'), width: 110, align: 'center', sortable: true },
  { key: 'publicEndpointUrl', label: tt('inference.endpoint', '端点地址'), width: 260, formatter: (v) => (v ? String(v) : '—') },
  { key: 'gpuCount', label: tt('createInference.gpuCount', 'GPU'), width: 80, align: 'right', sortable: true },
  { key: 'createdAt', label: tt('training.createdAt', '创建时间'), width: 140, align: 'center', sortable: true, formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 400, fixed: 'right', align: 'right' }
]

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
    const av = a[sortBy.value as keyof InferenceInstance] ?? ''
    const bv = b[sortBy.value as keyof InferenceInstance] ?? ''
    return av > bv ? dir : -dir
  })
})

/** 最近一次刷新是否静默（用于错误提示：仅非静默才弹 toast）。 */
let lastSilent = false

/** 推理实例列表统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const inferenceList = useResourceList<InferenceInstance>({
  namespace: 'inferences:v1',
  keyParts: () => `${page.value}|${size.value}|${keyword.value}|${engine.value}|${status.value}`,
  fetch: async () => {
    failed.value = false
    const res = await listInferences({
      page: page.value,
      size: size.value,
      keyword: keyword.value || undefined,
      engine: (engine.value as InferenceEngine) || undefined,
      status: (status.value as InferenceStatus) || undefined
    })
    return { items: res.items, total: res.total }
  },
  apply: (items, totalCount, silent) => {
    rows.value = silent ? mergeById(rows.value, items, (i) => String(i.id)) : items
    total.value = totalCount
    getColdTaskIds().then((ids) => { coldIds.value = ids }).catch(() => undefined)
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

/** 拉取数据（silent=后台静默；manual=手动刷新显示加载态）。 */
async function fetchList(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await inferenceList.refresh(silent, manual)
}

/** 处于过渡态（需轮询）的实例。 */
const hasTransitioning = computed(() =>
  rows.value.some((i) => ['creating', 'deploying', 'upgrading'].includes(i.status))
)

const auto = useAutoRefresh({
  key: 'inference',
  fetch: (silent, manual) => fetchList(silent, manual),
  defaultInterval: 10,
  fastWhen: () => hasTransitioning.value && !stream.connected.value,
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
  engine.value = null
  status.value = null
  page.value = 1
  void fetchList()
}

function canStop(row: InferenceInstance): boolean {
  return row.status === 'running' || row.status === 'degraded'
}
function canDelete(row: InferenceInstance): boolean {
  return row.status === 'failed' || row.status === 'stopped'
}
useAssistantContext('inference', () => {
  const running = rows.value.filter((r) => r.status === 'running' || r.status === 'degraded').length
  const cold = rows.value.filter((r) => isCold(r)).length
  return pageFacts('/inference', '推理服务', 'inference', 'list', [
    { key: 'total', value: total.value, label: '端点数' },
    { key: 'running', value: running, label: '运行中' },
    { key: 'cold', value: cold, label: '已休眠' }
  ], { cold })
})

function canStart(row: InferenceInstance): boolean {
  return row.status === 'failed'
}
function canRelease(row: InferenceInstance): boolean {
  return row.status === 'running' || row.status === 'degraded'
}

/** cold：实例 stopped 且曾因空闲超时卸载显存。 */
function isCold(row: InferenceInstance): boolean {
  return row.status === 'stopped' && coldIds.value.has(String(row.id))
}

/** 状态展示：cold 覆盖 stopped。 */
function displayStatus(row: InferenceInstance): string {
  return isCold(row) ? 'cold' : row.status
}

/** COLD / stopped 端点可唤醒。 */
function canWake(row: InferenceInstance): boolean {
  return row.status === 'stopped'
}

async function doWake(row: InferenceInstance): Promise<void> {
  const ok = await wake(row.id)
  if (ok) toast.success(tt('gpu.action.wakeSuccess', '模型已唤醒'))
  else toast.error(tt('gpu.action.wakeTimeout', '唤醒超时，请稍后重试'))
  await fetchList()
}

async function doRelease(row: InferenceInstance): Promise<void> {
  try {
    await releaseInference(row.id)
    toast.success(tt('inference.releaseSuccess', '已释放显存'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  }
}
function canChat(row: InferenceInstance): boolean {
  return row.status === 'running' || row.status === 'degraded'
}

async function doStart(row: InferenceInstance): Promise<void> {
  try {
    await startInference(row.id)
    toast.success(tt('inference.startSuccess', '已启动'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function ask(row: InferenceInstance, action: 'stop' | 'delete'): void {
  confirm.value = { visible: true, id: row.id, name: row.name, action }
}

async function doConfirm(): Promise<void> {
  const { id, action } = confirm.value
  try {
    if (action === 'stop') {
      await stopInference(id)
      toast.success(tt('inference.stopSuccess', '已停止'))
    } else {
      await deleteInference(id)
      toast.success(tt('inference.deleteSuccess', '已删除'))
    }
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    confirm.value.visible = false
  }
}

function openCreate(): void {
  formMode.value = 'create'
  formInstance.value = null
  formVisible.value = true
}

function openEdit(row: InferenceInstance): void {
  formMode.value = 'edit'
  formInstance.value = row
  formVisible.value = true
}

function onSaved(): void {
  formVisible.value = false
  void fetchList()
}


</script>

<template>
  <div>
    <PageHeader :title="tt('inference.title', '推理实例')" :subtitle="tt('inference.subtitle', '部署与管理 OpenAI 兼容推理服务')">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/inference/canary')">
          <PhArrowsLeftRight :size="16" />
          {{ tt('inferenceRoute.entry', '灰度发布') }}
        </button>
        <button class="btn" type="button" @click="router.push('/inference/openai')">
          <PhPlugsConnected :size="16" />
          {{ tt('inference.openaiAccess', 'OpenAI 接入') }}
        </button>
        <button class="btn btn--primary" type="button" @click="openCreate">
          <PhPlus :size="16" weight="bold" />
          {{ tt('inference.create', '创建推理服务') }}
        </button>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('inference.searchPlaceholder', '搜索实例名称')" @update:model-value="onSearch" />
      <span class="toolbar-sep" aria-hidden="true"></span>
      <FilterDropdown v-model="engine" :options="engineOptions" :label="tt('inference.filterEngine', '引擎')" @update:model-value="onFilter" />
      <FilterDropdown v-model="status" :options="statusOptions" :label="tt('inference.filterStatus', '状态')" @update:model-value="onFilter" />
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
        :empty-title="tt('inference.emptyTitle', '暂无推理实例')"
        :empty-description="tt('inference.emptyDesc', '创建您的第一个推理服务')"
        :empty-action-text="tt('inference.create', '创建推理服务')"
        @empty-action="openCreate"
      >
        <template #cell-name="{ value, row }">
          <router-link class="link-text" :to="`/inference/${row.id}`">{{ value }}</router-link>
        </template>
        <template #cell-engine="{ value }">
          <StatusTag :status="String(value)" type="engine" />
        </template>
        <template #cell-status="{ row }">
          <StatusTag :status="displayStatus(row)" type="inference" />
        </template>
        <template #cell-publicEndpointUrl="{ value }">
          <code v-if="value" class="endpoint">{{ value }}</code>
          <span v-else>—</span>
        </template>
        <template #cell-createdAt="{ row }">
          <span class="cell-time">{{ shortDateTime(row.createdAt) }}</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link link--muted" type="button" @click.stop="router.push(`/inference/${row.id}`)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
            <span class="actions-sep" aria-hidden="true"></span>
            <button v-if="canChat(row)" class="link link--primary" type="button" @click.stop="router.push({ path: '/inference', query: { chat: row.id } })"><PhChatCircleDots :size="14" /> {{ tt('inference.chat', '对话') }}</button>
            <button v-if="canStart(row)" class="link link--primary" type="button" @click.stop="doStart(row)"><PhPlay :size="14" /> {{ tt('inference.start', '启动') }}</button>
            <button v-if="canWake(row)" class="link link--muted" type="button" :disabled="isWaking(row.id)" @click.stop="doWake(row)"><PhLightning :size="14" /> {{ isWaking(row.id) ? tt('gpu.action.waking', '正在唤醒…') : tt('gpu.action.wake', '唤醒') }}</button>
            <button v-if="canRelease(row)" class="link link--muted" type="button" @click.stop="doRelease(row)"><PhArrowLineDown :size="14" /> {{ tt('inference.release', '释放显存') }}</button>
            <button class="link link--muted" type="button" @click.stop="openEdit(row)"><PhPencil :size="14" /> {{ tt('inference.edit.action', '编辑') }}</button>
            <span class="actions-sep" aria-hidden="true"></span>
            <button v-if="canStop(row)" class="link link--danger" type="button" @click.stop="ask(row, 'stop')"><PhStop :size="14" /> {{ tt('inference.stop', '停止') }}</button>
            <button v-if="canDelete(row)" class="link link--danger" type="button" @click.stop="ask(row, 'delete')"><PhTrash :size="14" /> {{ tt('inference.delete', '删除') }}</button>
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

    <InferenceFormDialog
      :visible="formVisible"
      :mode="formMode"
      :initial-data="formInstance"
      @close="formVisible = false"
      @success="onSaved"
    />

    <ConfirmDialog
      v-model:visible="confirm.visible"
      :title="confirm.action === 'stop' ? tt('inference.stop', '停止') : tt('inference.delete', '删除')"
      :message="confirm.action === 'stop'
        ? tt('inference.stopConfirm', '确定停止推理实例「{name}」？', { name: confirm.name })
        : tt('inference.deleteConfirm', '确定删除推理实例「{name}」？', { name: confirm.name })"
      :danger="confirm.action === 'delete'"
      @confirm="doConfirm"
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
.link--danger {
  color: var(--color-danger);
}
.link--wake {
  color: var(--color-primary);
  font-weight: var(--fw-medium);
}
.link:disabled {
  opacity: 0.5;
  cursor: progress;
}
.endpoint {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-mono);
  color: var(--text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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
.actions-sep { width: 1px; height: 14px; background: var(--border); }
/* 列表字号一致性；操作列靠右紧凑 */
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
</style>
