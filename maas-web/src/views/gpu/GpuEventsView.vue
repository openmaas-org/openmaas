<script setup lang="ts">
/** GPU 调度事件：按操作聚合、语义化对象与事件详情。 */
import { computed, ref } from 'vue'
import { PhArchive, PhArrowsClockwise, PhCaretRight, PhClock, PhCopy, PhDownloadSimple, PhListBullets, PhStack } from '@phosphor-icons/vue'
import { PageHeader, DataTable, PaginationBar, FilterDropdown, ErrorState, RefreshControl, SearchInput } from '@/components/common'
import { listGpuEventGroups, listGpuEvents, type GpuEvent, type GpuEventGroup } from '@/api/gpu'
import GpuSectionTabs from './GpuSectionTabs.vue'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { usePageSize } from '@/composables/usePageSize'
import { useToast } from '@/composables/useToast'
import { useMinimizablePanel } from '@/composables/useMinimizablePanel'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { copyText } from '@/utils/clipboard'
import GpuEventDetailDrawer from './GpuEventDetailDrawer.vue'

const toast = useToast()
const rows = ref<GpuEventGroup[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('gpuevents', 10)
const loading = ref(false)
const failed = ref(false)
const type = ref<string | number | null>(null)
const keyword = ref('')
const rawMode = ref(false)
const selectedGroup = ref<GpuEventGroup | null>(null)
const detailIndex = ref(0)
const {
  visible: detailVisible, minimized: detailMinimized, open: openDetailPanel,
  close: closeDetailPanel, onMinimized: onDetailMinimized, restore: restoreDetailPanel
} = useMinimizablePanel()
const range = ref<'24h' | '7d' | '30d' | '90d' | 'all'>('7d')
const archived = ref(false)
const rangeOptions = [
  { label: tt('gpu.range.24h', '近 24 小时'), value: '24h' },
  { label: tt('gpu.range.7d', '近 7 天'), value: '7d' },
  { label: tt('gpu.range.30d', '近 30 天'), value: '30d' },
  { label: tt('gpu.range.90d', '近 90 天'), value: '90d' },
  { label: tt('gpu.range.all', '全部'), value: 'all' }
]
const fromMs = computed(() => {
  const hours = range.value === '24h' ? 24 : range.value === '7d' ? 24 * 7
    : range.value === '30d' ? 24 * 30 : range.value === '90d' ? 24 * 90 : 0
  return hours ? Date.now() - hours * 3600_000 : undefined
})

const typeOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('gpu.eventType.alloc', '分配'), value: 'alloc' },
  { label: tt('gpu.eventType.release', '释放'), value: 'release' },
  { label: tt('gpu.event.timeout_unload', '空闲超时卸载'), value: 'timeout_unload' },
  { label: tt('gpu.event.wakeup', '唤醒'), value: 'wakeup' },
  { label: tt('gpu.event.manual_release', '手动释放'), value: 'manual_release' },
  { label: tt('gpu.event.idle_unload', '空闲卸载'), value: 'idle_unload' },
  { label: tt('gpu.event.guard_unload', 'Guard 卸载'), value: 'guard_unload' },
  { label: tt('gpu.event.cache_eviction', '缓存淘汰'), value: 'cache_eviction' },
  { label: tt('gpu.event.observed_mismatch', '释放差异'), value: 'observed_mismatch' },
  { label: tt('gpu.event.resident_loaded', '模型开始驻留'), value: 'resident_loaded' },
  { label: tt('gpu.event.resident_unloaded', '模型已卸载'), value: 'resident_unloaded' },
  { label: tt('gpu.eventType.lease', '租约生命周期'), value: 'lease' },
  { label: tt('gpu.eventType.offline', '离线'), value: 'offline' }
]

