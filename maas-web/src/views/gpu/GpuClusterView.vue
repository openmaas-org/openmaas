<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU 资源：集群概览 / 在线节点卡网格 / 离线折叠 / 过滤排序 / 策略与告警。 */
import { computed, onMounted, onUnmounted, ref } from 'vue'
import type { Component } from 'vue'
import { useRouter } from 'vue-router'
import { PageHeader, ErrorState, EmptyState, SkeletonBlock, StatCard, StatusTag, InfoHint, RefreshControl, SearchInput } from '@/components/common'
import { PhGear, PhBell, PhArrowsClockwise, PhBarbell, PhCopy, PhCube, PhGraphicsCard, PhImage, PhMicrophone, PhRocket, PhTranslate, PhWarning, PhWrench, PhCaretDown } from '@phosphor-icons/vue'
import { getGpuMetricSummaries, getGpuNodes, getGpuPolicy, getGpuUsage, getGpuObservability, listGpuAllocations, listGpuAlertEvents, listGpuLeases, type GpuMetricSummary, type GpuObservability, type GpuNode, type GpuDevice, type GpuLease, type GpuUsage } from '@/api/gpu'
import { listImageGenWorkers, unloadImageGenWorker, type ImageGenWorkerView } from '@/api/imagegen'
import GpuPolicyDialog from '@/components/gpu/GpuPolicyDialog.vue'
import GpuDeviceDialog from './GpuDeviceDialog.vue'
import GpuAlertDialog from './GpuAlertDialog.vue'
import GpuBreakGlassDialog from '@/components/gpu/GpuBreakGlassDialog.vue'
import GpuSectionTabs from './GpuSectionTabs.vue'
import GpuSparkline from './GpuSparkline.vue'
import { useLocale } from '@/composables/useLocale'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { useToast } from '@/composables/useToast'
import { useMinimizablePanel } from '@/composables/useMinimizablePanel'
import { useAssistantContext } from '@/composables/useAssistantContext'
import { pageFacts } from '@/components/assistant/contextSchema'
import { tt } from '@/utils/i18nText'

const router = useRouter()
const { formatBytes, formatDate } = useLocale()
const toast = useToast()
/** 在线判定：最近心跳阈值。 */
const ONLINE_TTL_MS = 5 * 60 * 1000
const MIB = 1024 * 1024

const nodes = ref<GpuNode[]>([])
const coldDeviceKeys = ref<Set<string>>(new Set())
const loading = ref(true)
const failed = ref(false)
const policyVisible = ref(false)
const policyEnabled = ref(false)
const policySeconds = ref(0)
const {
  visible: alertVisible, minimized: alertMinimized, open: openAlerts,
  close: closeAlerts, onMinimized: onAlertMinimized, restore: restoreAlert
} = useMinimizablePanel()
const breakGlassVisible = ref(false)
const alertFiring = ref(0)
const imagegenWorkers = ref<ImageGenWorkerView[]>([])
const releasingImageGen = ref(false)
const usage = ref<GpuUsage | null>(null)
const observability = ref<GpuObservability | null>(null)
const leases = ref<GpuLease[]>([])
const metricSummaries = ref<Record<string, GpuMetricSummary>>({})
/** 空闲倒计时时钟；租约/worker 刷新时仍能持续走秒。 */
const nowMs = ref(Date.now())
let residentClock: number | undefined
const loadedImagegenWorkers = computed(() => imagegenWorkers.value.filter((worker) => worker.loaded))
const releasableImagegenWorkers = computed(() => loadedImagegenWorkers.value.filter((worker) => !worker.busy))
/** 已加载 worker + 对应驻留租约（busy 优先，随后按回收紧迫度排序）。 */
const residentRows = computed(() => loadedImagegenWorkers.value.map((worker) => {
  const candidates = leases.value.filter((item) => item.workerId === worker.nodeId
    && item.leaseType === 'RESIDENCY'
    && ['RESERVED', 'RUNNING', 'RELEASING'].includes(item.state))
  const expectedTaskId = worker.loadedBaseDigest
    ? `imagegen:${worker.nodeId}:${worker.loadedBaseDigest}`
    : null
  const lease = candidates.find((item) => item.taskId === expectedTaskId)
    ?? candidates.find((item) => item.state === 'RUNNING')
    ?? candidates.find((item) => item.state === 'RESERVED')
    ?? candidates.find((item) => item.state === 'RELEASING')
  const idleFrom = worker.lastUsedAt || worker.loadedAt
  const idleDeadline = idleFrom && worker.idleTtlSeconds
    ? new Date(idleFrom).getTime() + worker.idleTtlSeconds * 1000
    : null
  const remainingSeconds = idleDeadline == null
    ? null
    : Math.max(0, Math.ceil((idleDeadline - nowMs.value) / 1000))
  return {
    worker,
    lease,
    leaseStale: !!lease && expectedTaskId != null && lease.taskId !== expectedTaskId,
    remainingSeconds,
    overdue: !worker.busy && remainingSeconds === 0
  }
}).sort((a, b) => {
  if (a.worker.busy !== b.worker.busy) return a.worker.busy ? -1 : 1
  const left = a.remainingSeconds ?? Number.POSITIVE_INFINITY
  const right = b.remainingSeconds ?? Number.POSITIVE_INFINITY
  if (left !== right) return left - right
  return a.worker.nodeId.localeCompare(b.worker.nodeId)
}))

/** digest 短展示，完整值放 title。 */
function digestShort(value?: string): string {
  if (!value) return '—'
  return value.length > 18 ? `${value.slice(0, 10)}…${value.slice(-6)}` : value
}

/** 空闲回收 TTL 展示。 */
function ttlText(seconds?: number): string {
  if (!seconds || seconds <= 0) return '—'
  return seconds >= 60 ? `${Math.round(seconds / 60)} min` : `${seconds} s`
}

/** 空闲倒计时展示。 */
function countdownText(seconds: number | null): string {
  if (seconds == null) return '—'
  const minutes = Math.floor(seconds / 60)
  const remain = String(seconds % 60).padStart(2, '0')
  return minutes > 0 ? `${minutes}m ${remain}s` : `${seconds}s`
}

const keyword = ref('')
const statusFilter = ref<'all' | 'online' | 'offline'>('all')
const vendorFilter = ref('')
const sortKey = ref<'none' | 'util' | 'mem' | 'temp'>('util')
const trendRange = ref<5 | 15 | 30 | 60>(15)
const trendInterval = computed(() => trendRange.value === 5 ? 1 : trendRange.value === 15 ? 5 : trendRange.value === 30 ? 10 : 15)

const {
  visible: deviceVisible, minimized: deviceMinimized, open: openDevicePanel,
  close: closeDevicePanel, onMinimized: onDeviceMinimized, restore: restoreDevicePanel
} = useMinimizablePanel()
const selected = ref<{ nodeId: string; hostname?: string; deviceIndex: number; device?: GpuDevice } | null>(null)
const deviceTab = ref<'realtime' | 'trend' | 'process'>('realtime')

/** 节点是否在线（任一卡最近心跳在阈值内）。 */
function nodeOnline(n: GpuNode): boolean {
  return (n.gpus || []).some((d) => d.lastSeenAt != null && Date.now() - new Date(d.lastSeenAt).getTime() < ONLINE_TTL_MS)
}

/** 最近一次刷新是否静默（用于错误提示）。 */
let lastSilent = false

/** GPU 集群视图统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const clusterList = useResourceList<GpuNode>({
  namespace: 'gpuCluster:v1',
  keyParts: () => `cluster:${trendRange.value}`,
  fetch: async () => {
    const [ns, released, policy, firing, workers, usageView, leaseRows, obs, summaries] = await Promise.all([
      getGpuNodes(),
      listGpuAllocations({ page: 1, size: 200, status: 'released' }).catch(() => null),
      getGpuPolicy('global').catch(() => null),
      listGpuAlertEvents({ page: 1, size: 1, status: 'firing' }).catch(() => null),
      listImageGenWorkers().catch(() => null),
      getGpuUsage().catch(() => null),
      listGpuLeases({ state: 'ACTIVE', limit: 500 }).catch(() => []),
      getGpuObservability().catch(() => null),
      getGpuMetricSummaries(trendRange.value, 16).catch(() => [])
    ])
    const keys = new Set<string>()
    for (const a of released?.items ?? []) {
      if (a.reason === 'idle_ttl' && a.nodeId != null && a.deviceIndexes?.length) {
        keys.add(`${a.nodeId}:${a.deviceIndexes[0]}`)
      }
    }
    coldDeviceKeys.value = keys
    policyEnabled.value = !!policy && (policy.idleTtlSeconds ?? 0) > 0
    policySeconds.value = policy?.idleTtlSeconds ?? 0
    alertFiring.value = firing?.total ?? 0
    imagegenWorkers.value = workers ?? []
    usage.value = usageView
    observability.value = obs
    leases.value = leaseRows
    metricSummaries.value = Object.fromEntries((summaries ?? []).map((item) => [
      deviceKey(item.nodeId, item.deviceIndex), item
    ]))
    failed.value = false
    return { items: ns, total: ns.length }
  },
  apply: (items) => {
    nodes.value = items
  },
  hasRows: () => nodes.value.length > 0,
  setLoading: (value) => {
    loading.value = value
  },
  onError: () => {
    if (!lastSilent) failed.value = true
  }
})

/** 拉取数据（silent=后台静默；manual=手动刷新显示加载态）。 */
async function load(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await clusterList.refresh(silent, manual)
}

