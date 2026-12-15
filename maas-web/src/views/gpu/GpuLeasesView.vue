<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU 租约与队列：预算、实际占用、任务状态、释放对账与未纳管诊断。 */
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PageHeader, DataTable, FilterDropdown, ErrorState, PaginationBar, RefreshControl, SearchInput, StatCard } from '@/components/common'
import { ackGpuLease, ackGpuLeases, cancelGpuLease, getGpuDevice, getGpuObservability, getGpuUsage, listGpuUnmanaged, searchGpuLeases, type GpuDevice, type GpuLease, type GpuObservability, type GpuUnmanaged, type GpuUsage } from '@/api/gpu'
import { listImageGenWorkers, type ImageGenWorkerView } from '@/api/imagegen'
import { PhCaretRight, PhCheckCircle, PhClock, PhCopy, PhDesktop, PhWarning, PhXCircle } from '@phosphor-icons/vue'
import { useLocale } from '@/composables/useLocale'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { usePageSize } from '@/composables/usePageSize'
import { useResourceList } from '@/composables/useResourceList'
import { useToast } from '@/composables/useToast'
import { useMinimizablePanel } from '@/composables/useMinimizablePanel'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { copyText } from '@/utils/clipboard'
import GpuLeaseDetailDrawer from './GpuLeaseDetailDrawer.vue'
import GpuDeviceDialog from './GpuDeviceDialog.vue'
import GpuSectionTabs from './GpuSectionTabs.vue'

const { formatDate, formatBytes } = useLocale()
const toast = useToast()
const route = useRoute()
const router = useRouter()
const keyword = ref(String(route.query.q || ''))
const tab = ref<'leases' | 'unmanaged' | 'history'>(route.query.tab === 'unmanaged' ? 'unmanaged' : route.query.tab === 'history' ? 'history' : 'leases')
const isLeaseView = computed(() => tab.value !== 'unmanaged')
const state = ref<string | number>(route.query.tab === 'history' ? 'RELEASED' : String(route.query.state || 'ACTIVE'))
const rows = ref<GpuLease[]>([])
const total = ref(0)
const page = ref(Math.max(1, Number(route.query.page) || 1))
const { size } = usePageSize('gpuLeases', 20)
const loading = ref(false)
const failed = ref(false)
const usage = ref<GpuUsage | null>(null)
const unmanagedRows = ref<GpuUnmanaged[]>([])
const residentWorkers = ref<ImageGenWorkerView[]>([])
const observability = ref<GpuObservability | null>(null)
const attentionOnly = ref(route.query.attention === '1')
const drawerVisible = ref(false)
const selectedLeaseId = ref<string>()
const {
  visible: deviceVisible, minimized: deviceMinimized, open: openDevicePanel,
  close: closeDevicePanel, onMinimized: onDeviceMinimized, restore: restoreDevicePanel
} = useMinimizablePanel()
const selectedDevice = ref<{ nodeId: string; deviceIndex: number; hostname?: string; device?: GpuDevice } | null>(null)
const MIB = 1024 * 1024

const stateOptions = [
  { label: tt('gpu.leaseFilter.active', '活跃/队列'), value: 'ACTIVE' },
  { label: tt('gpu.leaseState.QUEUED', '排队'), value: 'QUEUED' },
  { label: tt('gpu.leaseState.RESERVED', '已分配'), value: 'RESERVED' },
  { label: tt('gpu.leaseState.RUNNING', '运行中'), value: 'RUNNING' },
  { label: tt('gpu.leaseState.RELEASING', '释放确认中'), value: 'RELEASING' },
  { label: tt('gpu.leaseState.ORPHANED', '需确认'), value: 'ORPHANED' },
  { label: tt('gpu.leaseState.RELEASED', '已结束'), value: 'RELEASED' }
]

const showDevice = ref(localStorage.getItem('gpu.lease.showDevice') !== 'false')
const showCost = ref(localStorage.getItem('gpu.lease.showCost') !== 'false')
const showHeartbeat = ref(localStorage.getItem('gpu.lease.showHeartbeat') !== 'false')
const loadedResidentWorkers = computed(() => residentWorkers.value.filter((worker) => worker.loaded))

const baseColumns: ColumnDef<GpuLease>[] = [
  { key: 'state', label: tt('common.status', '状态'), width: 96, align: 'center' },
  { key: 'taskId', label: tt('gpu.task', '任务'), width: 200 },
  { key: 'nodeId', label: `${tt('gpu.node', '节点')} / ${tt('gpu.device', 'GPU')}`, width: 170 },
  { key: 'requiredMb', label: tt('gpu.leaseBudget', '显存预算'), width: 82, align: 'right' },
  { key: 'actualMb', label: tt('gpu.leaseActual', '实际占用 / 使用率'), width: 150 },
  { key: 'deviceUsedMb', label: tt('gpu.deviceUsage', '设备占用'), width: 144, align: 'right' },
  { key: 'createdAt', label: tt('gpu.resourceCost', '资源占用·时 (GiB·h)'), width: 150, hideBelow: 1400 },
  { key: 'heartbeatAt', label: tt('gpu.runHeartbeat', '已运行 / 心跳'), width: 112, align: 'right' },
  { key: 'releasedAt', label: tt('gpu.endTime', '结束时间'), width: 135 },
  { key: 'actions', label: tt('common.actions', '操作'), width: 150, fixed: 'right', align: 'right' }
]

const columns = computed(() => baseColumns.filter((col) => {
  if (col.key === 'deviceUsedMb') return showDevice.value
  if (col.key === 'createdAt') return showCost.value
  if (col.key === 'heartbeatAt') return showHeartbeat.value
  if (col.key === 'releasedAt') return tab.value === 'history'
  return true
}))

function persistColumns(): void {
  localStorage.setItem('gpu.lease.showDevice', String(showDevice.value))
  localStorage.setItem('gpu.lease.showCost', String(showCost.value))
  localStorage.setItem('gpu.lease.showHeartbeat', String(showHeartbeat.value))
}

const unmanagedColumns: ColumnDef<GpuUnmanaged>[] = [
  { key: 'nodeId', label: `${tt('gpu.node', '节点')} / ${tt('gpu.device', 'GPU')}`, minWidth: 160 },
  { key: 'containerName', label: tt('gpu.occupant', '占用者'), minWidth: 190 },
  { key: 'taskId', label: tt('gpu.task', '任务'), minWidth: 160 },
  { key: 'pids', label: 'PID', width: 130 },
  { key: 'vramUsedBytes', label: tt('gpu.vram', '显存'), width: 110, align: 'right' },
  { key: 'reason', label: tt('gpu.reason', '原因'), minWidth: 150 },
  { key: 'managedStatus', label: tt('common.status', '状态'), width: 120, align: 'center' },
  { key: 'actions', label: tt('common.actions', '操作'), width: 140, fixed: 'right', align: 'right' }
]