const columns: ColumnDef<GpuEventGroup>[] = [
  { key: 'type', label: tt('gpu.eventTypePhase', '事件 / 阶段'), width: 190 },
  { key: 'taskId', label: tt('gpu.eventObject', '对象'), width: 230 },
  { key: 'nodeId', label: `${tt('gpu.node', '节点')} / ${tt('gpu.device', 'GPU')}`, width: 190 },
  { key: 'memory', label: tt('gpu.memoryEvidence', '显存证据'), width: 190 },
  { key: 'reason', label: tt('gpu.reasonSource', '原因 / 来源'), minWidth: 190 },
  { key: 'createdAt', label: tt('gpu.time', '时间'), width: 150, align: 'right', formatter: (v) => shortDateTime(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 80, fixed: 'right', align: 'right' }
]

const EVENT_LABELS: Record<string, string> = {
  alloc: '分配', release: '释放', idle_unload: '空闲卸载', timeout_unload: '空闲超时卸载',
  wakeup: '唤醒', manual_release: '手动释放', guard_unload: 'Guard 卸载',
  cache_eviction: '缓存淘汰', observed_mismatch: '释放差异',
  resident_loaded: '模型开始驻留', resident_unloaded: '模型已卸载',
  known_resident: '已知驻留', offline: '节点离线', lease: '租约生命周期'
}
const PHASE_LABELS: Record<string, string> = {
  requested: '已申请', queued: '排队中', promoted: '出队', reserved: '已分配',
  load_started: '开始加载', loaded: '已加载', heartbeat: '心跳',
  release_requested: '请求释放', release_observed: '观察到释放',
  released: '已释放', released_verified: '释放已确认', orphaned: '孤儿',
  orphan_acked: '孤儿已确认', cancelled: '已取消', lease_timeout: '排队超时',
  resident_loaded: '模型开始驻留', resident_unloaded: '模型已卸载'
}
function eventTypeLabel(event: GpuEvent): string {
  return tt(`gpu.event.${event.type}`, EVENT_LABELS[event.type] || event.type)
}
function eventPhaseLabel(event: GpuEvent): string {
  return event.phase ? tt(`gpu.phase.${event.phase}`, PHASE_LABELS[event.phase] || event.phase) : ''
}

/** 事件严重级别：自动操作默认 neutral，失败才升级。 */
function eventSeverity(row: GpuEvent): 'normal' | 'info' | 'warning' | 'danger' {
  if (row.detail?.result === 'failed') return 'warning'
  if (row.type === 'offline') return 'danger'
  if (row.type === 'observed_mismatch' || row.type === 'guard_unload'
      || row.type === 'timeout_unload' || row.type === 'orphaned') return 'warning'
  if (row.type === 'lease' && (row.phase === 'orphaned' || row.phase === 'lease_timeout')) return 'warning'
  if (row.type === 'lease' || row.type === 'alloc' || row.type === 'release'
      || row.type === 'wakeup' || row.type === 'manual_release') return 'info'
  return 'normal'
}

/** 把内部 taskId 转成用户能理解的对象。 */
function eventObject(row: GpuEvent): { title: string; sub: string } {
  const taskId = row.taskId || ''
  const worker = row.workerId || row.nodeId || ''
  const model = typeof row.detail?.modelId === 'string' ? row.detail.modelId : ''
  const typeLabel = eventTypeLabel(row)
  if (['resident_loaded', 'resident_unloaded', 'idle_unload', 'guard_unload', 'cache_eviction'].includes(row.type)) {
    return { title: `${typeLabel}${worker ? ` · ${worker}` : ''}`, sub: model || (row.leaseId ? `lease ${shortId(row.leaseId)}` : '') }
  }
  let title = ''
  if (taskId.startsWith('imagegen:')) title = `${tt('gpu.object.imagegen', '图像生成')}${worker ? ` · ${worker}` : ''}`
  else if (taskId.startsWith('training:')) title = `${tt('gpu.object.training', '训练任务')} · ${shortId(taskId)}`
  else if (taskId.startsWith('compress:')) title = `${tt('gpu.object.compress', '压缩任务')} · ${shortId(taskId)}`
  else if (taskId.startsWith('inference:')) title = `${tt('gpu.object.inference', '推理实例')} · ${shortId(taskId)}`
  else if (taskId.startsWith('translation:')) {
    const model = taskId.slice('translation:'.length)
    title = `${tt('gpu.object.translationResident', '翻译模型驻留')}${worker ? ` · ${worker}` : ''}${model ? ` · ${model}` : ''}`
  }
  else if (taskId.startsWith('worker-base:')) title = `${tt('gpu.object.workerBase', '基础进程预留')}${worker ? ` · ${worker}` : ''}`
  else if (taskId) title = shortId(taskId)
  else if (worker) title = `${tt('gpu.object.worker', 'Worker')} · ${worker}`
  else if (row.leaseId) title = `${tt('gpu.object.lease', '租约')} · ${shortId(row.leaseId)}`
  else title = typeLabel || '—'
  if (model) title += ` · ${model}`
  const sub = taskId && taskId !== title ? `task ${shortId(taskId)}` : (row.leaseId ? `lease ${shortId(row.leaseId)}` : '')
  return { title, sub }
}

/** 对象完整气泡：列表截断显示，但悬停始终能看到完整 ID。 */
function eventObjectTooltip(row: GpuEvent): string {
  const obj = eventObject(row)
  return [
    obj.title,
    row.taskId ? `taskId: ${row.taskId}` : '',
    row.leaseId ? `leaseId: ${row.leaseId}` : '',
    row.workerId ? `workerId: ${row.workerId}` : ''
  ].filter(Boolean).join('\n')
}

function shortId(value?: string): string {
  if (!value) return '—'
  return value.length > 18 ? `${value.slice(0, 12)}…` : value
}

/** 节点显示：主机名优先，GPU 同行；完整 ID 第二行。 */
function nodeTitle(row: GpuEvent): string {
  return row.nodeHostname || row.nodeId || '—'
}

/** 一组事件中可用的显存证据。 */
function memoryEvidence(group: GpuEventGroup): string {
  const events = [group.primary, ...(group.events || [])]
  const fields: Array<[string, string, string]> = [
    ['residentMb', 'gpu.evidence.resident', '驻留'], ['peakMb', 'gpu.evidence.peak', '峰值'],
    ['observedMb', 'gpu.evidence.observed', '观察'],
    ['actualDropMb', 'gpu.evidence.actualDrop', '实际下降'], ['baselineMb', 'gpu.evidence.baseline', '基线'],
    ['requiredMb', 'gpu.evidence.required', '预算']
  ]
  for (const event of events) {
    const parts = fields
      .filter(([key]) => event.detail?.[key] != null)
      .map(([key, i18nKey, label]) => `${tt(i18nKey, label)} ${formatMiB(event.detail?.[key])}`)
    if (parts.length) return parts.join(' · ')
  }
  return '—'
}

function formatMiB(value: unknown): string {
  const mb = Number(value)
  if (!Number.isFinite(mb)) return String(value)
  return mb >= 1024 ? `${(mb / 1024).toFixed(1)} GiB` : `${mb.toFixed(0)} MiB`
}

function shortDateTime(iso?: string): string {
  if (!iso) return '—'
  const d = new Date(iso)
  const p = (n: number): string => String(n).padStart(2, '0')
  if (Number.isNaN(d.getTime())) return String(iso).replace('T', ' ').slice(0, 19)
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

async function copyNode(row: GpuEvent): Promise<void> {
  if (!row.nodeId) return
  if (await copyText(row.nodeId)) toast.success(tt('common.copied', '已复制'))
  else toast.error(tt('common.copyFailed', '复制失败'))
}

/** 打开详情。 */
function openDetail(group: GpuEventGroup): void {
  const index = rows.value.findIndex((item) => item.primary.id === group.primary.id)
  selectedGroup.value = group
  detailIndex.value = Math.max(0, index)
  openDetailPanel()
}

/** 翻页，跨页时自动加载相邻页。 */
async function moveDetail(delta: number): Promise<void> {
  const next = detailIndex.value + delta
  if (next >= 0 && next < rows.value.length) {
    detailIndex.value = next
    selectedGroup.value = rows.value[next]
    return
  }
  if (delta < 0 && page.value > 1) {
    page.value -= 1
    await fetchList(false, true)
    detailIndex.value = rows.value.length - 1
    selectedGroup.value = rows.value[detailIndex.value] || null
  } else if (delta > 0 && page.value < pageCount.value) {
    page.value += 1
    await fetchList(false, true)
    detailIndex.value = 0
    selectedGroup.value = rows.value[0] || null
  }
}

function setArchived(value: boolean): void {
  if (archived.value === value) return
  archived.value = value
  page.value = 1
  void fetchList()
}
function setRawMode(value: boolean): void {
  if (rawMode.value === value) return
  rawMode.value = value
  page.value = 1
  void fetchList()
}
let searchTimer: number | undefined
function onSearch(): void {
  page.value = 1
  if (searchTimer != null) window.clearTimeout(searchTimer)
  searchTimer = window.setTimeout(() => { void fetchList() }, 300)
}
function resetFilter(): void {
  type.value = null
  range.value = '7d'
  archived.value = false
  rawMode.value = false
  keyword.value = ''
  page.value = 1
  void fetchList()
}

/** GPU 事件列表统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const gpuEvents = useResourceList<GpuEventGroup>({
  namespace: 'gpuEvents:v1',
  keyParts: () => `${page.value}|${size.value}|${type.value}|${range.value}|${archived.value}|${rawMode.value}|${keyword.value.trim()}`,
  fetch: async () => {
    failed.value = false
    if (rawMode.value) {
      const res = await listGpuEvents({
        page: page.value, size: size.value, type: type.value ? String(type.value) : undefined,
        q: keyword.value.trim() || undefined,
        from: fromMs.value, to: Date.now(), archived: archived.value
      })
      return { items: res.items.map((event) => ({ primary: event, events: [event], count: 1 })), total: res.total }
    }
    const metrics = type.value === 'idle_unload' || type.value === 'cache_eviction'
    const res = await listGpuEventGroups({
      page: page.value, size: size.value, type: type.value ? String(type.value) : undefined,
      q: keyword.value.trim() || undefined,
      from: fromMs.value, to: Date.now(), archived: archived.value, includeMetrics: metrics
    })
    return { items: res.items, total: res.total }
  },
  apply: (items, totalCount) => {
    rows.value = items
    total.value = totalCount
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (value) => { loading.value = value },
  onError: () => { failed.value = true }
})

async function fetchList(silent = false, manual = false): Promise<void> {
  await gpuEvents.refresh(silent, manual)
}
function onFilter(): void {
  page.value = 1
  void fetchList()
}
async function onPage(p: number): Promise<void> {
  page.value = p
  await fetchList(false, true)
}
function onSize(s: number): void {
  size.value = s
  page.value = 1
  void fetchList()
}
const pageCount = computed(() => Math.max(1, Math.ceil(total.value / size.value)))
const hasRows = computed(() => rows.value.length > 0)
const detailPosition = computed(() => (page.value - 1) * size.value + detailIndex.value)
const canPrev = computed(() => detailIndex.value > 0 || page.value > 1)
const canNext = computed(() => detailIndex.value < rows.value.length - 1 || page.value < pageCount.value)

/** 导出原始事件 CSV，保留审计字段。 */
async function exportCsv(): Promise<void> {
  try {
    const res = await listGpuEvents({
      page: 1, size: 5000, type: type.value ? String(type.value) : undefined,
      from: fromMs.value, to: Date.now(), archived: archived.value
    })
    const header = ['type', 'phase', 'leaseId', 'taskId', 'workerId', 'nodeId', 'deviceIndex', 'actor', 'reason', 'createdAt']
    const escape = (value: unknown): string => `"${String(value ?? '').replace(/"/g, '""')}"`
    const lines = [header.join(','), ...res.items.map((row) => [
      row.type, row.phase, row.leaseId, row.taskId, row.workerId, row.nodeId,
      row.deviceIndex, row.actor, row.reason, row.createdAt
    ].map(escape).join(','))]
    const blob = new Blob([`\ufeff${lines.join('\n')}`], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `gpu-events-${new Date().toISOString().slice(0, 10)}.csv`
    link.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

const auto = useAutoRefresh({ key: 'gpuevents', fetch: (silent, manual) => fetchList(silent, manual), defaultInterval: 15 })
</script>

<template>
  <div>
    <PageHeader :title="tt('gpu.events', 'GPU 调度事件')" :subtitle="tt('gpu.eventsSubtitle', '默认按一次操作聚合；可切换原始事件审计')">
      <template #actions>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <GpuSectionTabs />

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('gpu.eventSearch', '搜索对象、worker、节点、模型')" @update:model-value="onSearch" />
      <FilterDropdown v-model="type" :options="typeOptions" :label="tt('gpu.eventTypeLabel', '事件')" @update:model-value="onFilter" />
      <FilterDropdown v-model="range" :options="rangeOptions" :label="tt('gpu.timeRange', '时间范围')" @update:model-value="onFilter" />
      <div class="segmented" role="group" :aria-label="tt('gpu.eventScope', '事件范围')">
        <button type="button" :aria-pressed="!archived" :class="{ 'is-active': !archived }" @click="setArchived(false)">
          <PhClock :size="14" /> {{ tt('gpu.currentEvents', '当前事件') }}
        </button>
        <button type="button" :aria-pressed="archived" :class="{ 'is-active': archived }" @click="setArchived(true)">
          <PhArchive :size="14" /> {{ tt('gpu.archivedEvents', '归档事件') }}
        </button>
      </div>
      <div class="segmented" role="group" :aria-label="tt('gpu.eventMode', '展示方式')">
        <button type="button" :aria-pressed="!rawMode" :class="{ 'is-active': !rawMode }" @click="setRawMode(false)">
          <PhStack :size="14" /> {{ tt('gpu.aggregateEvents', '按操作聚合') }}
        </button>
        <button type="button" :aria-pressed="rawMode" :class="{ 'is-active': rawMode }" @click="setRawMode(true)">
          <PhListBullets :size="14" /> {{ tt('gpu.rawEvents', '原始事件') }}
        </button>
      </div>
      <span class="toolbar-sep" aria-hidden="true"></span>
      <button class="btn" type="button" @click="resetFilter"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
      <button class="btn" type="button" @click="exportCsv"><PhDownloadSimple :size="14" /> {{ tt('gpu.exportCsvRaw', '导出原始事件 CSV') }}</button>
      <span class="muted event-count">{{ tt('gpu.eventCount', '当前 {count} 条', { count: total }) }}</span>
    </div>

    <ErrorState v-if="failed && !loading" :message="tt('gpu.loadFailed', '数据加载失败')" @retry="fetchList()" />
    <template v-else>
      <DataTable :columns="columns" :rows="rows" :loading="loading" dense
        :empty-title="tt('gpu.noEvents', '暂无调度事件')"
        :empty-description="tt('gpu.noEventsDesc', '分配/释放发生时记录')">
        <template #cell-type="{ row }">
          <div class="event-type">
            <span class="badge" :class="`badge--${eventSeverity(row.primary)}`">
              {{ eventTypeLabel(row.primary) }}
              <span v-if="row.count > 1" class="event-type__count">{{ row.count }}</span>
            </span>
            <span v-if="row.primary.phase" class="event-type__phase">{{ eventPhaseLabel(row.primary) }}</span>
          </div>
        </template>
        <template #cell-taskId="{ row }">
          <div class="event-object" :title="eventObjectTooltip(row.primary)">
            <span class="event-object__title">{{ eventObject(row.primary).title }}</span>
            <span v-if="eventObject(row.primary).sub" class="event-object__sub">{{ eventObject(row.primary).sub }}</span>
          </div>
        </template>
        <template #cell-nodeId="{ row }">
          <div class="event-node">
            <span class="event-node__main">{{ nodeTitle(row.primary) }}<span v-if="row.primary.deviceIndex != null" class="muted"> · GPU{{ row.primary.deviceIndex }}</span>
              <button v-if="row.primary.nodeId && !row.primary.nodeHostname" class="icon-link" type="button" :title="tt('gpu.copyNodeId', '复制节点 ID')" @click="copyNode(row.primary)"><PhCopy :size="11" /></button>
            </span>
            <span v-if="row.primary.nodeHostname" class="event-node__id"><span class="mono">{{ row.primary.nodeId || '—' }}</span><button v-if="row.primary.nodeId" class="icon-link" type="button" :title="tt('gpu.copyNodeId', '复制节点 ID')" @click="copyNode(row.primary)"><PhCopy :size="11" /></button></span>
          </div>
        </template>
        <template #cell-memory="{ row }">
          <span class="cell-memory">{{ memoryEvidence(row) }}</span>
        </template>
        <template #cell-reason="{ row }">
          <div class="event-reason">
            <span>{{ row.primary.reason || '—' }}</span>
            <span class="muted">{{ row.primary.source || '—' }} · {{ row.primary.actor || 'system' }}</span>
          </div>
        </template>
        <template #cell-createdAt="{ row }">
          <span class="cell-time">{{ shortDateTime(row.primary.createdAt) }}</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="event-actions">
            <button class="link event-detail-link" type="button" @click="openDetail(row)"><PhCaretRight :size="12" /> {{ tt('gpu.detailLabel', '详情') }}</button>
          </div>
        </template>
      </DataTable>
      <PaginationBar v-if="hasRows" :total="total" :page="page" :size="size"
        @update:page="onPage" @update:size="onSize" />
    </template>
    <GpuEventDetailDrawer :visible="detailVisible" :group="selectedGroup" :index="detailPosition"
      :count="total" :has-prev="canPrev" :has-next="canNext" :minimized="detailMinimized"
      @close="closeDetailPanel" @update:minimized="onDetailMinimized" @restore="restoreDetailPanel"
      @prev="moveDetail(-1)" @next="moveDetail(1)" />
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}
.toolbar-sep { width: 1px; height: 18px; background: var(--border); }
.segmented { display: inline-flex; overflow: hidden; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); }
.segmented button { display: inline-flex; align-items: center; gap: 4px; height: var(--control-height); padding: 0 10px; border: 0; border-right: 1px solid var(--border); background: transparent; color: var(--text-secondary); cursor: pointer; font-size: var(--fs-small); }
.segmented button:last-child { border-right: 0; }
.segmented button:hover { background: var(--bg-hover); color: var(--text-primary); }
.segmented button.is-active { background: color-mix(in srgb, var(--color-primary) 10%, var(--bg-surface)); color: var(--color-primary); }
.cell-time { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
:deep(.data-table__table tbody td) { font-size: 13px; }
:deep(.data-table__table th:last-child),
:deep(.data-table__table td:last-child) { padding-inline-end: var(--space-2); }
.badge {
  padding: 1px 8px;
  border-radius: 999px;
  font-size: var(--fs-caption);
  border: 1px solid var(--border);
}
.badge--alloc {
  color: var(--color-primary);
  border-color: var(--color-primary);
}
.badge--release {
  color: var(--text-tertiary);
}
.badge--offline {
  color: var(--color-danger);
  border-color: var(--color-danger);
}
.badge--timeout_unload {
  color: var(--color-warning);
  border-color: var(--color-warning);
}
.badge--wakeup {
  color: var(--color-primary);
  border-color: var(--color-primary);
}
.badge--manual_release {
  color: var(--color-danger);
  border-color: var(--color-danger);
}
.badge--normal {
  color: var(--text-tertiary);
  border-color: var(--border);
}
.badge--info {
  color: var(--color-primary);
  border-color: var(--color-primary);
}
.badge--warning {
  color: var(--color-warning);
  border-color: var(--color-warning);
}
.badge--danger {
  color: var(--color-danger);
  border-color: var(--color-danger);
}
.event-count { margin-left: auto; font-size: var(--fs-caption); }
.event-type { display: flex; flex-direction: column; align-items: flex-start; gap: 3px; }
.event-type__count { display: inline-block; margin-left: 4px; padding: 0 4px; border-radius: 999px; background: color-mix(in srgb, currentColor 12%, transparent); font-size: 10px; }
.event-type__phase { color: var(--text-tertiary); font-size: var(--fs-caption); }
.event-object { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.event-object__title { overflow: hidden; color: var(--text-primary); text-overflow: ellipsis; white-space: nowrap; }
.event-object__sub { overflow: hidden; color: var(--text-tertiary); font-family: var(--font-mono, monospace); font-size: var(--fs-caption); text-overflow: ellipsis; white-space: nowrap; }
.event-node { display: flex; flex-direction: column; gap: 2px; font-size: var(--fs-small); overflow-wrap: anywhere; }
.event-node__main { color: var(--text-primary); font-weight: var(--fw-medium); }
.event-node__id { display: flex; align-items: center; gap: 4px; color: var(--text-tertiary); font-size: var(--fs-caption); overflow-wrap: anywhere; }
.icon-link { display: inline-flex; padding: 0; border: 0; background: none; color: var(--text-tertiary); cursor: pointer; }
.icon-link:hover { color: var(--color-primary); }
.event-detail-link { white-space: nowrap; }
.cell-memory { font-size: var(--fs-caption); line-height: 1.45; overflow-wrap: anywhere; }
.event-reason { display: flex; flex-direction: column; gap: 2px; font-size: var(--fs-small); }
.event-reason .muted { color: var(--text-tertiary); font-size: var(--fs-caption); }
.event-actions { display: flex; align-items: center; justify-content: flex-end; gap: 10px; white-space: nowrap; }
:deep(.data-table__table td.is-fixed) { background: var(--bg-surface); }
:deep(.data-table__table thead th.is-fixed) { background: var(--bg-header); }
.badge--lease {
  color: var(--color-primary);
  border-color: var(--color-primary);
}
</style>