const auto = useAutoRefresh({ key: 'gpuCluster', fetch: (silent, manual) => load(silent, manual), defaultInterval: 10 })

/** 切换卡片短趋势时间窗口。 */
function onTrendRange(): void {
  void load(false, true)
}
onMounted(() => {
  if (nodes.value.length === 0) loading.value = true
  residentClock = window.setInterval(() => { nowMs.value = Date.now() }, 1000)
})
onUnmounted(() => {
  if (residentClock != null) window.clearInterval(residentClock)
})

/** 释放结果：释放前后实际显存与驻留显存对比。 */
interface ReleaseSummary {
  workers: string
  beforeActualBytes?: number
  afterActualBytes?: number
  residentBeforeMb: number
  residentAfterMb: number
  confirmed: boolean
}
const releaseSummary = ref<ReleaseSummary | null>(null)

/** 等待 worker 完成卸载，供释放前后显存对比使用。 */
async function waitForUnload(targets: ImageGenWorkerView[]): Promise<boolean> {
  const deadline = Date.now() + 30000
  while (Date.now() < deadline) {
    await new Promise((resolve) => window.setTimeout(resolve, 1500))
    const current = await listImageGenWorkers().catch(() => null)
    if (current) imagegenWorkers.value = current
    if (current && targets.every((target) => !current.find((item) => item.nodeId === target.nodeId)?.loaded)) {
      return true
    }
  }
  return false
}

/** 释放所有已加载图像生成 worker 的常驻模型显存。 */
async function releaseImagegenVram(targets: ImageGenWorkerView[] = releasableImagegenWorkers.value): Promise<void> {
  if (!targets.length) return
  const names = targets.map((worker) => worker.nodeId).join(', ')
  if (!window.confirm(tt('imagegen.releaseVramConfirm',
    '将卸载 {names} 上的图像模型并释放显存，确定继续？', { names }))) return
  releasingImageGen.value = true
  releaseSummary.value = null
  const beforeUsage = await getGpuUsage().catch(() => null)
  const residentBeforeMb = targets.reduce((sum, worker) => sum + (worker.loadedVramMb ?? 0), 0)
  try {
    for (const worker of targets) {
      await unloadImageGenWorker(worker.nodeId)
    }
    const confirmed = await waitForUnload(targets)
    await new Promise((resolve) => window.setTimeout(resolve, 1000))
    const afterUsage = await getGpuUsage().catch(() => null)
    const current = imagegenWorkers.value
    const residentAfterMb = targets.reduce((sum, worker) =>
      sum + (current.find((item) => item.nodeId === worker.nodeId)?.loadedVramMb ?? 0), 0)
    releaseSummary.value = {
      workers: names,
      beforeActualBytes: beforeUsage?.actualUsedBytes,
      afterActualBytes: afterUsage?.actualUsedBytes,
      residentBeforeMb,
      residentAfterMb,
      confirmed
    }
    toast.success(confirmed
      ? tt('imagegen.releaseVramSuccess', '已下发释放显存指令')
      : tt('imagegen.releaseVramPending', '已下发释放指令，卸载尚未确认'))
    await load(true, true)
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    releasingImageGen.value = false
  }
}

/** 过滤 + 排序后的节点视图。 */
const view = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  let list = nodes.value.filter((n) => {
    if (kw && !(`${n.hostname || ''} ${n.nodeId}`.toLowerCase().includes(kw))) return false
    if (vendorFilter.value && !(n.gpus || []).some((d) => (d.vendor || '').toLowerCase() === vendorFilter.value)) return false
    const online = nodeOnline(n)
    if (statusFilter.value === 'online' && !online) return false
    if (statusFilter.value === 'offline' && online) return false
    return true
  })
  const metric = (d: GpuDevice): number => sortKey.value === 'mem'
    ? (d.vramTotalBytes ? (d.vramUsedBytes / d.vramTotalBytes) : 0)
    : sortKey.value === 'temp' ? (d.tempC ?? 0) : (d.utilPercent ?? 0)
  list = list.map((n) => ({ ...n, gpus: [...(n.gpus || [])].sort((a, b) => metric(b) - metric(a)) }))
  const online = list.filter(nodeOnline)
  const offline = list.filter((n) => !nodeOnline(n))
  const nodeMetric = (n: GpuNode): number => Math.max(0, ...(n.gpus || []).map(metric))
  online.sort((a, b) => nodeMetric(b) - nodeMetric(a))
  return { online, offline }
})

/** 顶部统计（仅在线节点）。 */
const totals = computed(() => {
  const onlineNodes = nodes.value.filter(nodeOnline)
  const devices = onlineNodes.flatMap((n) => n.gpus || [])
  const sum = (fn: (d: GpuDevice) => number): number => devices.reduce((s, d) => s + fn(d), 0)
  const total = sum((d) => Number(d.vramTotalBytes) || 0)
  const used = sum((d) => Number(d.vramUsedBytes) || 0)
  const util = devices.length
    ? Math.round(devices.reduce((s, d) => s + (Number(d.utilPercent) || 0), 0) / devices.length)
    : 0
  return {
    nodesOnline: onlineNodes.length,
    nodesTotal: nodes.value.length,
    devicesOnline: devices.length,
    devicesTotal: nodes.value.flatMap((n) => n.gpus || []).length,
    total,
    used,
    util
  }
})

/** 活跃租约按卡分组。 */
const leasesByDevice = computed(() => {
  const map = new Map<string, GpuLease[]>()
  for (const lease of leases.value) {
    if (!lease.nodeId) continue
    const key = deviceKey(lease.nodeId, lease.deviceIndex)
    const list = map.get(key) ?? []
    list.push(lease)
    map.set(key, list)
  }
  return map
})

/** 单卡租约/未纳管统计。 */
const usageByDevice = computed(() => {
  const map = new Map<string, GpuUsage['devices'][number]>()
  for (const item of usage.value?.devices ?? []) {
    map.set(deviceKey(item.nodeId, item.deviceIndex), item)
  }
  return map
})

const queuedLeases = computed(() => leases.value.filter((lease) => lease.state === 'QUEUED'))
const anomalyLeases = computed(() => leases.value.filter((lease) => lease.state === 'RELEASING'
  || lease.state === 'ORPHANED'))
const obsLeases = computed(() => observability.value?.leases)
const obsCache = computed(() => observability.value?.cache)
const leaseBreakdown = computed(() => {
  const l = obsLeases.value
  if (!l) return tt('gpu.observability.noData', '暂无快照')
  return tt('gpu.observability.leaseBreakdown',
    '排队 {queued} · 已分配 {reserved} · 运行 {running} · 释放确认中 {releasing} · 需确认 {orphaned}',
    { queued: l.queued, reserved: l.reserved, running: l.running,
      releasing: l.releasing, orphaned: l.orphaned })
})
const cacheBreakdown = computed(() => {
  const c = obsCache.value
  if (!c || c.hits + c.misses === 0) return tt('gpu.observability.cacheNoData', '暂无缓存数据')
  return tt('gpu.observability.cacheBreakdown',
    '命中 {hits} · 未命中 {misses} · 文件淘汰 {evictions}',
    { hits: c.hits, misses: c.misses, evictions: c.evictions })
})
/** 模型文件缓存命中率；无 hit/miss 样本时返回 null，避免显示误导性的 0%。 */
const cacheHitRate = computed<number | null>(() => {
  const c = obsCache.value
  if (!c || c.hits + c.misses === 0) return null
  return Math.round(c.hitRate * 1000) / 10
})
const cacheRateText = computed(() => cacheHitRate.value == null ? '—' : `${cacheHitRate.value}%`)
const actualUsedBytes = computed(() => usage.value?.actualUsedBytes ?? totals.value.used)
const unmanagedBytes = computed(() => usage.value?.unmanagedBytes ?? 0)
const overallUsagePercent = computed(() => totals.value.total > 0
  ? Math.round((actualUsedBytes.value / totals.value.total) * 1000) / 10 : 0)
const attentionLeaseCount = computed(() => anomalyLeases.value.length)
const attentionCount = computed(() => attentionLeaseCount.value
  + (unmanagedBytes.value > 0 ? 1 : 0) + alertFiring.value)