/** 租约列表统一封装（SWR + 竞态取消 + 静默刷新）。 */
const leaseList = useResourceList<GpuLease>({
  namespace: 'gpuLeases:v1',
  keyParts: () => `${state.value}|${keyword.value.trim()}|${page.value}|${size.value}`,
  fetch: async () => {
    failed.value = false
    const [leasePage, usageView, obs, unmanaged, workers] = await Promise.all([
      searchGpuLeases({ state: String(state.value), q: keyword.value.trim(), page: page.value, size: size.value }),
      getGpuUsage().catch(() => null),
      getGpuObservability().catch(() => null),
      listGpuUnmanaged(keyword.value.trim()).catch(() => []),
      listImageGenWorkers().catch(() => [])
    ])
    usage.value = usageView
    observability.value = obs
    unmanagedRows.value = unmanaged
    residentWorkers.value = workers
    total.value = leasePage.total
    return { items: leasePage.items, total: leasePage.total }
  },
  apply: (items) => {
    rows.value = items
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (value) => {
    loading.value = value
  },
  onError: () => {
    failed.value = true
  }
})

/** 拉取数据（silent=后台静默；manual=手动刷新显示加载态）。 */
async function load(silent = false, manual = false): Promise<void> {
  await leaseList.refresh(silent, manual)
}

const auto = useAutoRefresh({
  key: 'gpuLeases',
  fetch: (silent, manual) => load(silent, manual),
  defaultInterval: 10
})

function syncQuery(): void {
  const query: Record<string, string> = { state: String(state.value) }
  if (attentionOnly.value) query.attention = '1'
  if (tab.value === 'unmanaged') query.tab = 'unmanaged'
  else if (tab.value === 'history') query.tab = 'history'
  if (keyword.value.trim()) query.q = keyword.value.trim()
  if (page.value > 1) query.page = String(page.value)
  if (size.value !== 20) query.size = String(size.value)
  if (drawerVisible.value && selectedLeaseId.value) query.leaseId = selectedLeaseId.value
  void router.replace({ query })
}

function onFilter(): void {
  attentionOnly.value = false
  page.value = 1
  syncQuery()
  void load(false, true)
}

function onSearch(): void {
  page.value = 1
  syncQuery()
  void load(false, true)
}

function onPage(next: number): void {
  page.value = next
  syncQuery()
  void load(false, true)
}

function onSize(next: number): void {
  size.value = next
  page.value = 1
  syncQuery()
  void load(false, true)
}

/** 卡片/筛选入口。 */
function goState(next: string): void {
  state.value = next
  attentionOnly.value = false
  tab.value = 'leases'
  page.value = 1
  syncQuery()
  void load(false, true)
}

function goAttention(): void {
  state.value = 'ACTIVE'
  attentionOnly.value = true
  tab.value = 'leases'
  page.value = 1
  syncQuery()
  void load(false, true)
}

function goUnmanaged(): void {
  tab.value = 'unmanaged'
  syncQuery()
  void load(false, true)
}

function goLeases(): void {
  tab.value = 'leases'
  if (state.value === 'RELEASED') state.value = 'ACTIVE'
  syncQuery()
  void load(false, true)
}

/** 最近结束：用一个明确入口展示 RELEASED，避免默认活跃列表把已完成任务藏起来。 */
function goHistory(): void {
  tab.value = 'history'
  state.value = 'RELEASED'
  attentionOnly.value = false
  page.value = 1
  syncQuery()
  void load(false, true)
}

/** 打开驻留 worker 的租约列表。 */
function openResidentLeases(worker: ImageGenWorkerView): void {
  keyword.value = worker.nodeId
  tab.value = 'leases'
  state.value = 'ACTIVE'
  attentionOnly.value = false
  page.value = 1
  syncQuery()
  void load(false, true)
}

/** 租约状态图标；颜色之外提供第二重语义。 */
function leaseStateIcon(value: string) {
  if (value === 'RUNNING') return PhCheckCircle
  if (value === 'RESERVED') return PhClock
  if (value === 'RELEASING') return PhClock
  if (value === 'ORPHANED') return PhWarning
  if (value === 'CANCELLED' || value === 'EXPIRED') return PhXCircle
  return PhClock
}

function leaseStateLabel(value: string): string {
  const labels: Record<string, string> = {
    QUEUED: '排队中', RESERVED: '已分配', RUNNING: '运行中',
    RELEASING: '释放确认中', ORPHANED: '需确认', RELEASED: '已结束'
  }
  return tt(`gpu.leaseState.${value}`, labels[value] ?? value)
}

/** 状态解释：不仅告诉用户是什么，还告诉用户下一步。 */
function leaseStateHint(value: string): string {
  const hints: Record<string, string> = {
    QUEUED: '等待显存准入；可查看队列位置和等待时长',
    RESERVED: '显存预算已锁定，worker 可以使用；实际占用以 worker 上报为准',
    RUNNING: 'worker 心跳正常，且已上报实际占用',
    RELEASING: '已请求释放，等待实际显存下降并完成对账',
    ORPHANED: '心跳异常或释放未确认；请先查看证据，再决定是否标记已释放',
    RELEASED: '租约已结束'
  }
  return hints[value] ?? value
}

/** 实际占用：优先任务上下文上报，其次租约/分配上报；未知不等于 0。 */
function actualValue(row: GpuLease): number | null {
  if (isBaseLease(row)) return null
  return row.taskContext?.actualVramMb ?? row.actualMb ?? null
}

/** 实际占用来源，避免“未上报”被误读为 0。 */
function actualSourceLabel(row: GpuLease): string {
  if (isBaseLease(row) || row.actualSource === 'not_applicable') return tt('gpu.notApplicable', '不适用')
  if (row.actualSource === 'task_context' || row.taskContext?.actualVramMb != null) {
    return tt('gpu.actualFromTask', '任务上报')
  }
  if (row.actualSource === 'allocation' || row.actualMb != null) return tt('gpu.actualFromWorker', '分配上报')
  return tt('gpu.notReported', '未上报')
}

/** 基础租约：只表达准入预留，不按任务实际展示。 */
function isBaseLease(row: GpuLease): boolean {
  return row.leaseKind === 'worker_base' || row.leaseType === 'WORKER_BASE'
}

/** 基础租约实际成本不适用。 */
function actualCostLabel(row: GpuLease): string {
  return isBaseLease(row) ? tt('gpu.notApplicable', '不适用') : actualCost(row) || tt('gpu.costUnknown', '未上报')
}

/** 实际占用展示：未知不等于 0。 */
function actualLabel(row: GpuLease): string {
  if (isBaseLease(row)) return '—'
  const value = actualValue(row)
  return value == null ? tt('gpu.notReported', '未上报') : leaseSize(value)
}

/** 租约预算使用率；未知返回 null。 */
function actualPercent(row: GpuLease): number | null {
  const value = actualValue(row)
  if (value == null || !row.requiredMb) return null
  return Math.round((value / row.requiredMb) * 1000) / 10
}

/** 设备占用率：整卡已用 / 总显存。 */
function devicePercent(row: GpuLease): number | null {
  if (row.deviceUsedMb == null || !row.deviceTotalMb) return null
  return Math.round((Number(row.deviceUsedMb) / Number(row.deviceTotalMb)) * 1000) / 10
}

/** 节点显示名：优先主机名，回退短 ID。 */
function nodeDisplay(row: GpuLease): string {
  return row.nodeHostname
    || usage.value?.devices.find((device) => device.nodeId === row.nodeId)?.hostname
    || shortNodeId(row.nodeId)
}

/** 节点短 ID；完整值放在 title。 */
function shortNodeId(nodeId?: string): string {
  if (!nodeId) return '—'
  return nodeId.length > 8 ? nodeId.slice(0, 8) : nodeId
}

/** 复制节点 ID。 */
async function copyNode(nodeId?: string): Promise<void> {
  if (!nodeId) return
  if (await copyText(nodeId)) toast.success(tt('common.copied', '已复制'))
  else toast.error(tt('common.copyFailed', '复制失败'))
}

/** 统一时长格式：短时长到秒，长时长到分钟（d h m）。 */
function durationText(seconds: number): string {
  const total = Math.max(0, Math.floor(seconds))
  if (total < 60) return `${total}s`
  const minutes = Math.floor(total / 60)
  if (minutes < 60) return `${minutes}m ${String(total % 60).padStart(2, '0')}s`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours}h ${String(minutes % 60).padStart(2, '0')}m`
  const days = Math.floor(hours / 24)
  return `${days}d ${String(hours % 24).padStart(2, '0')}h ${String(minutes % 60).padStart(2, '0')}m`
}

/** 心跳相对时间。 */
function heartbeatLabel(row: GpuLease): string {
  if (!row.heartbeatAt) return '—'
  const seconds = Math.max(0, Math.round((Date.now() - new Date(row.heartbeatAt).getTime()) / 1000))
  return `${durationText(seconds)} ${tt('gpu.ago', '前')}`
}

/** 终态不再判断心跳超时。 */
function endedState(row: GpuLease): boolean {
  return ['RELEASED', 'CANCELLED', 'EXPIRED'].includes(row.state)
}

/** 心跳是否超时（仅活跃租约，超过 2 分钟无心跳）。 */
function heartbeatStale(row: GpuLease): boolean {
  return !endedState(row) && !!row.heartbeatAt
    && Date.now() - new Date(row.heartbeatAt).getTime() > 120_000
}

/** 相对时间：用于异常/释放时间，不混用心跳时间。 */
function ageLabel(value?: string): string {
  if (!value) return ''
  const seconds = Math.max(0, Math.round((Date.now() - new Date(value).getTime()) / 1000))
  if (seconds < 60) return `${seconds}s ${tt('gpu.ago', '前')}`
  return `${Math.floor(seconds / 60)}m ${tt('gpu.ago', '前')}`
}

/** 状态副文案：把“需确认/释放中”的原因带到列表。 */
function stateDetail(row: GpuLease): string {
  if (endedState(row)) return ''
  if (row.state === 'ORPHANED') {
    const age = ageLabel(row.orphanedAt)
    return `${tt('gpu.releaseUnconfirmed', '释放未确认')}${age ? ` · ${age}` : ''}`
  }
  if (row.state === 'RELEASING') {
    const age = ageLabel(row.releaseRequestedAt)
    return `${tt('gpu.releaseChecking', '等待显存对账')}${age ? ` · ${age}` : ''}`
  }
  if (row.state === 'RESERVED' && row.leaseType === 'RESIDENCY') {
    return row.taskContext?.finishedAt
      ? tt('gpu.residentAfterTask', '任务结束 · 模型驻留')
      : tt('gpu.residentWaiting', '模型驻留，等待任务')
  }
  if (heartbeatStale(row)) return tt('gpu.heartbeatStale', '心跳超时')
  return ''
}

/** 已运行时长；排队不计入资源消耗。 */
function runSeconds(row: GpuLease): number {
  if (!row.createdAt || row.state === 'QUEUED') return 0
  const end = row.state === 'RELEASED' && row.lastVerifiedAt ? new Date(row.lastVerifiedAt).getTime() : Date.now()
  return Math.max(0, Math.round((end - new Date(row.createdAt).getTime()) / 1000))
}

/** 运行时长文案。 */
function runLabel(row: GpuLease): string {
  if (row.state === 'QUEUED') return tt('gpu.queued', '排队中')
  return durationText(runSeconds(row))
}

/** 租约预算代价：预算显存 × 租约已运行时长，单位 GiB·h。 */
function budgetCost(row: GpuLease): string {
  if (row.state === 'QUEUED') return tt('gpu.notOccupied', '未占用')
  const hours = runSeconds(row) / 3600
  return `${((Number(row.requiredMb || 0) / 1024) * hours).toFixed(2)} GiB·h`
}

/** 实际资源代价；未上报返回 null。 */
function actualCost(row: GpuLease): string | null {
  const value = actualValue(row)
  if (row.state === 'QUEUED' || value == null) return null
  const hours = runSeconds(row) / 3600
  return `${((value / 1024) * hours).toFixed(2)} GiB·h`
}

/** 任务运行秒数：优先任务开始时间，避免把驻留时长算成任务代价。 */
function taskSeconds(row: GpuLease): number {
  const startedAt = row.taskContext?.startedAt
  if (!startedAt) return 0
  return Math.max(0, Math.round((Date.now() - new Date(startedAt).getTime()) / 1000))
}

/** 任务预算占用（按任务时长）；预算始终可算，实际未知不伪造。 */
function taskBudgetCost(row: GpuLease): string | null {
  if (!row.taskContext) return null
  const hours = taskSeconds(row) / 3600
  return `${((Number(row.requiredMb || 0) / 1024) * hours).toFixed(2)} GiB·h`
}

/** 任务实际占用（按任务时长）；未上报返回 null。 */
function taskActualCost(row: GpuLease): string | null {
  const value = actualValue(row)
  if (value == null || !row.taskContext) return null
  const hours = taskSeconds(row) / 3600
  return `${((value / 1024) * hours).toFixed(2)} GiB·h`
}

/** 任务标题：优先任务上下文；驻留租约无任务时显示模型/驻留对象。 */
function taskTitle(row: GpuLease): string {
  if (row.taskContext?.title) return row.taskContext.title
  if (isBaseLease(row)) {
    return `${tt('gpu.baseReservation', '基础进程预留')}${row.workerId ? ` · ${row.workerId}` : ''}`
  }
  if (row.leaseType === 'RESIDENCY') {
    const digest = (row.taskId || '').split(':').pop() || ''
    return `${tt('gpu.residentModel', '驻留模型')}${digest ? ` · ${digest.slice(0, 12)}…` : ''}`
  }
  return row.taskId || '—'
}

/** 任务副标题：优先任务上下文；驻留租约明确说明当前无任务。 */
function taskSubtitle(row: GpuLease): string {
  if (row.taskContext?.subtitle) return row.taskContext.subtitle
  if (row.leaseType === 'RESIDENCY') return tt('gpu.residentNoTask', '无活跃任务，模型保持驻留')
  if (isBaseLease(row)) return tt('gpu.baseReservationHint', '基础准入预留，非任务实际占用')
  return [row.workerId, row.runtimeType].filter(Boolean).join(' · ') || '—'
}

/** 任务上下文新鲜度。 */
function taskFreshness(row: GpuLease): string {
  const task = row.taskContext
  if (!task) return ''
  if (task.finishedAt) return tt('gpu.taskFinished', '已完成')
  if (!task.updatedAt) return ''
  const seconds = Math.max(0, Math.round((Date.now() - new Date(task.updatedAt).getTime()) / 1000))
  if (seconds < 60) return `${seconds}s ${tt('gpu.ago', '前')}`
  return `${Math.floor(seconds / 60)}m ${tt('gpu.ago', '前')}`
}

/** 任务上下文是否超过 2 分钟未更新。 */
function taskStale(row: GpuLease): boolean {
  const updatedAt = row.taskContext?.updatedAt
  return !row.taskContext?.finishedAt && !!updatedAt
    && Date.now() - new Date(updatedAt).getTime() > 120_000
}

/** 未纳管原因。 */
function unmanagedReason(value: string): string {
  const labels: Record<string, string> = {
    NO_LEASE: '无租约', UNKNOWN_PID: '未知进程', NO_CONTAINER: '无容器信息',
    KNOWN_RESIDENT: '已知驻留'
  }
  return tt(`gpu.unmanagedReason.${value}`, labels[value] ?? value)
}

/** 未纳管状态。 */
function managedLabel(value?: string): string {
  return value === 'RESIDENT_UNLEASED' ? tt('gpu.knownResident', '已知驻留') : tt('gpu.unmanaged', '未纳管')
}

/** 未纳管诊断入口。 */
async function openUnmanagedDevice(row: GpuUnmanaged): Promise<void> {
  try {
    const device = await getGpuDevice(row.nodeId, row.deviceIndex)
    selectedDevice.value = { nodeId: row.nodeId, deviceIndex: row.deviceIndex, hostname: row.hostname, device }
    openDevicePanel()
  } catch (error) {
    toast.error((error as Error).message)
  }
}

function leaseSize(mb: number): string {
  return formatBytes(Number(mb || 0) * MIB)
}


interface BaseLeaseGroup {
  key: string
  nodeId: string
  nodeName: string
  deviceIndex: number
  budgetMb: number
  deviceUsedMb?: number
  deviceTotalMb?: number
  workers: GpuLease[]
}

/** 基础进程预留按节点+卡聚合，避免 4 个 worker 看起来像 4 个任务。 */
const baseGroups = computed<BaseLeaseGroup[]>(() => {
  const groups = new Map<string, BaseLeaseGroup>()
  for (const row of rows.value.filter(isBaseLease)) {
    const key = `${row.nodeId || ''}#${row.deviceIndex}`
    let group = groups.get(key)
    if (!group) {
      group = {
        key, nodeId: row.nodeId || '', nodeName: nodeDisplay(row),
        deviceIndex: row.deviceIndex, budgetMb: 0,
        deviceUsedMb: row.deviceUsedMb, deviceTotalMb: row.deviceTotalMb,
        workers: []
      }
      groups.set(key, group)
    }
    group.budgetMb += Number(row.requiredMb || 0)
    group.deviceUsedMb = group.deviceUsedMb ?? row.deviceUsedMb
    group.deviceTotalMb = group.deviceTotalMb ?? row.deviceTotalMb
    group.workers.push(row)
  }
  return [...groups.values()]
})

const STATE_RANK: Record<string, number> = {
  ORPHANED: 0, RELEASING: 1, RUNNING: 2, RESERVED: 3, QUEUED: 4, RELEASED: 5,
  CANCELLED: 6, EXPIRED: 6
}
const displayRows = computed(() => {
  const list = (attentionOnly.value
    ? rows.value.filter((row) => row.state === 'RELEASING' || row.state === 'ORPHANED')
    : rows.value).filter((row) => tab.value === 'history' || !isBaseLease(row))
  return [...list].sort((a, b) => {
    const rank = (STATE_RANK[a.state] ?? 9) - (STATE_RANK[b.state] ?? 9)
    if (rank !== 0) return rank
    return new Date(b.createdAt || 0).getTime() - new Date(a.createdAt || 0).getTime()
  })
})
const hasRows = computed(() => displayRows.value.length > 0)
const activeCount = computed(() => (observability.value?.leases.reserved ?? 0) + (observability.value?.leases.running ?? 0))
const queuedCount = computed(() => observability.value?.leases.queued ?? 0)
const attentionCount = computed(() => (observability.value?.leases.releasing ?? 0) + (observability.value?.leases.orphaned ?? 0))
const unmanagedCount = computed(() => usage.value?.unmanaged.length ?? 0)
const orphanRows = computed(() => rows.value.filter((row) => row.state === 'ORPHANED'))
const ackingAll = ref(false)