const leaseSummary = computed(() => tt('gpu.leaseSummaryLine',
  '排队 {queued} · 释放确认中 {releasing} · 需确认 {orphaned}', {
    queued: queuedLeases.value.length,
    releasing: leases.value.filter((lease) => lease.state === 'RELEASING').length,
    orphaned: leases.value.filter((lease) => lease.state === 'ORPHANED').length
  }))
const attentionSummary = computed(() => {
  const parts: string[] = []
  if (attentionLeaseCount.value) parts.push(tt('gpu.attention.leases', '{count} 个异常租约', { count: attentionLeaseCount.value }))
  if (unmanagedBytes.value > 0) parts.push(tt('gpu.attention.unmanaged', '未纳管 {size}', { size: formatBytes(unmanagedBytes.value) }))
  if (alertFiring.value) parts.push(tt('gpu.attention.alerts', '{count} 个告警', { count: alertFiring.value }))
  return parts.join(' · ')
})

/** 治理观测折叠态状态与摘要。 */
const governanceStatus = computed(() => attentionCount.value > 0 ? 'attention' : 'ok')
const governanceStatusLabel = computed(() => governanceStatus.value === 'attention'
  ? tt('gpu.governanceAttention', '需关注') : tt('gpu.governanceOk', '正常'))
const governanceSummary = computed(() => attentionCount.value > 0
  ? attentionSummary.value
  : tt('gpu.governanceStable', '租约 {leases} · 模型缓存 {rate} · 卸载 {unloads}', {
      leases: obsLeases.value?.total ?? 0,
      rate: cacheRateText.value,
      unloads: (observability.value?.idleUnloads ?? 0) + (observability.value?.guardUnloads ?? 0)
    }))

function deviceKey(nodeId: string, deviceIndex: number): string {
  return `${nodeId}#${deviceIndex}`
}

function leasesForDevice(nodeId: string, deviceIndex: number): GpuLease[] {
  return leasesByDevice.value.get(deviceKey(nodeId, deviceIndex)) ?? []
}

function usageForDevice(nodeId: string, deviceIndex: number): GpuUsage['devices'][number] | undefined {
  return usageByDevice.value.get(deviceKey(nodeId, deviceIndex))
}

function deviceUnmanagedBytes(nodeId: string, deviceIndex: number): number {
  return usageForDevice(nodeId, deviceIndex)?.unmanagedBytes ?? 0
}

const ACTIVE_LEASE_STATES = new Set(['RESERVED', 'RUNNING', 'RELEASING'])

/** 按状态汇总租约预算。 */
function leaseMb(leasesFor: GpuLease[], states: Set<string>): number {
  return leasesFor
    .filter((lease) => states.has(lease.state))
    .reduce((sum, lease) => sum + Number(lease.requiredMb || 0), 0)
}

/** 设备分配摘要：ORPHANED 不计入已分配。 */
function allocationSummary(nodeId: string, d: GpuDevice): {
  activeMb: number
  orphanMb: number
  activeCount: number
  orphanCount: number
  overcommitted: boolean
  unmanagedBytes: number
} {
  const deviceLeases = leasesForDevice(nodeId, d.deviceIndex)
  const activeLeases = deviceLeases.filter((lease) => ACTIVE_LEASE_STATES.has(lease.state))
  const orphanLeases = deviceLeases.filter((lease) => lease.state === 'ORPHANED')
  const activeMb = leaseMb(deviceLeases, ACTIVE_LEASE_STATES)
  return {
    activeMb,
    orphanMb: leaseMb(deviceLeases, new Set(['ORPHANED'])),
    activeCount: activeLeases.length,
    orphanCount: orphanLeases.length,
    overcommitted: activeMb > Number(d.vramTotalBytes || 0) / MIB,
    unmanagedBytes: deviceUnmanagedBytes(nodeId, d.deviceIndex)
  }
}

function leaseSize(mb: number): string {
  return formatBytes(Number(mb || 0) * MIB)
}

/** 任务显存占设备总显存比例。 */
function memoryPercent(mb: number | null | undefined, d: GpuDevice): number | null {
  const totalMb = Number(d.vramTotalBytes || 0) / MIB
  if (mb == null || totalMb <= 0) return null
  return Math.round((Number(mb) / totalMb) * 1000) / 10
}

function leaseStateLabel(state: string): string {
  const labels: Record<string, string> = {
    QUEUED: '排队中', RESERVED: '已分配', RUNNING: '运行中',
    RELEASING: '释放确认中', ORPHANED: '需确认', RELEASED: '已结束'
  }
  return tt(`gpu.leaseState.${state}`, labels[state] ?? state)
}

/** 趋势摘要：区分无数据、平稳和真实波动。 */
function trendLabel(values: (number | null)[], unit = '%'): string {
  const clean = values.filter((value): value is number => value != null && Number.isFinite(value))
  if (!clean.length) return tt('gpu.noTrend', '无数据')
  const min = Math.min(...clean)
  const max = Math.max(...clean)
  if (max - min < 0.5) return tt('gpu.stableTrend', '平稳')
  return `${tt('gpu.variesTrend', '波动')} ${min.toFixed(1)}–${max.toFixed(1)}${unit}`
}

/** 卡片短窗趋势。 */
function metricSummaryFor(nodeId: string, deviceIndex: number): GpuMetricSummary | undefined {
  return metricSummaries.value[deviceKey(nodeId, deviceIndex)]
}

/** 卡片任务摘要：租约优先，容器兜底；最多展示三项。 */
type TaskKind = 'imagegen' | 'inference' | 'training' | 'compress' | 'speech' | 'translation' | 'unknown'

interface CardTask {
  key: string
  leaseId?: string
  taskId?: string
  kind: TaskKind
  title: string
  meta: string
  state: string
  progress?: number
  vram: string
  memoryPercent: number | null
  pid: string
  details: string[]
}

/** 任务类型映射：图标/色条/人话标签。 */
function taskKindMeta(kind: TaskKind): { label: string; icon: Component } {
  return {
    imagegen: { label: tt('gpu.kind.imagegen', '图像生成'), icon: PhImage },
    inference: { label: tt('gpu.kind.inference', '模型推理'), icon: PhRocket },
    training: { label: tt('gpu.kind.training', '模型训练'), icon: PhBarbell },
    compress: { label: tt('gpu.kind.compress', '模型压缩'), icon: PhWrench },
    speech: { label: tt('gpu.kind.speech', '语音任务'), icon: PhMicrophone },
    translation: { label: tt('gpu.kind.translation', '翻译任务'), icon: PhTranslate },
    unknown: { label: tt('gpu.kind.unknown', '运行任务'), icon: PhCube }
  }[kind]
}

/** 从运行时/组件名推断任务类型。 */
function taskKindOf(...values: Array<string | undefined>): TaskKind {
  const text = values.filter(Boolean).join(' ').toLowerCase()
  if (text.includes('imagegen') || text.includes('image-gen')) return 'imagegen'
  if (text.includes('compress')) return 'compress'
  if (text.includes('train')) return 'training'
  if (text.includes('translation')) return 'translation'
  if (text.includes('speech') || text.includes('asr') || text.includes('tts')) return 'speech'
  if (text.includes('inference') || text.includes('vllm') || text.includes('ollama')
      || text.includes('model-server')) return 'inference'
  return 'unknown'
}

function normalizeTaskKind(value: string | undefined, ...values: Array<string | undefined>): TaskKind {
  if (value === 'imagegen' || value === 'inference' || value === 'training'
      || value === 'compress' || value === 'speech' || value === 'translation') {
    return value
  }
  return taskKindOf(...values)
}