/** 批量将异常租约标记为已释放。 */
async function ackAllOrphans(): Promise<void> {
  if (!orphanRows.value.length || ackingAll.value) return
  const reason = window.prompt(tt('gpu.orphanAckReason', '请输入标记原因（例如：已确认进程释放）'))
  if (reason == null) return
  if (!reason.trim()) {
    toast.error(tt('gpu.orphanAckReasonRequired', '请填写确认原因'))
    return
  }
  if (!window.confirm(tt('gpu.batchAckConfirm', '确认将当前 {count} 个异常租约标记为已释放？只更新租约状态，不终止进程。', { count: orphanRows.value.length }))) return
  ackingAll.value = true
  try {
    const count = await ackGpuLeases(orphanRows.value.map((row) => row.id), reason.trim())
    toast.success(tt('gpu.batchAckSuccess', '已标记 {count} 个租约为已释放', { count }))
    await load(true, true)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    ackingAll.value = false
  }
}

/** 打开租约详情抽屉。 */
function openDetail(row: GpuLease): void {
  selectedLeaseId.value = row.id
  drawerVisible.value = true
  syncQuery()
}

function closeDetail(): void {
  drawerVisible.value = false
  syncQuery()
}

/** 详情操作后刷新当前列表。 */
async function onDetailChanged(): Promise<void> {
  await load(true, true)
}

function openLeaseFromQuery(): void {
  const id = typeof route.query.leaseId === 'string' ? route.query.leaseId : ''
  if (!id || drawerVisible.value) return
  selectedLeaseId.value = id
  drawerVisible.value = true
}

watch(() => route.query.leaseId, () => openLeaseFromQuery())
onMounted(() => openLeaseFromQuery())