function tasksForDevice(nodeId: string, d: GpuDevice): CardTask[] {
  const rows: CardTask[] = []
  const seen = new Set<string>()
  const push = (task: CardTask): void => {
    if (!seen.has(task.key)) {
      seen.add(task.key)
      rows.push(task)
    }
  }
  for (const lease of leasesForDevice(nodeId, d.deviceIndex)) {
    if (lease.leaseType === 'WORKER_BASE') continue
    const context = lease.taskContext
    if (context?.finishedAt) continue
    const vramMb = context?.actualVramMb ?? lease.actualMb
    const vram = vramMb == null ? tt('gpu.notReported', '未上报') : leaseSize(vramMb)
    const memPercent = memoryPercent(vramMb, d)
    const pid = lease.ownerPid == null ? '' : `${lease.ownerPid} PID`
    const kind = normalizeTaskKind(context?.kind, lease.runtimeType, lease.workerId);
    push({
      key: context?.refUrl || lease.taskId || lease.id,
      leaseId: lease.id,
      taskId: lease.taskId,
      kind,
      title: context?.title || taskKindMeta(kind).label,
      meta: [lease.workerId, lease.runtimeType].filter(Boolean).join(' · '),
      state: context?.phase || leaseStateLabel(lease.state),
      progress: context?.progress,
      vram,
      memoryPercent: memPercent,
      pid,
      details: [
        `${tt('gpu.taskId', '任务 ID')}: ${lease.taskId || '—'}`,
        `Worker: ${lease.workerId || '—'}`,
        `${tt('gpu.container', '容器')}: ${lease.containerId || '—'}`,
        `${tt('gpu.vram', '显存')}: ${vram}${memPercent == null ? '' : ` (${memPercent}%)`}`,
        `PID: ${lease.ownerPid ?? '—'}`,
        `${tt('gpu.taskProgress', '任务进度')}: ${context?.progress == null ? tt('gpu.notReported', '未上报') : `${context.progress}%`}`,
        `${tt('gpu.phaseLabel', '阶段')}: ${context?.phase || leaseStateLabel(lease.state)}`,
        `${tt('gpu.updated', '更新')}: ${context?.updatedAt ? formatDate(context.updatedAt) : '—'}`
      ]
    })
  }
  // 容器进程与租约任务合并：同一 worker 只展示一条，同时最多保留三条。
  for (const container of d.containers ?? []) {
    const matchedLease = leasesForDevice(nodeId, d.deviceIndex).find((lease) =>
      lease.leaseType !== 'WORKER_BASE' && containerMatchesLease(container, lease))
    if (matchedLease) {
      const row = rows.find((item) => item.leaseId === matchedLease.id)
      if (row) {
        const vramMb = container.vramUsedBytes == null ? null : Number(container.vramUsedBytes) / MIB
        row.vram = vramMb == null ? row.vram : formatBytes(Number(container.vramUsedBytes))
        row.memoryPercent = vramMb == null ? row.memoryPercent : memoryPercent(vramMb, d)
        row.pid = container.pids?.length ? `${container.pids.length} PID` : row.pid
        row.details = [
          ...row.details.filter((line) => !line.startsWith('PID:') && !line.startsWith(`${tt('gpu.container', '容器')}:`)),
          `${tt('gpu.container', '容器')}: ${container.name || '—'}`,
          `PID: ${container.pids?.join(', ') || '—'}`
        ]
        continue
      }
    }
    const vramMb = container.vramUsedBytes == null ? null : Number(container.vramUsedBytes) / MIB
    const vram = vramMb == null ? tt('gpu.notReported', '未上报') : formatBytes(Number(container.vramUsedBytes))
    const memPercent = memoryPercent(vramMb, d)
    const pid = container.pids?.length ? `${container.pids.length} PID` : ''
    const kind = taskKindOf(container.runtimeType, container.componentId, container.name)
    push({
      key: container.taskId || container.name || container.componentId || 'container',
      taskId: container.taskId,
      kind,
      title: taskKindMeta(kind).label,
      meta: [container.runtimeType, container.componentId].filter(Boolean).join(' · '),
      state: 'running',
      vram,
      memoryPercent: memPercent,
      pid,
      details: [
        `${tt('gpu.taskId', '任务 ID')}: ${container.taskId || '—'}`,
        `Worker: ${container.componentId || '—'}`,
        `${tt('gpu.container', '容器')}: ${container.name || '—'}`,
        `${tt('gpu.vram', '显存')}: ${vram}${memPercent == null ? '' : ` (${memPercent}%)`}`,
        `PID: ${container.pids?.join(', ') || '—'}`,
        `${tt('gpu.taskProgress', '任务进度')}: 未上报`,
        `${tt('gpu.phaseLabel', '阶段')}: running`
      ]
    })
  }
  return rows.sort((a, b) => taskRank(a.state) - taskRank(b.state))
}

/** 容器是否属于某个租约任务（用于合并重复进程行）。 */
function containerMatchesLease(container: { componentId?: string; name?: string; taskId?: string; runtimeType?: string },
                               lease: GpuLease): boolean {
  const containerText = [container.componentId, container.name, container.taskId, container.runtimeType]
    .filter(Boolean).join(' ').toLowerCase()
  return [lease.workerId, lease.runtimeType]
    .filter(Boolean)
    .some((value) => containerText.includes(String(value).toLowerCase()))
}

/** 任务排序：运行中 > 已分配/加载 > 排队 > 其他。 */
function taskRank(state: string): number {
  const value = (state || '').toLowerCase()
  if (value.includes('running') || value.includes('运行')) return 0
  if (value.includes('reserved') || value.includes('加载') || value.includes('已分配')) return 1
  if (value.includes('queued') || value.includes('排队')) return 2
  if (value.includes('releasing') || value.includes('释放')) return 3
  return 4
}

function usagePercent(d: { vramUsedBytes: number; vramTotalBytes: number }): number {
  const total = Number(d.vramTotalBytes) || 0
  if (!total) return 0
  return Math.min(100, Math.round((Number(d.vramUsedBytes) / total) * 1000) / 10)
}

/** 卡状态：unloaded 且有 idle_ttl 释放记录 → cold。 */
function deviceStatus(nodeId: string, d: GpuDevice): string {
  const state = d.state || 'active'
  if (state === 'unloaded' && coldDeviceKeys.value.has(`${nodeId}:${d.deviceIndex}`)) return 'cold'
  return state
}

function vendorLabel(d: GpuDevice): string {
  const v = (d.vendor || '').toUpperCase() === 'AMD' ? 'AMD' : (d.vendor || '—')
  return d.arch ? `${v} ${d.arch}` : v
}

/** 当前视图下有序设备列表（节点→卡，在线在前）。 */
const deviceList = computed(() => {
  const out: Array<{ nodeId: string; hostname?: string; deviceIndex: number; device: GpuDevice }> = []
  for (const n of [...view.value.online, ...view.value.offline]) {
    for (const d of (n.gpus || [])) {
      out.push({ nodeId: n.nodeId, hostname: n.hostname, deviceIndex: d.deviceIndex, device: d })
    }
  }
  return out
})
/** 当前选中设备索引。 */
const selIndex = computed(() => deviceList.value.findIndex((x) =>
  x.nodeId === selected.value?.nodeId && x.deviceIndex === selected.value?.deviceIndex))

/** 复制任务 ID；失败给出可见反馈。 */
async function copyTaskId(id?: string): Promise<void> {
  if (!id) return
  try {
    await navigator.clipboard.writeText(id)
    toast.success(tt('gpu.copiedTaskId', '任务 ID 已复制'))
  } catch (error) {
    toast.error((error as Error).message)
  }
}

function openDevice(node: GpuNode, d: GpuDevice,
                    tab: 'realtime' | 'trend' | 'process' = 'realtime'): void {
  selected.value = { nodeId: node.nodeId, hostname: node.hostname, deviceIndex: d.deviceIndex, device: d }
  deviceTab.value = tab
  openDevicePanel()
}

/** 切换上/下一条设备。 */
function gotoDevice(delta: number): void {
  const idx = selIndex.value
  const next = deviceList.value[idx + delta]
  if (!next) return
  selected.value = { nodeId: next.nodeId, hostname: next.hostname, deviceIndex: next.deviceIndex, device: next.device }
}

useAssistantContext('gpu', () => pageFacts('/gpu', 'GPU 资源', 'gpu', 'list', [
  { key: 'nodesOnline', value: totals.value.nodesOnline, label: '在线节点' },
  { key: 'devicesOnline', value: totals.value.devicesOnline, label: '在线 GPU' },
  { key: 'vramUsed', value: formatBytes(totals.value.used), label: '已用显存' }
]))
</script>

<template>
  <div>
    <PageHeader :title="tt('gpu.title', 'GPU 资源')" :subtitle="tt('gpu.subtitle', '集群 GPU 可见性与空闲卸载管理')">
      <template #actions>
        <span class="policy-state" :class="{ 'is-on': policyEnabled }">
          <span class="policy-state__dot" />
          {{
            policyEnabled
              ? tt('gpu.policy.enabled', '已启用({seconds}s)', { seconds: policySeconds })
              : tt('gpu.policy.disabled', '未启用')
          }}
        </span>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
        <button class="btn" type="button" @click="policyVisible = true">
          <PhGear :size="15" /> {{ tt('gpu.policy.title', 'GPU 空闲卸载策略（全局）') }}
        </button>
        <button class="btn" type="button" @click="openAlerts">
          <PhBell :size="15" /> {{ tt('gpu.alert.title', 'GPU 告警') }}
          <span v-if="alertFiring" class="alert-badge">{{ alertFiring }}</span>
        </button>
        <button class="btn" type="button" @click="breakGlassVisible = true">
          {{ tt('gpu.breakGlass.button', 'Break-glass') }}
        </button>
      </template>
    </PageHeader>

    <GpuSectionTabs />

    <div class="stat-row">
      <StatCard :label="tt('gpu.nodes', '节点')" :value="`${totals.nodesOnline} / ${totals.nodesTotal}`"
        :sub="`${totals.devicesOnline} / ${totals.devicesTotal} ${tt('gpu.devices', 'GPU 卡')}`">
        <template #label-suffix><InfoHint :text="tt('gpu.stat.nodesHint', '在线 / 总数；副值为在线 GPU / 总 GPU')" /></template>
      </StatCard>
      <StatCard :label="tt('gpu.vramUsed', '实际显存占用')"
        :value="`${formatBytes(actualUsedBytes)} / ${formatBytes(totals.total)}`"
        :progress="overallUsagePercent" :sub="`${overallUsagePercent}%`">
        <template #label-suffix><InfoHint :text="tt('gpu.info.vramNote', 'iGPU 统一内存，显存与系统 RAM 共享，实际可用受系统负载影响')" /></template>
      </StatCard>
      <StatCard :label="tt('gpu.activeLeases', '活跃租约')" :value="leases.length" :sub="leaseSummary" />
      <StatCard :label="tt('gpu.needsAttention', '需处理')" :value="attentionCount"
        :sub="attentionSummary || tt('gpu.noAttention', '暂无需要处理的项目')" :over="attentionCount > 0" />
    </div>

    <div v-if="attentionCount > 0" class="attention-banner" role="status">
      <span class="attention-banner__icon"><PhWarning :size="18" weight="fill" /></span>
      <span class="attention-banner__text">{{ attentionSummary }}</span>
      <span class="attention-banner__actions">
        <button v-if="attentionLeaseCount" class="btn" type="button" @click="router.push('/gpu/allocations')">
          {{ tt('gpu.viewLeases', '查看租约') }}
        </button>
        <button v-if="alertFiring" class="btn" type="button" @click="openAlerts">
          {{ tt('gpu.viewAlerts', '查看告警') }}
        </button>
      </span>
    </div>

    <details class="obs-panel">
      <summary class="obs-panel__head">
        <span><PhCaretDown :size="14" /></span>
        <h3>{{ tt('gpu.observability.title', '治理观测') }}</h3>
        <span class="obs-status" :class="`is-${governanceStatus}`">{{ governanceStatusLabel }}</span>
        <span class="obs-summary">{{ governanceSummary }}</span>
        <em>{{ tt('gpu.observability.window', '近 24 小时') }}</em>
      </summary>
      <div class="obs-groups">
        <section class="obs-group">
          <div class="obs-group__head">
            <h4>{{ tt('gpu.governance.leases', '租约健康') }}</h4>
            <strong>{{ obsLeases?.total ?? '—' }}</strong>
          </div>
          <p>{{ leaseBreakdown }}</p>
          <button class="link" type="button" @click="router.push('/gpu/allocations')">{{ tt('gpu.viewLeases', '查看租约') }} →</button>
        </section>
        <section class="obs-group">
          <div class="obs-group__head">
            <h4>
              {{ tt('gpu.observability.cache', '模型文件缓存命中率') }}
              <InfoHint :text="tt('gpu.observability.cacheHint', '模型文件命中本地共享缓存，避免重复下载；不是 GPU 显存或推理 KV 缓存')"
                :detail="tt('gpu.observability.cacheDetail', '统计最近有上报的 worker 累计 hit/miss；没有样本时显示 —')" />
            </h4>
            <strong>{{ cacheRateText }}</strong>
          </div>
          <p>{{ cacheBreakdown }}</p>
        </section>
        <section class="obs-group">
          <div class="obs-group__head">
            <h4>{{ tt('gpu.governance.runtime', '运行时卸载') }}</h4>
            <strong>{{ (observability?.idleUnloads ?? 0) + (observability?.guardUnloads ?? 0) }}</strong>
          </div>
          <p>{{ tt('gpu.governance.runtimeSub', '空闲 {idle} · Guard {guard} · worker {workers}', {
            idle: observability?.idleUnloads ?? 0, guard: observability?.guardUnloads ?? 0,
            workers: observability?.workers.length ?? 0 }) }}</p>
        </section>
        <section class="obs-group" :class="{ 'is-warning': unmanagedBytes > 0 || (observability?.observedMismatches ?? 0) > 0 }">
          <div class="obs-group__head">
            <h4>{{ tt('gpu.governance.anomaly', '异常') }}</h4>
            <strong>{{ unmanagedBytes > 0 || (observability?.observedMismatches ?? 0) > 0 ? tt('gpu.governanceAttention', '需关注') : tt('gpu.governanceOk', '正常') }}</strong>
          </div>
          <p>{{ tt('gpu.governance.anomalySub', '释放差异 {mismatch} · 未纳管 {unmanaged}', {
            mismatch: observability?.observedMismatches ?? 0, unmanaged: formatBytes(unmanagedBytes) }) }}</p>
          <button class="link" type="button" @click="router.push('/gpu/events')">{{ tt('gpu.viewEvents', '查看事件') }} →</button>
        </section>
      </div>
    </details>


    <section v-if="loadedImagegenWorkers.length || releaseSummary" class="resident-panel">
      <div class="resident-panel__head">
        <span class="resident-panel__title">{{ tt('gpu.resident.title', '运行时驻留') }}</span>
        <span class="muted">{{ loadedImagegenWorkers.length }} / {{ imagegenWorkers.length }}</span>
      </div>
      <div v-for="resident in residentRows" :key="resident.worker.nodeId" class="resident-row">
        <div class="resident-row__main">
          <span class="resident-row__name">{{ resident.worker.nodeId }}</span>
          <span class="resident-row__state">
            [{{ tt('gpu.resident.loaded', '已加载') }}]
            [{{ resident.worker.busy ? tt('gpu.resident.busy', '忙碌') : tt('gpu.resident.idle', '空闲') }}]
          </span>
          <span class="resident-row__actions">
            <button v-if="resident.worker.loaded" class="link" type="button"
              :disabled="resident.worker.busy || releasingImageGen"
              :title="resident.worker.busy ? tt('gpu.resident.busyHint', '任务运行中，暂不可释放') : ''"
              @click="releaseImagegenVram([resident.worker])">
              {{ tt('gpu.resident.release', '释放驻留显存') }}
            </button>
            <button class="link" type="button"
              @click="router.push({ path: '/gpu/allocations', query: { q: resident.worker.nodeId } })">
              {{ tt('gpu.resident.viewLease', '查看驻留租约') }} →
            </button>
          </span>
        </div>
        <div class="resident-row__meta">
          <span :title="resident.worker.loadedBaseDigest || ''">
            {{ tt('gpu.resident.model', '模型') }}
            {{ resident.worker.loadedModelId || digestShort(resident.worker.loadedBaseDigest) }}
          </span>
          <span v-if="resident.worker.loadedVramMb != null">
            {{ tt('gpu.resident.vram', '驻留') }} {{ formatBytes(resident.worker.loadedVramMb * MIB) }}
          </span>
          <span v-if="resident.worker.peakVramMb != null">
            {{ tt('gpu.resident.peak', '峰值') }} {{ formatBytes(resident.worker.peakVramMb * MIB) }}
          </span>
          <span v-if="resident.worker.lastUsedAt">
            {{ tt('gpu.resident.lastUsed', '最近使用') }} {{ formatDate(resident.worker.lastUsedAt) }}
          </span>
          <span v-else-if="resident.worker.loadedAt">
            {{ tt('gpu.resident.loadedAt', '加载于') }} {{ formatDate(resident.worker.loadedAt) }}
          </span>
          <span v-if="resident.worker.idleTtlSeconds">
            {{ tt('gpu.resident.ttl', '空闲回收') }} {{ ttlText(resident.worker.idleTtlSeconds) }}
          </span>
          <span v-if="resident.worker.busy" class="muted">
            {{ tt('gpu.resident.busyNoReclaim', '任务中，不回收') }}
          </span>
          <span v-else-if="resident.overdue" class="lease-warning">
            {{ tt('gpu.resident.overdue', '已超过空闲回收时间，请检查自动卸载') }}
          </span>
          <span v-else-if="resident.remainingSeconds != null">
            {{ tt('gpu.resident.idleCountdown', '空闲倒计时') }} {{ countdownText(resident.remainingSeconds) }}
          </span>
          <span v-if="resident.lease">
            {{ tt('gpu.resident.lease', '租约') }} {{ leaseStateLabel(resident.lease.state) }}
            · {{ tt('gpu.leaseBudget', '预算') }} {{ leaseSize(resident.lease.requiredMb) }}
          </span>
          <span v-else class="lease-warning">{{ tt('gpu.resident.noLease', '未找到驻留租约') }}</span>
          <span v-if="resident.leaseStale" class="lease-warning">
            {{ tt('gpu.resident.leaseStale', '驻留租约与当前模型不一致') }}
          </span>
          <span class="muted">Max {{ resident.worker.maxResolution }}px</span>
        </div>
      </div>
      <div v-if="releaseSummary" class="resident-result">
        <div class="resident-result__head">
          <strong>{{ tt('gpu.resident.releaseResult', '释放结果') }} · {{ releaseSummary.workers }}</strong>
          <button class="link" type="button" @click="releaseSummary = null">{{ tt('common.close', '关闭') }}</button>
        </div>
        <div class="resident-result__rows">
          <span v-if="releaseSummary.residentBeforeMb > 0
            && releaseSummary.beforeActualBytes != null && releaseSummary.afterActualBytes != null
            && (releaseSummary.beforeActualBytes > 0 || releaseSummary.afterActualBytes > 0)">
            {{ tt('gpu.resident.actualVram', '集群实际显存') }}
            {{ formatBytes(releaseSummary.beforeActualBytes) }} →
            {{ formatBytes(releaseSummary.afterActualBytes) }}
            <span v-if="releaseSummary.beforeActualBytes > releaseSummary.afterActualBytes" class="resident-result__ok">
              -{{ formatBytes(releaseSummary.beforeActualBytes - releaseSummary.afterActualBytes) }}
            </span>
          </span>
          <span v-if="releaseSummary.residentBeforeMb > 0 || releaseSummary.residentAfterMb > 0">
            {{ tt('gpu.resident.residentVram', '驻留显存') }}
            {{ formatBytes(releaseSummary.residentBeforeMb * MIB) }} →
            {{ formatBytes(releaseSummary.residentAfterMb * MIB) }}
          </span>
          <span v-if="!releaseSummary.confirmed" class="lease-warning">
            {{ tt('gpu.resident.releaseUnconfirmed', '卸载尚未确认，请稍后刷新') }}
          </span>
        </div>
      </div>
      <div v-if="loadedImagegenWorkers.length > 1 && releasableImagegenWorkers.length > 0" class="resident-panel__foot">
        <button class="link" type="button" :disabled="releasingImageGen" @click="releaseImagegenVram()">
          {{ tt('gpu.resident.releaseAll', '释放所有空闲驻留') }} ({{ releasableImagegenWorkers.length }})
        </button>
      </div>
    </section>

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('gpu.search', '搜索节点名/ID')" />
      <select v-model="statusFilter" class="select">
        <option value="all">{{ tt('common.all', '全部') }}</option>
        <option value="online">{{ tt('node.status.online', '在线') }}</option>
        <option value="offline">{{ tt('node.status.offline', '离线') }}</option>
      </select>
      <select v-model="vendorFilter" class="select">
        <option value="">{{ tt('gpu.allVendors', '全部厂商') }}</option>
        <option value="amd">AMD</option>
        <option value="nvidia">NVIDIA</option>
        <option value="intel">Intel</option>
      </select>
      <select v-model="sortKey" class="select" :title="tt('gpu.sortBy', '排序')">
        <option value="util">{{ tt('gpu.util', '利用率') }}</option>
        <option value="mem">{{ tt('gpu.memUtil', '显存%') }}</option>
        <option value="temp">{{ tt('gpu.temp', '温度') }}</option>
        <option value="none">{{ tt('gpu.sortNone', '默认') }}</option>
      </select>
      <select v-model.number="trendRange" class="select" :title="tt('gpu.trendRange', '趋势范围')" @change="onTrendRange">
        <option :value="5">{{ tt('gpu.trend5m', '趋势 5m') }}</option>
        <option :value="15">{{ tt('gpu.trend15m', '趋势 15m') }}</option>
        <option :value="30">{{ tt('gpu.trend30m', '趋势 30m') }}</option>
        <option :value="60">{{ tt('gpu.trend60m', '趋势 60m') }}</option>
      </select>
    </div>

    <div v-if="loading && nodes.length === 0" class="gpu-skeleton" aria-busy="true">
      <div v-for="i in 2" :key="i" class="node-card gpu-skeleton__node">
        <SkeletonBlock :lines="2" height="16px" />
        <div class="gpu-grid gpu-grid--inner">
          <div class="gpu-card">
            <SkeletonBlock :lines="6" height="12px" />
          </div>
        </div>
      </div>
    </div>
    <ErrorState v-else-if="failed && !loading" :message="tt('gpu.loadFailed', '数据加载失败')" @retry="auto.refreshNow" />
    <template v-else>
      <EmptyState v-if="!loading && nodes.length === 0" :title="tt('gpu.emptyTitle', '暂无 GPU 资源')"
        :description="tt('gpu.emptyDesc', '等待 gpu-agent 上报；确认节点已启动并启用 GPU 采集')"
        :icon="PhGraphicsCard" :action-text="tt('gpu.refresh', '刷新')"
        :action-icon="PhArrowsClockwise" @action="auto.refreshNow" />

      <section v-if="view.online.length" class="group">
        <h3 class="group__title">{{ tt('gpu.onlineNodes', '在线节点') }} ({{ view.online.length }})</h3>
        <div class="gpu-grid">
          <div v-for="node in view.online" :key="node.nodeId" class="node-card">
            <div class="node-card__head">
              <span class="node-card__name">{{ node.hostname || node.nodeId }}</span>
              <StatusTag :status="nodeOnline(node) ? 'online' : 'offline'" type="node" />
            </div>
            <div class="node-card__meta">
              <template v-if="node.ipAddress">{{ node.ipAddress }} · </template>
              {{ tt('gpu.info.nodeId', '节点 ID') }}: {{ node.nodeId }}
            </div>
            <div class="gpu-grid gpu-grid--inner">
              <div v-for="d in node.gpus" :key="d.deviceIndex" class="gpu-card"
                :class="{ 'has-unmanaged': deviceUnmanagedBytes(node.nodeId, d.deviceIndex) > 0 }">
                <div class="gpu-card__head">
                  <span class="gpu-card__index">GPU {{ d.deviceIndex }}</span>
                  <StatusTag :status="deviceStatus(node.nodeId, d)" type="gpu" />
                </div>
                <div class="gpu-card__meta">
                  {{ vendorLabel(d) }} · {{ formatBytes(Number(d.vramTotalBytes) || 0) }}
                </div>

                <div class="metric-row">
                  <span class="metric-row__label">{{ tt('gpu.util', '利用率') }}</span>
                  <GpuSparkline :values="metricSummaryFor(node.nodeId, d.deviceIndex)?.utilization ?? []"
                    :times="metricSummaryFor(node.nodeId, d.deviceIndex)?.times ?? []"
                    :range-minutes="trendRange"
                    :interval-minutes="trendInterval"
                    :label="`GPU ${d.deviceIndex} ${tt('gpu.util', '利用率')} ${d.utilPercent ?? 0}%`" />
                  <span class="metric-row__value">
                    {{ d.utilPercent ?? 0 }}%
                    <small>{{ trendLabel(metricSummaryFor(node.nodeId, d.deviceIndex)?.utilization ?? []) }}</small>
                  </span>
                </div>
                <div class="metric-row">
                  <span class="metric-row__label">{{ tt('gpu.vram', '显存') }}</span>
                  <GpuSparkline :values="metricSummaryFor(node.nodeId, d.deviceIndex)?.memoryUtilization ?? []"
                    :bytes="metricSummaryFor(node.nodeId, d.deviceIndex)?.memoryUsed ?? []"
                    :times="metricSummaryFor(node.nodeId, d.deviceIndex)?.times ?? []"
                    :range-minutes="trendRange"
                    :interval-minutes="trendInterval"
                    :label="`GPU ${d.deviceIndex} ${tt('gpu.vram', '显存')} ${usagePercent(d)}%`" />
                  <span class="metric-row__value">
                    {{ usagePercent(d) }}%
                    <small>{{ trendLabel(metricSummaryFor(node.nodeId, d.deviceIndex)?.memoryUtilization ?? []) }}</small>
                  </span>
                </div>
                <div class="gpu-card__vram">
                  <span class="gpu-card__vram-value">{{ formatBytes(Number(d.vramUsedBytes) || 0) }} / {{ formatBytes(Number(d.vramTotalBytes) || 0) }}</span>
                </div>

                <div class="allocation-row">
                  <span class="allocation-row__label">{{ tt('gpu.allocation', '占用') }}</span>
                  <span v-if="allocationSummary(node.nodeId, d).activeMb > 0">
                    {{ tt('gpu.allocated', '已分配') }} {{ leaseSize(allocationSummary(node.nodeId, d).activeMb) }}
                    / {{ formatBytes(Number(d.vramTotalBytes) || 0) }}
                    <span class="muted">· {{ tt('gpu.activeLeasesCount', '{n} 个租约', { n: allocationSummary(node.nodeId, d).activeCount }) }}</span>
                  </span>
                  <span v-else class="muted">{{ tt('gpu.noActiveLease', '无活跃租约') }}</span>
                  <span v-if="allocationSummary(node.nodeId, d).overcommitted" class="lease-warning">
                    {{ tt('gpu.overcommitted', '租约预算超配') }}
                  </span>
                  <button class="link allocation-row__action" type="button"
                    @click.stop="router.push({ path: '/gpu/allocations', query: { q: node.nodeId } })">{{ tt('gpu.viewLease', '查看租约') }}</button>
                </div>
                <div v-if="allocationSummary(node.nodeId, d).orphanMb > 0" class="allocation-row allocation-row--warning">
                  <span class="allocation-row__label">{{ tt('gpu.orphanBudget', '异常预算') }}</span>
                  <span>{{ leaseSize(allocationSummary(node.nodeId, d).orphanMb) }} · {{ allocationSummary(node.nodeId, d).orphanCount }} 个孤儿</span>
                  <button class="link" type="button" @click.stop="router.push({ path: '/gpu/allocations', query: { q: node.nodeId } })">{{ tt('gpu.view', '查看') }}</button>
                </div>
                <div v-if="allocationSummary(node.nodeId, d).unmanagedBytes > 0" class="allocation-row allocation-row--warning">
                  <span class="allocation-row__label">{{ tt('gpu.unmanagedShort', '未纳管') }}</span>
                  <span>{{ formatBytes(allocationSummary(node.nodeId, d).unmanagedBytes) }}</span>
                </div>

                <div class="task-summary">
                  <div class="task-summary__head">
                    <span>{{ tt('gpu.tasks', '任务') }}</span>
                    <span class="muted">{{ tasksForDevice(node.nodeId, d).length }}</span>
                  </div>
                  <div v-if="tasksForDevice(node.nodeId, d).length" class="task-summary__list">
                    <div v-for="task in tasksForDevice(node.nodeId, d).slice(0, 3)" :key="task.key"
                      class="task-summary__row" :class="`task-summary__row--${task.kind}`" tabindex="0"
                      @click="openDevice(node, d, 'process')">
                      <div class="task-summary__main">
                        <span class="task-summary__kind">
                          <component :is="taskKindMeta(task.kind).icon" :size="14" weight="fill" />
                          {{ taskKindMeta(task.kind).label }}
                        </span>
                        <span v-if="task.title !== taskKindMeta(task.kind).label" class="task-summary__title">{{ task.title }}</span>
                      </div>
                      <div class="task-summary__data">
                        <span class="task-summary__state">
                          {{ task.state }}<template v-if="task.progress != null"> · {{ task.kind === 'imagegen' ? tt('gpu.genProgress', '生成进度') : tt('gpu.taskProgress', '任务进度') }} {{ task.progress }}%</template>
                        </span>
                        <span class="task-summary__memory">
                          {{ tt('gpu.vram', '显存') }} <strong>{{ task.vram }}</strong>
                          <template v-if="task.memoryPercent != null"> · {{ task.memoryPercent }}%</template>
                        </span>
                      </div>
                      <div class="task-summary__popover" role="tooltip">
                        <strong>{{ task.title }}</strong>
                        <span v-for="line in task.details" :key="line">{{ line }}</span>
                        <button v-if="task.taskId" class="link task-summary__copy" type="button" @click.stop="copyTaskId(task.taskId)">
                          <PhCopy :size="11" /> {{ tt('gpu.copyTaskId', '复制任务 ID') }}
                        </button>
                      </div>
                    </div>
                  </div>
                  <div v-else class="task-summary__empty" aria-hidden="true" />
                  <button v-if="tasksForDevice(node.nodeId, d).length > 3" class="task-summary__more link"
                    type="button" @click.stop="openDevice(node, d, 'process')">
                    +{{ tasksForDevice(node.nodeId, d).length - 3 }} {{ tt('gpu.moreTasks', '个任务，查看详情') }}
                  </button>
                </div>

                <div class="gpu-card__footer">
                  <span class="gpu-card__device-meta">
                    {{ tt('gpu.pidCount', '{count} PID', { count: (d.pids || []).length }) }}
                    · {{ tt('gpu.temp', '温度') }} {{ d.tempC ?? '—' }}℃ · {{ d.powerW ?? '—' }}W
                  </span>
                  <button class="link" type="button" @click.stop="openDevice(node, d)">
                    {{ tt('gpu.detailLabel', '详情') }} →
                  </button>
                </div>
              </div>
            </div>
          </div>
        </div>
      </section>

      <section v-if="view.offline.length" class="group">
        <details class="offline">
          <summary class="group__title">{{ tt('gpu.offlineNodes', '离线节点') }} ({{ view.offline.length }})</summary>
          <div class="offline__list">
            <div v-for="node in view.offline" :key="node.nodeId" class="offline__row">
              <span class="node-card__name">{{ node.hostname || node.nodeId }}</span>
              <span class="muted">{{ tt('gpu.info.nodeId', '节点 ID') }}: {{ node.nodeId }}</span>
              <span class="muted">{{ (node.gpus || []).length }} {{ tt('gpu.devices', 'GPU 卡') }}</span>
              <StatusTag status="offline" type="node" />
            </div>
          </div>
        </details>
      </section>
    </template>

    <GpuPolicyDialog v-model:visible="policyVisible" @saved="load(true)" />
    <GpuAlertDialog :visible="alertVisible" :minimized="alertMinimized"
      @update:minimized="onAlertMinimized" @restore="restoreAlert" @close="closeAlerts" />
    <GpuBreakGlassDialog v-model:visible="breakGlassVisible" @saved="load(true)" />
    <GpuDeviceDialog v-if="selected" :visible="deviceVisible" :node-id="selected.nodeId"
      :hostname="selected.hostname" :device-index="selected.deviceIndex" :device="selected.device"
      :allowance-bytes="usageForDevice(selected.nodeId, selected.deviceIndex)?.allowanceBytes ?? 0"
      :has-prev="selIndex > 0" :has-next="selIndex >= 0 && selIndex < deviceList.length - 1"
      :position="selIndex >= 0 ? `${selIndex + 1} / ${deviceList.length}` : ''"
      :initial-tab="deviceTab" :minimized="deviceMinimized"
      @prev="gotoDevice(-1)" @next="gotoDevice(1)"
      @update:minimized="onDeviceMinimized" @restore="restoreDevicePanel"
      @allowance-saved="load(true)" @close="closeDevicePanel" />
  </div>