/** 管理员取消排队租约；只取消未开始的准入。 */
async function cancelQueued(row: GpuLease): Promise<void> {
  if (!window.confirm(tt('gpu.cancelQueueConfirm', '确认取消租约 {id} 的排队？不会影响已运行任务。', { id: row.id }))) return
  try {
    await cancelGpuLease(row.id)
    toast.success(tt('gpu.cancelQueueSuccess', '已取消排队'))
    await load(false, true)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

/** 管理员将异常租约标记为已释放。 */
async function ackOrphan(row: GpuLease): Promise<void> {
  const reason = window.prompt(tt('gpu.orphanAckReason', '请输入标记原因（例如：已确认进程释放）'))
  if (reason == null) return
  if (!reason.trim()) {
    toast.error(tt('gpu.orphanAckReasonRequired', '请填写确认原因'))
    return
  }
  if (!window.confirm(tt('gpu.orphanAckConfirm', '确认将租约 {id} 标记为已释放？只更新租约状态，不终止进程。', { id: row.id }))) return
  try {
    await ackGpuLease(row.id, reason.trim())
    toast.success(tt('gpu.orphanAckSuccess', '租约已标记为已释放'))
    await load(false, true)
  } catch (error) {
    toast.error((error as Error).message)
  }
}
</script>

<template>
  <div>
    <PageHeader :title="tt('gpu.leases', 'GPU 租约与队列')"
      :subtitle="tt('gpu.leasesSubtitle', '查看预算、实际占用、任务状态与释放对账；异常租约可受控确认')">
      <template #actions>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <GpuSectionTabs />

    <div class="stat-row">
      <button class="stat-link" type="button" :aria-label="tt('gpu.leaseSummary.active', '活跃租约')" @click="goState('ACTIVE')">
        <StatCard :label="tt('gpu.leaseSummary.active', '活跃租约')" :value="activeCount"
          :sub="tt('gpu.leaseSummary.activeSub', '含基础预留；预算与设备实际分列')">
          <span class="stat-link__hint">{{ tt('gpu.view', '查看') }} →</span>
        </StatCard>
      </button>
      <button class="stat-link" type="button" :aria-label="tt('gpu.leaseSummary.queued', '排队中')" @click="goState('QUEUED')">
        <StatCard :label="tt('gpu.leaseSummary.queued', '排队中')" :value="queuedCount"
          :sub="tt('gpu.leaseSummary.queuedSub', '等待显存准入')">
          <span class="stat-link__hint">{{ tt('gpu.view', '查看') }} →</span>
        </StatCard>
      </button>
      <button class="stat-link" type="button" :aria-label="tt('gpu.leaseSummary.attention', '需处理')" @click="goAttention">
        <StatCard :label="tt('gpu.leaseSummary.attention', '需处理')" :value="attentionCount"
          :sub="tt('gpu.leaseSummary.attentionSub', '释放确认中 / 需确认')">
          <span class="stat-link__hint">{{ tt('gpu.view', '查看') }} →</span>
        </StatCard>
      </button>
      <button class="stat-link" type="button" :aria-label="tt('gpu.leaseSummary.unmanaged', '未纳管')" @click="goUnmanaged">
        <StatCard :label="tt('gpu.leaseSummary.unmanaged', '未纳管')" :value="unmanagedCount"
          :sub="tt('gpu.leaseSummary.unmanagedSub', '无租约/已知驻留，需核查')">
          <span class="stat-link__hint">{{ tt('gpu.view', '查看') }} →</span>
        </StatCard>
      </button>
    </div>

    <div class="view-tabs">
      <button class="view-tabs__item" :class="{ 'is-active': tab === 'leases' }" type="button" @click="goLeases">
        {{ tt('gpu.leasesTab', '租约与队列') }}
      </button>
      <button class="view-tabs__item" :class="{ 'is-active': tab === 'unmanaged' }" type="button" @click="goUnmanaged">
        {{ tt('gpu.unmanagedTab', '未纳管占用') }}
      </button>
      <button class="view-tabs__item" :class="{ 'is-active': tab === 'history' }" type="button" @click="goHistory">
        {{ tt('gpu.historyTab', '最近结束') }}
      </button>
    </div>

    <section v-if="isLeaseView && loadedResidentWorkers.length" class="resident-strip">
      <div class="resident-strip__head">
        <strong>{{ tt('gpu.residentTitle', '驻留中的模型') }}</strong>
        <span class="muted">{{ loadedResidentWorkers.length }} {{ tt('gpu.workers', '个 worker') }}</span>
      </div>
      <div v-for="worker in loadedResidentWorkers" :key="worker.nodeId" class="resident-strip__row">
        <span class="resident-strip__worker">{{ worker.nodeId }}</span>
        <span class="resident-strip__model">{{ worker.loadedModelId || '—' }}</span>
        <span class="muted">{{ worker.busy ? tt('gpu.residentBusy', '任务中') : tt('gpu.residentIdle', '空闲') }}</span>
        <span v-if="worker.loadedVramMb != null" class="muted">{{ leaseSize(worker.loadedVramMb) }}</span>
        <button class="link" type="button" @click="openResidentLeases(worker)">{{ tt('gpu.viewLease', '查看租约') }} →</button>
      </div>
    </section>

    <div v-if="attentionCount > 0" class="attention-banner">
      <span>{{ tt('gpu.leaseAttention', '有 {count} 个租约需要处理', { count: attentionCount }) }}</span>
      <button class="link" type="button" @click="attentionOnly ? goState('ACTIVE') : goAttention()">
        {{ attentionOnly ? tt('gpu.showAll', '查看全部') : tt('gpu.onlyAttention', '仅看需处理') }}
      </button>
    </div>

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('gpu.searchLease', '搜索任务、Worker、节点、容器')" @update:model-value="onSearch" />
      <FilterDropdown v-if="isLeaseView" v-model="state" :options="stateOptions" :label="tt('common.status', '状态')"
        @update:model-value="onFilter" />
      <button v-if="attentionOnly" class="btn" type="button" @click="goState('ACTIVE')">
        {{ tt('gpu.showAll', '查看全部') }}
      </button>
      <button v-if="isLeaseView && orphanRows.length" class="btn btn--danger" type="button" :disabled="ackingAll" @click="ackAllOrphans">
        {{ tt('gpu.batchAck', '批量标记已释放') }} ({{ orphanRows.length }})
      </button>
      <span class="muted search-count">
        {{ keyword.trim()
          ? tt('gpu.searchCount', '{count} 条匹配', { count: isLeaseView ? total : unmanagedRows.length })
          : tt('gpu.filterCount', '当前筛选 {count} 条', { count: isLeaseView ? total : unmanagedRows.length }) }}
      </span>
      <details v-if="isLeaseView" class="column-menu">
        <summary class="btn">{{ tt('gpu.columns', '列设置') }}</summary>
        <div class="column-menu__body">
          <label><input v-model="showDevice" type="checkbox" @change="persistColumns"> {{ tt('gpu.deviceUsage', '设备占用') }}</label>
          <label><input v-model="showCost" type="checkbox" @change="persistColumns"> {{ tt('gpu.resourceCost', '资源代价') }}</label>
          <label><input v-model="showHeartbeat" type="checkbox" @change="persistColumns"> {{ tt('gpu.runHeartbeat', '运行 / 心跳') }}</label>
        </div>
      </details>
    </div>

    <section v-if="isLeaseView && tab !== 'history' && baseGroups.length" class="base-reservations">
      <div class="base-reservations__head">
        <strong>{{ tt('gpu.baseReservations', '基础进程预留') }}</strong>
        <span class="muted">{{ tt('gpu.baseReservationsHint', '准入预算，不等同于任务实际占用') }}</span>
      </div>
      <details v-for="group in baseGroups" :key="group.key" class="base-reservation">
        <summary>
          <PhCaretRight class="base-reservation__chevron" :size="13" />
          <span class="base-reservation__title">{{ group.nodeName }} · GPU{{ group.deviceIndex }}</span>
          <span>{{ group.workers.length }} {{ tt('gpu.workers', '个 worker') }}</span>
          <span>{{ tt('gpu.budgetTotal', '预算合计') }} {{ leaseSize(group.budgetMb) }}</span>
          <span class="muted">{{ tt('gpu.deviceUsage', '设备实际') }} {{ group.deviceUsedMb == null ? tt('gpu.notReported', '未上报') : leaseSize(group.deviceUsedMb) }}</span>
          <span class="muted">{{ tt('gpu.actual', '实际') }} {{ tt('gpu.notApplicable', '不适用') }}</span>
        </summary>
        <div class="base-reservation__list">
          <button v-for="worker in group.workers" :key="worker.id" class="base-reservation__worker link" type="button" @click="openDetail(worker)">
            <span>{{ worker.workerId || '—' }}</span>
            <span class="muted">{{ leaseSize(worker.requiredMb) }}</span>
            <span class="muted">{{ leaseStateLabel(worker.state) }}</span>
            <span class="muted">{{ heartbeatLabel(worker) }}</span>
          </button>
        </div>
      </details>
    </section>

    <details v-if="isLeaseView" class="lease-legend">
      <summary>{{ tt('gpu.dataLegend', '数据口径') }}</summary>
      <div class="lease-legend__grid">
        <span><strong>{{ tt('gpu.leaseBudget', '显存预算') }}</strong>：{{ tt('gpu.legendBudget', '调度器为租约预留的准入额度') }}</span>
        <span><strong>{{ tt('gpu.actual', '实际占用') }}</strong>：{{ tt('gpu.legendActual', 'worker/任务上报的实际显存，未上报显示“未上报”') }}</span>
        <span><strong>{{ tt('gpu.deviceUsage', '设备占用') }}</strong>：{{ tt('gpu.legendDevice', '整卡实际已用，包含其他任务与系统开销') }}</span>
        <span><strong>GiB·h</strong>：{{ tt('gpu.legendCost', '显存 × 时长，仅用于资源观察，不是计费') }}</span>
      </div>
    </details>

    <ErrorState v-if="failed && !loading" :message="tt('gpu.loadFailed', '数据加载失败')" @retry="load(false, true)" />

    <DataTable v-else-if="isLeaseView" class="lease-table" :columns="columns" :rows="displayRows" :loading="loading" dense
      :empty-title="keyword.trim() ? tt('gpu.noMatchLeases', '没有匹配的租约') : tab === 'history' ? tt('gpu.noHistoryLeases', '暂无已结束租约') : baseGroups.length ? tt('gpu.noTaskLeases', '暂无任务租约') : tt('gpu.noLeases', '暂无 GPU 租约')"
      :empty-description="keyword.trim() ? tt('gpu.noMatchHint', '尝试清空搜索或切换状态') : tab === 'history' ? tt('gpu.noHistoryLeasesDesc', '已结束租约保留最近记录') : baseGroups.length ? tt('gpu.baseReservationsAbove', '基础进程预留见上方') : tt('gpu.noLeasesDesc', '运行时申请租约后可见')">
      <template #cell-state="{ value, row }">
        <div class="state-cell">
          <span class="lease-state" :class="`lease-state--${String(value).toLowerCase()}`"
            :title="leaseStateHint(String(value))">
            <component :is="leaseStateIcon(String(value))" :size="13" weight="fill" />
            {{ leaseStateLabel(String(value)) }}
          </span>
          <span v-if="stateDetail(row)" class="state-cell__detail">{{ stateDetail(row) }}</span>
        </div>
      </template>
      <template #cell-taskId="{ row }">
        <button class="task-link" type="button" :title="row.taskId" @click="openDetail(row)">
          {{ taskTitle(row) }}
        </button>
        <div class="muted task-subtitle">{{ taskSubtitle(row) }}</div>
        <span v-if="row.taskContext?.phase" class="task-phase" :class="{ 'is-stale': taskStale(row) }"
          :title="taskStale(row) ? tt('gpu.taskStale', '任务上下文超过 2 分钟未更新') : ''">
          {{ row.taskContext.phase }}<template v-if="row.taskContext.progress != null"> · {{ row.taskContext.progress }}%</template>
          <template v-if="taskFreshness(row)"> · {{ taskFreshness(row) }}</template>
        </span>
      </template>
      <template #cell-runtimeType="{ value }">{{ value || '—' }}</template>
      <template #cell-nodeId="{ row }">
        <div class="node-cell">
          <span class="node-cell__name">{{ nodeDisplay(row) }} <span class="muted">· GPU{{ row.deviceIndex }}</span></span>
          <span class="node-cell__id">
            <span class="mono">{{ row.nodeId || '—' }}</span>
            <button v-if="row.nodeId" class="icon-link" type="button" :title="tt('gpu.copyNodeId', '复制节点 ID')" @click="copyNode(row.nodeId)">
              <PhCopy :size="11" />
            </button>
          </span>
        </div>
      </template>
      <template #cell-requiredMb="{ value }">{{ leaseSize(Number(value)) }}</template>
      <template #cell-actualMb="{ row }">
        <div class="usage-cell">
          <span :class="{ 'text-warning': actualPercent(row) != null && actualPercent(row)! > 100 }">
            {{ actualLabel(row) }}<span v-if="actualPercent(row) != null" class="muted"> / {{ leaseSize(row.requiredMb) }}</span>
          </span>
          <span v-if="isBaseLease(row)" class="muted usage-source">{{ tt('gpu.notApplicable', '不适用') }}</span>
          <span v-else-if="actualValue(row) != null" class="muted usage-source">{{ actualSourceLabel(row) }}</span>
          <span v-if="actualPercent(row) != null" class="usage-bar" :title="`${tt('gpu.budgetUsage', '预算使用率')} ${actualPercent(row)}%`">
            <i :class="{ 'is-over': actualPercent(row)! > 100 }" :style="{ width: Math.min(actualPercent(row)!, 100) + '%' }" />
          </span>
          <span v-if="actualPercent(row) != null" class="muted">{{ actualPercent(row) }}%</span>
        </div>
      </template>
      <template #cell-deviceUsedMb="{ row }">
        <div v-if="row.deviceUsedMb != null" class="device-cell" :title="`${leaseSize(row.deviceUsedMb)} / ${leaseSize(row.deviceTotalMb ?? 0)}`">
          <span>{{ leaseSize(row.deviceUsedMb) }}<span v-if="row.deviceTotalMb" class="muted"> / {{ leaseSize(row.deviceTotalMb) }}</span></span>
          <span v-if="devicePercent(row) != null" class="muted">{{ devicePercent(row) }}%</span>
        </div>
        <span v-else class="muted">{{ tt('gpu.notReported', '未上报') }}</span>
      </template>
      <template #cell-heartbeatAt="{ row }">
        <div class="time-cell">
          <span><span class="time-cell__value">{{ runLabel(row) }}</span><span class="time-cell__label">{{ tt('gpu.running', '运行') }}</span></span>
          <span v-if="!endedState(row)" :class="{ 'is-stale': heartbeatStale(row) }" :title="formatDate(row.heartbeatAt)"><span class="time-cell__value">{{ heartbeatLabel(row) }}</span><span class="time-cell__label">{{ tt('gpu.heartbeat', '心跳') }}</span></span>
          <span v-else class="muted"><span class="time-cell__value">—</span><span class="time-cell__label">{{ tt('gpu.heartbeat', '心跳') }}</span></span>
        </div>
      </template>
      <template #cell-releasedAt="{ row }">
        <span :title="formatDate(row.releasedAt || row.orphanedAt || row.lastVerifiedAt)">
          {{ row.releasedAt || row.orphanedAt || row.lastVerifiedAt ? formatDate(row.releasedAt || row.orphanedAt || row.lastVerifiedAt) : '—' }}
        </span>
      </template>
      <template #cell-createdAt="{ row }">
        <div :title="tt('gpu.costHint', '预算/实际显存 × 已运行时长，仅用于资源观察')">
          <template v-if="row.taskContext">
            <span class="cost-cell__line">{{ tt('gpu.budgetCost', '预算') }} {{ taskBudgetCost(row) || tt('gpu.costUnknown', '未上报') }}</span>
            <span class="muted cost-cell__line">{{ tt('gpu.actualCost', '实际') }} {{ isBaseLease(row) ? actualCostLabel(row) : taskActualCost(row) || tt('gpu.costUnknown', '未上报') }}</span>
          </template>
          <template v-else>
            <span class="cost-cell__line">{{ tt('gpu.budgetCost', '预算') }} {{ budgetCost(row) }}</span>
            <span class="muted cost-cell__line">{{ tt('gpu.actualCost', '实际') }} {{ actualCostLabel(row) }}</span>
          </template>
        </div>
      </template>
      <template #cell-actions="{ row }">
        <div class="action-cell">
          <button v-if="row.state === 'QUEUED'" class="link link--warning" type="button" @click="cancelQueued(row)">
            <PhXCircle :size="12" /> {{ tt('gpu.cancelQueue', '取消排队') }}
          </button>
          <button v-if="row.state === 'ORPHANED'" class="link link--warning" type="button" @click="ackOrphan(row)">
            <PhCheckCircle :size="12" /> {{ tt('gpu.markReleased', '标记已释放') }}
          </button>
          <button class="link action-cell__detail" type="button" @click="openDetail(row)">
            <PhCaretRight :size="12" /> {{ tt('gpu.detailLabel', '详情') }}
          </button>
        </div>
      </template>
    </DataTable>

    <DataTable v-else :columns="unmanagedColumns" :rows="unmanagedRows" :loading="loading"
      :empty-title="keyword.trim() ? tt('gpu.noMatchUnmanaged', '没有匹配的未纳管占用') : tt('gpu.noUnmanaged', '暂无未纳管占用')"
      :empty-description="keyword.trim() ? tt('gpu.noMatchHint', '尝试清空搜索或切换标签') : tt('gpu.noUnmanagedDesc', '当前所有显存占用都能对应到租约或基线')">
      <template #cell-nodeId="{ row }">
        <div class="node-cell">
          <span class="node-cell__name">{{ row.hostname || shortNodeId(row.nodeId) }} <span class="muted">· GPU{{ row.deviceIndex }}</span></span>
          <span class="node-cell__id">
            <span class="mono">{{ row.nodeId || '—' }}</span>
            <button v-if="row.nodeId" class="icon-link" type="button" :title="tt('gpu.copyNodeId', '复制节点 ID')" @click="copyNode(row.nodeId)">
              <PhCopy :size="11" />
            </button>
          </span>
        </div>
      </template>
      <template #cell-containerName="{ row }">
        <span>{{ row.containerName || row.knownWorker || '—' }}</span>
        <div class="muted">{{ row.componentId || row.runtimeType || '—' }}</div>
      </template>
      <template #cell-taskId="{ row }">{{ row.taskId || '—' }}</template>
      <template #cell-pids="{ value }">{{ Array.isArray(value) && value.length ? value.join(', ') : '—' }}</template>
      <template #cell-vramUsedBytes="{ value }">{{ value == null ? '—' : formatBytes(Number(value)) }}</template>
      <template #cell-reason="{ value }">{{ unmanagedReason(String(value)) }}</template>
      <template #cell-managedStatus="{ value }">
        <span class="lease-state" :class="value === 'RESIDENT_UNLEASED' ? 'lease-state--releasing' : 'lease-state--orphaned'">
          {{ managedLabel(String(value)) }}
        </span>
      </template>
      <template #cell-actions="{ row }">
        <button class="link" type="button" @click="openUnmanagedDevice(row)">
          <PhDesktop :size="12" /> {{ tt('gpu.viewDevice', '查看设备') }}
        </button>
      </template>
    </DataTable>

    <PaginationBar v-if="isLeaseView && total > 0" :total="total" :page="page" :size="size"
      @update:page="onPage" @update:size="onSize" />

    <p v-if="hasRows && isLeaseView" class="footnote">
      {{ tt('gpu.leasesFootnote', '实际占用由 worker 上报；未上报时显示“未上报”，不按 0 处理。标记已释放只更新租约，不终止进程。') }}
    </p>

    <GpuLeaseDetailDrawer :visible="drawerVisible" :lease-id="selectedLeaseId"
      @close="closeDetail" @changed="onDetailChanged" />
    <GpuDeviceDialog :visible="deviceVisible" :node-id="selectedDevice?.nodeId || ''"
      :hostname="selectedDevice?.hostname" :device-index="selectedDevice?.deviceIndex || 0"
      :device="selectedDevice?.device" :minimized="deviceMinimized"
      @update:minimized="onDeviceMinimized" @restore="restoreDevicePanel"
      @close="closeDevicePanel" @allowance-saved="load(true, true)" />
  </div>
</template>

<style scoped>
.node-cell { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.node-cell__name { overflow: hidden; color: var(--text-primary); font-weight: var(--fw-medium); text-overflow: ellipsis; white-space: nowrap; }
.node-cell__id { display: flex; align-items: center; gap: 5px; color: var(--text-tertiary); font-size: var(--fs-caption); white-space: normal; word-break: break-all; }
.icon-link { display: inline-flex; padding: 0; border: 0; background: none; color: var(--text-tertiary); cursor: pointer; }
.icon-link:hover { color: var(--color-primary); }
.usage-cell { display: flex; flex-wrap: wrap; align-items: center; gap: 5px; }
.usage-source { font-size: var(--fs-caption); }
.device-cell { display: flex; flex-direction: column; align-items: flex-end; gap: 2px; font-variant-numeric: tabular-nums; }
.time-cell { display: flex; flex-direction: column; align-items: flex-end; gap: 2px; font-variant-numeric: tabular-nums; text-align: right; }
.time-cell .is-stale { color: var(--color-warning); }
.state-cell { display: flex; flex-direction: column; align-items: center; gap: 3px; }
.state-cell__detail { color: var(--text-tertiary); font-size: var(--fs-caption); }
.lease-table :deep(.data-table__table td.is-fixed) { background: var(--bg-surface); backdrop-filter: none; -webkit-backdrop-filter: none; }
.lease-table :deep(.data-table__table thead th.is-fixed) { background: var(--bg-header); }
.base-reservations { margin-bottom: var(--space-3); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); }
.base-reservations__head { display: flex; align-items: baseline; justify-content: space-between; gap: var(--space-2); margin-bottom: var(--space-2); }
.base-reservation { padding: var(--space-2) 0; border-top: 1px solid var(--border); font-size: var(--fs-small); }
.base-reservation summary { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 14px; list-style: none; cursor: pointer; }
.base-reservation summary::-webkit-details-marker { display: none; }
.base-reservation__chevron { flex: none; transition: transform 0.15s ease; }
.base-reservation[open] .base-reservation__chevron { transform: rotate(90deg); }
.base-reservation__title { color: var(--text-primary); font-weight: var(--fw-medium); }
.base-reservation__list { display: flex; flex-direction: column; gap: 2px; margin: 6px 0 0 18px; }
.base-reservation__worker { display: flex; align-items: center; gap: 12px; padding: 2px 0; text-align: start; }
.lease-legend { margin-bottom: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); font-size: var(--fs-caption); }
.lease-legend summary { padding: var(--space-2) var(--space-3); color: var(--text-secondary); cursor: pointer; }
.lease-legend__grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 6px 18px; padding: 0 var(--space-3) var(--space-3); color: var(--text-tertiary); }
.lease-legend__grid strong { color: var(--text-secondary); font-weight: var(--fw-medium); }
.time-cell__value { margin-right: 6px; color: var(--text-secondary); }
.time-cell__label { color: var(--text-tertiary); font-size: var(--fs-caption); }
.cost-cell__line { display: block; font-variant-numeric: tabular-nums; }
.action-cell { display: flex; align-items: center; justify-content: flex-end; gap: 10px; white-space: nowrap; }
.action-cell__detail { flex: none; }
.stat-row { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: var(--space-3); margin-bottom: var(--space-3); }
.stat-link { display: block; width: 100%; padding: 0; border: 0; background: none; text-align: start; cursor: pointer; border-radius: var(--radius-lg); }
.stat-link:hover :deep(.stat-card), .stat-link:focus-visible :deep(.stat-card) { border-color: var(--color-primary); box-shadow: var(--shadow-md); }
.stat-link__hint { color: var(--color-primary); font-size: var(--fs-caption); }
.view-tabs { display: flex; gap: var(--space-1); margin-bottom: var(--space-3); border-bottom: 1px solid var(--border); }
.view-tabs__item { padding: var(--space-2) var(--space-3); border: 0; border-bottom: 2px solid transparent; background: none; color: var(--text-secondary); cursor: pointer; }
.resident-strip { margin-bottom: var(--space-3); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); }
.resident-strip__head { display: flex; align-items: baseline; justify-content: space-between; gap: var(--space-2); margin-bottom: var(--space-2); }
.resident-strip__row { display: flex; align-items: center; flex-wrap: wrap; gap: 8px 16px; padding: var(--space-2) 0; border-top: 1px solid var(--border); font-size: var(--fs-small); }
.resident-strip__worker { color: var(--text-primary); font-weight: var(--fw-medium); }
.resident-strip__model { min-width: 0; overflow: hidden; color: var(--text-secondary); text-overflow: ellipsis; white-space: nowrap; }
.resident-strip__row .link { margin-left: auto; }
.view-tabs__item.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); }
.count { margin-left: 4px; color: var(--text-tertiary); font-size: var(--fs-caption); }
.usage-cell { display: flex; align-items: center; gap: 6px; }
.usage-bar { display: inline-block; width: 44px; height: 5px; overflow: hidden; border-radius: 999px; background: var(--bg-subtle); }
.usage-bar i { display: block; height: 100%; background: var(--color-primary); }
.usage-bar i.is-over, .text-warning { color: var(--color-warning); }
.usage-bar i.is-over { background: var(--color-warning); }
.attention-banner { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); margin-bottom: var(--space-3); padding: var(--space-2) var(--space-3); border: 1px solid var(--color-warning); border-radius: var(--radius-md); background: color-mix(in srgb, var(--color-warning) 8%, var(--bg-surface)); color: var(--color-warning); }
.toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); margin-bottom: var(--space-3); }
.task-link { border: 0; background: none; padding: 0; color: var(--color-primary); cursor: pointer; text-align: start; font: inherit; }
.task-subtitle { max-width: 280px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: var(--fs-caption); }
.task-phase { display: inline-block; margin-top: 3px; padding: 0 6px; border-radius: 999px; background: var(--bg-subtle); color: var(--text-tertiary); font-size: 11px; }
.task-phase.is-stale { color: var(--color-warning); background: color-mix(in srgb, var(--color-warning) 10%, var(--bg-surface)); }
.search-count { margin-left: auto; font-size: var(--fs-caption); }
.column-menu { position: relative; }
.column-menu > summary { list-style: none; cursor: pointer; }
.column-menu > summary::-webkit-details-marker { display: none; }
.column-menu__body { position: absolute; right: 0; top: calc(100% + 6px); z-index: 20; display: grid; gap: 8px; min-width: 150px; padding: 10px 12px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); box-shadow: var(--shadow-md); font-size: var(--fs-small); }
.column-menu__body label { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
.mono { font-family: var(--font-mono, monospace); }
.lease-state { display: inline-flex; align-items: center; gap: 4px; padding: 1px 8px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-caption); }
.lease-state--queued { color: var(--text-secondary); }
.lease-state--reserved, .lease-state--running { color: var(--color-primary); border-color: var(--color-primary); }
.lease-state--releasing { color: var(--color-warning); border-color: var(--color-warning); }
.lease-state--orphaned { color: var(--color-danger); border-color: var(--color-danger); }
.lease-state--released { color: var(--text-tertiary); }
.link { display: inline-flex; align-items: center; gap: 3px; background: none; border: 0; cursor: pointer; color: var(--color-primary); }
.link--danger { color: var(--color-danger); }
.link--warning { color: var(--color-warning); }
.muted { color: var(--text-secondary); }
.footnote { margin-top: var(--space-2); color: var(--text-tertiary); font-size: var(--fs-caption); }

@media (max-width: 900px) {
  .stat-row { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .toolbar { align-items: stretch; }
  .toolbar :deep(.search-input) { width: 100%; }
  .stat-link__hint { display: none; }
  .view-tabs { overflow-x: auto; }
}
</style>