</template>

<style scoped>
.policy-state { display: inline-flex; align-items: center; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-tertiary); }
.policy-state.is-on { color: var(--color-success); }
.policy-state__dot { width: 8px; height: 8px; border-radius: 50%; background: currentColor; }
.alert-badge { margin-inline-start: 6px; min-width: 18px; padding: 0 5px; border-radius: 999px; background: var(--color-danger); color: #fff; font-size: var(--fs-caption); text-align: center; }
.stat-row { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: var(--space-3); margin-bottom: var(--space-3); }
.attention-banner { display: flex; align-items: center; gap: var(--space-2); margin-bottom: var(--space-3); padding: var(--space-2) var(--space-3); border: 1px solid var(--color-warning); border-radius: var(--radius-md); background: color-mix(in srgb, var(--color-warning) 8%, var(--bg-surface)); }
.attention-banner__icon { color: var(--color-warning); display: inline-flex; }
.attention-banner__text { flex: 1; color: var(--text-primary); font-size: var(--fs-small); }
.attention-banner__actions { display: flex; gap: var(--space-2); }
.obs-panel { margin-bottom: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); overflow: hidden; }
.obs-panel__head { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-2) var(--space-3); cursor: pointer; color: var(--text-secondary); list-style: none; }
.obs-panel__head::-webkit-details-marker { display: none; }
.obs-panel__head h3 { margin: 0; font-size: var(--fs-body); font-weight: var(--fw-medium); }
.obs-panel__head em { margin-inline-start: auto; font-style: normal; font-size: var(--fs-caption); color: var(--text-tertiary); }
.obs-panel[open] .obs-panel__head svg { transform: rotate(180deg); }
.obs-panel .stat-row { padding: var(--space-3); margin: 0; }
.obs-status { flex: none; padding: 2px 7px; border-radius: 999px; font-size: var(--fs-caption); background: var(--bg-subtle); color: var(--text-secondary); }
.obs-status.is-ok { color: var(--color-success); background: color-mix(in srgb, var(--color-success) 10%, var(--bg-surface)); }
.obs-status.is-attention { color: var(--color-warning); background: color-mix(in srgb, var(--color-warning) 12%, var(--bg-surface)); }
.obs-summary { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--text-secondary); font-size: var(--fs-small); }
.obs-groups { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: var(--space-2); padding: var(--space-3); }
.obs-group { min-width: 0; padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-subtle, var(--bg-surface)); }
.obs-group.is-warning { border-color: var(--color-warning); }
.obs-group__head { display: flex; align-items: baseline; justify-content: space-between; gap: var(--space-2); }
.obs-group__head h4 { margin: 0; color: var(--text-secondary); font-size: var(--fs-small); font-weight: var(--fw-medium); }
.obs-group__head strong { color: var(--text-primary); font-size: var(--fs-h4); font-variant-numeric: tabular-nums; }
.obs-group p { margin: 6px 0; color: var(--text-tertiary); font-size: var(--fs-small); line-height: 1.5; }
.resident-panel { margin-bottom: var(--space-3); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); }
.resident-panel__head { display: flex; align-items: baseline; justify-content: space-between; gap: var(--space-2); margin-bottom: var(--space-2); }
.resident-panel__title { font-size: var(--fs-body); font-weight: var(--fw-medium); }
.resident-row { display: flex; flex-direction: column; gap: 3px; padding: var(--space-2) 0; border-top: 1px solid var(--border); font-size: var(--fs-small); }
.resident-row__main { display: flex; align-items: baseline; flex-wrap: wrap; gap: 8px; }
.resident-row__name { color: var(--text-primary); font-weight: var(--fw-medium); }
.resident-row__state { color: var(--text-secondary); font-size: var(--fs-caption); }
.resident-row__actions { display: flex; flex-wrap: wrap; gap: 10px; margin-left: auto; }
.resident-row__meta { display: flex; flex-wrap: wrap; gap: 4px 14px; color: var(--text-tertiary); font-size: var(--fs-caption); }
.resident-panel__foot { display: flex; gap: var(--space-3); margin-top: var(--space-2); }
.resident-result { margin-top: var(--space-2); padding: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-subtle); font-size: var(--fs-small); }
.resident-result__head { display: flex; align-items: baseline; justify-content: space-between; gap: var(--space-2); }
.resident-result__rows { display: flex; flex-direction: column; gap: 3px; margin-top: 4px; color: var(--text-secondary); font-variant-numeric: tabular-nums; }
.resident-result__ok { color: var(--color-success, var(--color-success-text, #2f855a)); }
.toolbar { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-bottom: var(--space-3); }
.select { height: var(--control-height); padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.group { margin-bottom: var(--space-4); }
.group__title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); }
.gpu-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(380px, 1fr)); gap: var(--space-3); }
.gpu-grid--inner { flex: 1; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); margin-top: var(--space-2); }
.node-card { display: flex; flex-direction: column; border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-3); background: var(--bg-surface); }
.node-card__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); }
.node-card__name { font-weight: var(--fw-medium); }
.node-card__meta { color: var(--text-secondary); font-size: var(--fs-small); margin: var(--space-1) 0 var(--space-2); word-break: break-all; }
.gpu-card { display: flex; flex-direction: column; height: 100%; border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-2) var(--space-3); background: var(--bg-subtle, var(--bg-surface)); }
.gpu-card__head { display: flex; align-items: center; justify-content: space-between; }
.gpu-card__index { font-weight: var(--fw-medium); }
.gpu-card__meta { color: var(--text-secondary); font-size: var(--fs-small); margin-bottom: var(--space-2); }
.gpu-card.has-unmanaged { border-color: var(--color-warning); }
.gpu-card { min-height: 320px; display: flex; flex-direction: column; }
.lease-warning { color: var(--color-warning); }
.metric-row { display: grid; grid-template-columns: 42px minmax(80px, 1fr) 96px; align-items: center; gap: var(--space-2); margin-bottom: 3px; }
.metric-row__label { color: var(--text-secondary); font-size: var(--fs-small); }
.metric-row__value { display: flex; flex-direction: column; align-items: flex-end; color: var(--text-secondary); font-size: var(--fs-small); font-variant-numeric: tabular-nums; line-height: 1.25; }
.metric-row__value small { color: var(--text-tertiary); font-size: 10px; white-space: nowrap; }
.gpu-card__vram { display: flex; flex-direction: column; gap: 2px; margin-top: 4px; font-size: var(--fs-small); }
.gpu-card__vram-value { font-variant-numeric: tabular-nums; }
.allocation-row { display: flex; align-items: baseline; flex-wrap: wrap; gap: 6px; margin-top: var(--space-2); padding-top: var(--space-2); border-top: 1px solid var(--border); font-size: var(--fs-small); }
.allocation-row__label { color: var(--text-tertiary); }
.allocation-row__action { margin-left: auto; }
.allocation-row--warning { color: var(--color-warning); padding-top: 2px; border-top: 0; }
.task-summary { margin-top: var(--space-2); padding-top: var(--space-2); border-top: 1px solid var(--border); }
.task-summary__head { display: flex; justify-content: space-between; color: var(--text-tertiary); font-size: var(--fs-small); margin-bottom: 4px; }
.task-summary__list { display: flex; flex-direction: column; gap: 3px; }
.task-summary__row { position: relative; display: flex; flex-direction: column; gap: 2px; min-width: 0; padding: 3px 0 3px 8px; border-left: 3px solid var(--border); font-size: var(--fs-small); outline: none; }
.task-summary__row--imagegen { border-left-color: #8b5cf6; }
.task-summary__row--inference { border-left-color: #2563eb; }
.task-summary__row--training { border-left-color: #16a34a; }
.task-summary__row--compress { border-left-color: #d97706; }
.task-summary__row--speech { border-left-color: #0d9488; }
.task-summary__row--translation { border-left-color: #4f46e5; }
.task-summary__row--unknown { border-left-color: #6b7280; }
.task-summary__kind { display: inline-flex; align-items: center; gap: 4px; color: var(--text-primary); font-weight: var(--fw-medium); }
.task-summary__kind svg { color: var(--text-tertiary); }
.task-summary__row--imagegen .task-summary__kind svg { color: #8b5cf6; }
.task-summary__row--inference .task-summary__kind svg { color: #2563eb; }
.task-summary__row--training .task-summary__kind svg { color: #16a34a; }
.task-summary__row--compress .task-summary__kind svg { color: #d97706; }
.task-summary__row--speech .task-summary__kind svg { color: #0d9488; }
.task-summary__row--translation .task-summary__kind svg { color: #4f46e5; }
.task-summary__row:focus-visible { box-shadow: 0 0 0 2px var(--focus-ring); border-radius: var(--radius-sm); }
.task-summary__main { display: flex; align-items: baseline; gap: 8px; min-width: 0; }
.task-summary__title { color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.task-summary__data { display: flex; align-items: baseline; gap: 6px; min-width: 0; color: var(--text-secondary); white-space: nowrap; overflow: hidden; }
.task-summary__data strong { color: var(--text-primary); font-weight: var(--fw-medium); font-variant-numeric: tabular-nums; }
.task-summary__meta { color: var(--text-tertiary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.task-summary__memory { color: var(--text-secondary); white-space: nowrap; }
.task-summary__memory strong { color: var(--text-primary); font-weight: var(--fw-medium); font-variant-numeric: tabular-nums; }
.task-summary__pid { color: var(--text-tertiary); white-space: nowrap; }
.task-summary__state { color: var(--text-secondary); white-space: nowrap; }
.task-summary__data strong { flex: none; }
.task-summary__popover { position: absolute; left: 0; bottom: calc(100% + 6px); z-index: 8; display: none; flex-direction: column; gap: 3px; min-width: 220px; max-width: 330px; max-height: 190px; overflow-y: auto; padding: 8px 10px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); box-shadow: var(--shadow-md); color: var(--text-secondary); font-size: 12px; white-space: normal; overflow-wrap: anywhere; word-break: break-word; }
.task-summary__popover strong { color: var(--text-primary); font-size: var(--fs-small); }
.task-summary__copy { align-self: flex-start; margin-top: 2px; font-size: var(--fs-caption); }
.task-summary__row:hover .task-summary__popover, .task-summary__row:focus .task-summary__popover { display: flex; }
.task-summary__more { padding: 3px 0; font-size: var(--fs-caption); text-align: start; }
.task-summary__empty { min-height: 22px; }
.gpu-card__footer { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); margin-top: auto; padding-top: var(--space-2); text-align: end; }
.gpu-card__device-meta { color: var(--text-tertiary); font-size: var(--fs-small); text-align: start; }
.muted { color: var(--text-secondary); }
.small { font-size: var(--fs-small); }
.offline { border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-2) var(--space-3); background: var(--bg-surface); }
.offline summary { cursor: pointer; }
.offline__list { margin-top: var(--space-2); display: flex; flex-direction: column; gap: var(--space-1); }
.offline__row { display: grid; grid-template-columns: 1.2fr 1.4fr 0.8fr 0.6fr; gap: var(--space-2); align-items: center; font-size: var(--fs-small); }

.gpu-skeleton { display: grid; grid-template-columns: repeat(auto-fill, minmax(380px, 1fr)); gap: var(--space-3); }
.gpu-skeleton__node { display: flex; flex-direction: column; gap: var(--space-2); }

@media (max-width: 1024px) {
  .gpu-grid, .gpu-grid--inner { grid-template-columns: 1fr; }
}

@media (max-width: 900px) {
  .gpu-grid, .gpu-grid--inner, .gpu-skeleton { grid-template-columns: 1fr; gap: var(--space-2); }
  .node-card { padding: var(--space-2); }
  .gpu-card { min-height: 0; padding: var(--space-2); }
  .toolbar .select { flex: 1 1 120px; }
  .gpu-card__meta { margin-bottom: 4px; }
  .allocation-row, .task-summary { margin-top: var(--space-2); padding-top: var(--space-2); }
  .sparkline__tip { display: none; }
}
</style>
