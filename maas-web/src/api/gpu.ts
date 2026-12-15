/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { toPage, type PageParams, type PageResult, type RawPage } from './types'

/**
 * GPU 资源只读 API —— scheduler-service（M1）
 */

export interface GpuContainer {
  name?: string
  /** 组件 ID（来自 node-agent 容器标签）。 */
  componentId?: string
  taskId?: string
  runtimeType?: string
  vramUsedBytes?: number
  /** GPU 活跃 PID。 */
  pids?: number[]
}

export interface GpuDevice {
  deviceIndex: number
  vendor?: string
  arch?: string
  vramTotalBytes: number
  vramUsedBytes: number
  vramFreeBytes: number
  utilPercent?: number
  tempC?: number
  powerW?: number
  state?: string
  lastSeenAt?: string
  /** 当前卡 GPU 活跃 PID。 */
  pids?: number[]
  containers?: GpuContainer[]
}

export interface GpuNode {
  nodeId: string
  hostname?: string
  /** 节点 IP（未上报时为 undefined，前端隐藏）。 */
  ipAddress?: string
  gpus: GpuDevice[]
}

export interface GpuAllocation {
  id: string
  runtimeType?: string
  taskId?: string
  nodeId?: string
  deviceIndexes?: number[]
  pids?: number[]
  containerName?: string
  vramRequestedBytes?: number
  vramUsedBytes?: number
  priority?: string
  status: string
  idleSince?: string
  lastActiveAt?: string
  checkpointUri?: string
  reason?: string
  createdAt?: string
  releasedAt?: string
}

export interface GpuEvent {
  id: string
  type: string
  phase?: string
  leaseId?: string
  correlationId?: string
  taskId?: string
  workerId?: string
  allocationId?: string
  nodeId?: string
  deviceIndex?: number
  actor?: string
  reason?: string
  detail?: Record<string, unknown>
  source?: string
  createdAt?: string
  /** 事件节点主机名。 */
  nodeHostname?: string
}

/** 按操作聚合的事件组。 */
export interface GpuEventGroup {
  primary: GpuEvent
  events: GpuEvent[]
  count: number
}

/** 时序指标点。 */
export interface GpuMetricPoint {
  time: string
  gpuUtilization?: number
  memoryUsedBytes?: number
  memoryUtilization?: number
  temperatureCelsius?: number
  powerWatts?: number
  fanSpeedPct?: number
}

/** 单卡短窗指标摘要（GPU 卡片 sparkline）。 */
export interface GpuMetricSummary {
  nodeId: string
  deviceIndex: number
  times: string[]
  utilization: (number | null)[]
  memoryUtilization: (number | null)[]
  memoryUsed: (number | null)[]
}

/** 批量短窗指标摘要；避免逐卡请求历史。 */
export async function getGpuMetricSummaries(
  minutes = 15, points = 16
): Promise<GpuMetricSummary[]> {
  const raw = await api.get<GpuMetricSummary[]>('/gpus/metrics-summary', { params: { minutes, points } })
  return (raw ?? []).map((item) => ({
    ...item,
    nodeId: String(item.nodeId),
    times: item.times ?? [],
    utilization: (item.utilization ?? []).map((value) => value == null ? null : Number(value)),
    memoryUtilization: (item.memoryUtilization ?? []).map((value) => value == null ? null : Number(value)),
    memoryUsed: (item.memoryUsed ?? []).map((value) => value == null ? null : Number(value))
  }))
}

/** 集群最新快照（5s 服务端缓存）。 */
export async function getGpuLatest(): Promise<GpuNode[]> {
  return (await api.get<GpuNode[]>('/gpus/latest')) ?? []
}

/** 后端 Long 统一序列化为字符串；GPU PID 在前端统一转 number。 */
function normalizeDevice(raw: GpuDevice): GpuDevice {
  const toPids = (pids?: Array<number | string>): number[] =>
    (pids ?? []).map((pid) => Number(pid)).filter((pid) => Number.isFinite(pid))
  return {
    ...raw,
    pids: toPids(raw.pids as Array<number | string> | undefined),
    containers: (raw.containers ?? []).map((c) => ({
      ...c,
      pids: toPids(c.pids as Array<number | string> | undefined)
    }))
  }
}

/** 单卡详情（实时容器/PID 快照）。 */
export async function getGpuDevice(nodeId: string, deviceIndex: number): Promise<GpuDevice> {
  return normalizeDevice(await api.get<GpuDevice>(`/gpus/${encodeURIComponent(nodeId)}/${deviceIndex}`))
}

/** 单卡时序指标（step 秒：15/60/300）。 */
export async function getGpuMetrics(
  nodeId: string,
  deviceIndex: number,
  params: { from?: number; to?: number; step?: number } = {}
): Promise<GpuMetricPoint[]> {
  return (await api.get<GpuMetricPoint[]>(`/gpus/${nodeId}/${deviceIndex}/metrics`, { params })) ?? []
}

/** 告警规则。 */
export interface GpuAlertRule {
  id: string
  name: string
  metric: string
  operator: string
  threshold: number
  durationSeconds: number
  severity: string
  channel?: string
  target?: string
  scope?: string
  scopeNodeId?: string
  scopeDeviceIndex?: number
  enabled: boolean
  updatedAt?: string
}

/** 告警事件。 */
export interface GpuAlertEvent {
  id: string
  ruleId: string
  nodeId?: string
  deviceIndex?: number
  metric?: string
  value?: number
  severity?: string
  status: string
  message?: string
  firedAt?: string
  resolvedAt?: string
  createdAt?: string
}

/** 告警规则列表。 */
export async function listGpuAlertRules(): Promise<GpuAlertRule[]> {
  const raw = await api.get<Array<Omit<GpuAlertRule, 'id'> & { id: string | number }>>('/gpu-alert-rules')
  return (raw ?? []).map((r) => ({ ...r, id: String(r.id) }))
}

/** 新建/更新告警规则。 */
export async function saveGpuAlertRule(
  rule: Omit<GpuAlertRule, 'id' | 'updatedAt'>,
  id?: string
): Promise<void> {
  if (id) await api.put(`/gpu-alert-rules/${id}`, rule)
  else await api.post('/gpu-alert-rules', rule)
}

/** 删除告警规则。 */
export async function deleteGpuAlertRule(id: string): Promise<void> {
  await api.delete(`/gpu-alert-rules/${id}`)
}

/** 告警事件分页。 */
export async function listGpuAlertEvents(
  params: PageParams & { status?: string } = {}
): Promise<PageResult<GpuAlertEvent>> {
  const raw = await api.get<RawPage<GpuAlertEvent>>('/gpu-alert-events', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map((e) => ({ ...e, id: String(e.id), ruleId: String(e.ruleId) })) }
}

/** 集群物理视图（按节点分组）。 */
export async function getGpuNodes(): Promise<GpuNode[]> {
  const raw = await api.get<GpuNode[]>('/gpus')
  return (raw ?? []).map((node) => ({ ...node, gpus: (node.gpus ?? []).map(normalizeDevice) }))
}

/** 任务分配分页。 */
export async function listGpuAllocations(
  params: PageParams & { runtimeType?: string; status?: string }
): Promise<PageResult<GpuAllocation>> {
  const raw = await api.get<RawPage<GpuAllocation>>('/gpu-allocations', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map((a) => ({ ...a, id: String(a.id) })) }
}

/** 调度事件分页。 */
export async function listGpuEvents(
  params: PageParams & { type?: string; nodeId?: string; q?: string; from?: number; to?: number; archived?: boolean }
): Promise<PageResult<GpuEvent>> {
  const raw = await api.get<RawPage<GpuEvent>>('/gpu-events', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeEvent) }
}

/** 按操作聚合的调度事件分页。 */
export async function listGpuEventGroups(
  params: PageParams & { type?: string; nodeId?: string; q?: string; from?: number; to?: number; archived?: boolean; includeMetrics?: boolean }
): Promise<PageResult<GpuEventGroup>> {
  const raw = await api.get<RawPage<GpuEventGroup>>('/gpu-events/groups', { params })
  const page = toPage(raw)
  return {
    ...page,
    items: page.items.map((group) => ({
      ...group,
      primary: normalizeEvent(group.primary),
      events: (group.events ?? []).map(normalizeEvent)
    }))
  }
}

/** 统一事件 ID 字符串化。 */
function normalizeEvent(event: GpuEvent): GpuEvent {
  return {
    ...event,
    id: String(event.id),
    leaseId: event.leaseId == null ? undefined : String(event.leaseId),
    allocationId: event.allocationId == null ? undefined : String(event.allocationId)
  }
}

/** 单个租约详情。 */
export async function getGpuLease(id: string): Promise<GpuLease> {
  return normalizeLease(await api.get<GpuLease>(`/gpu-leases/${id}`))
}

/** 租约闭环时间线。 */
export async function getGpuLeaseTimeline(id: string): Promise<GpuEvent[]> {
  const raw = await api.get<Array<GpuEvent & { id: string | number; leaseId?: string | number; allocationId?: string | number }>>(
    `/gpu-leases/${id}/timeline`)
  return (raw ?? []).map((e) => ({
    ...e,
    id: String(e.id),
    leaseId: e.leaseId == null ? undefined : String(e.leaseId),
    allocationId: e.allocationId == null ? undefined : String(e.allocationId)
  }))
}

/** 取消排队中的租约。 */
export async function cancelGpuLease(id: string, reason = 'cancelled by admin'): Promise<void> {
  await api.post(`/gpu-leases/${id}/cancel`, { reason })
}

/** 批量确认清理孤儿租约。 */
export async function ackGpuLeases(ids: string[], reason: string): Promise<number> {
  return api.post<number>('/gpu-leases/ack-orphans', { ids, reason })
}

/** GPU 策略。 */
export interface GpuPolicy {
  id?: string
  tenantId?: string
  scope: string
  scopeKey?: string
  idleTtlSeconds: number
  wakeOnRequest: boolean
  maxConcurrentWakeups: number
  unfreeTraining: boolean
  updatedAt?: string
}

/** 手动释放显存。 */
export async function releaseGpuAllocation(id: string): Promise<GpuAllocation> {
  const raw = await api.post<GpuAllocation>(`/gpu-allocations/${id}/release`)
  return { ...raw, id: String(raw.id) }
}

/** 终止指定 GPU 上的进程（需 gpu:kill 权限）。 */
export async function killGpuProcess(
  nodeId: string, deviceIndex: number, pids: number[], signal: 'TERM' | 'KILL' = 'TERM'
): Promise<boolean> {
  return api.post<boolean>('/gpu/kill-process', { nodeId, deviceIndex, pids, signal })
}

/** cold 任务 ID 集合（已释放且原因为空闲超时卸载）。 */
export async function getColdTaskIds(): Promise<Set<string>> {
  const res = await listGpuAllocations({ page: 1, size: 200, status: 'released' })
  return new Set(
    res.items.filter((a) => a.reason === 'idle_ttl' && a.taskId).map((a) => String(a.taskId))
  )
}

/** 查询全部 GPU 策略。 */
export async function getGpuPolicies(): Promise<GpuPolicy[]> {
  return api.get<GpuPolicy[]>('/gpu-policies')
}

/** 查询生效策略。 */
export async function getGpuPolicy(scope: string, scopeKey?: string): Promise<GpuPolicy> {
  const raw = await api.get<GpuPolicy>(`/gpu-policies/${scope}`, { params: { scopeKey } })
  return { ...raw, id: raw.id == null ? undefined : String(raw.id) }
}

/** 更新 GPU 策略。 */
export async function updateGpuPolicy(
  scope: string,
  body: { scopeKey?: string; idleTtlSeconds: number; wakeOnRequest?: boolean; maxConcurrentWakeups?: number; unfreeTraining?: boolean }
): Promise<GpuPolicy> {
  const raw = await api.put<GpuPolicy>(`/gpu-policies/${scope}`, body)
  return { ...raw, id: raw.id == null ? undefined : String(raw.id) }
}

/** 单卡租约/实际/未纳管统计。 */
export interface GpuUsageDevice {
  nodeId: string
  hostname?: string
  deviceIndex: number
  state?: string
  totalBytes: number
  actualUsedBytes: number
  leasedBytes: number
  unmanagedBytes: number
  allowanceBytes?: number
  activeLeaseCount: number
}

/** 未纳管进程/容器。 */
export interface GpuUnmanaged {
  nodeId: string
  hostname?: string
  deviceIndex: number
  containerName?: string
  componentId?: string
  taskId?: string
  runtimeType?: string
  pids: number[]
  vramUsedBytes?: number
  reason: string
  managedStatus?: 'UNMANAGED' | 'RESIDENT_UNLEASED'
  knownWorker?: string
  suggestedAction?: string
}

/** GPU 租约/实际/未纳管总览。 */
export interface GpuUsage {
  totalBytes: number
  actualUsedBytes: number
  leasedBytes: number
  unmanagedBytes: number
  devices: GpuUsageDevice[]
  unmanaged: GpuUnmanaged[]
}


/** GPU 可观测性租约统计。 */
export interface GpuObservabilityLeases {
  queued: number
  reserved: number
  running: number
  releasing: number
  orphaned: number
  total: number
}

/** GPU 可观测性缓存统计。 */
export interface GpuObservabilityCache {
  hits: number
  misses: number
  evictions: number
  hitRate: number
}

/** GPU worker 快照。 */
export interface GpuWorkerStats {
  nodeId: string
  workerId?: string
  residentEndpoints: number
  cacheHits: number
  cacheMisses: number
  cacheEvictions: number
  idleUnloads: number
  guardUnloads: number
  updatedAt?: string
}

/** GPU 可观测性总览（事件窗口默认 24h）。 */
export interface GpuObservability {
  from: string
  to: string
  leases: GpuObservabilityLeases
  cache: GpuObservabilityCache
  idleUnloads: number
  guardUnloads: number
  cacheEvictions: number
  observedMismatches: number
  workers: GpuWorkerStats[]
}

/** 查询 GPU 可观测性总览。 */
export async function getGpuObservability(windowHours = 24): Promise<GpuObservability> {
  return api.get<GpuObservability>('/gpu-observability', { params: { windowHours } })
}

/** GPU 租约。 */
/** GPU 任务上下文摘要。 */
export interface GpuTaskContext {
  kind: string
  title: string
  subtitle?: string
  phase?: string
  progress?: number
  startedAt?: string
  updatedAt?: string
  refUrl?: string
  facts?: Record<string, string>
  actualVramMb?: number
  peakVramMb?: number
  finishedAt?: string
}

export interface GpuLease {
  id: string
  taskId: string
  workerId: string
  runtimeType: string
  nodeId?: string
  deviceIndex: number
  requiredMb: number
  priority: number
  state: string
  leaseType?: string
  observedMb?: number
  releaseBaselineMb?: number
  expiresAt?: string
  heartbeatAt?: string
  queuedAt?: string
  releaseRequestedAt?: string
  lastVerifiedAt?: string
  orphanedAt?: string
  ownerPid?: number
  containerId?: string
  /** 任务实际占用（MiB）；未知为空。 */
  actualMb?: number
  /** 设备实际占用（MiB）。 */
  deviceUsedMb?: number
  /** 设备总显存（MiB）。 */
  deviceTotalMb?: number
  /** 租约创建时间。 */
  createdAt?: string
  /** 节点主机名。 */
  nodeHostname?: string
  /** 租约语义：task/residency/worker_base。 */
  leaseKind?: string
  /** 实际占用来源：task_context/allocation/not_applicable/unreported。 */
  actualSource?: string
  /** 实际占用最近上报时间。 */
  actualReportedAt?: string
  /** 租约结束时间。 */
  releasedAt?: string
  /** 当前任务上下文，可空。 */
  taskContext?: GpuTaskContext
}

/** 租约/实际/未纳管总览。 */
export async function getGpuUsage(): Promise<GpuUsage> {
  const raw = await api.get<GpuUsage>('/gpu-usage')
  return {
    ...raw,
    devices: (raw.devices ?? []).map((item) => ({ ...item, nodeId: String(item.nodeId) })),
    unmanaged: (raw.unmanaged ?? []).map((item) => ({
      ...item,
      nodeId: String(item.nodeId),
      pids: (item.pids ?? []).map((pid) => Number(pid))
    }))
  }
}

/** 未纳管进程/容器；服务端按 q 过滤。 */
export async function listGpuUnmanaged(q = ''): Promise<GpuUnmanaged[]> {
  const raw = await api.get<GpuUnmanaged[]>('/gpu-usage/unmanaged', { params: { q } })
  return (raw ?? []).map((item) => ({
    ...item,
    nodeId: String(item.nodeId),
    pids: (item.pids ?? []).map((pid) => Number(pid))
  }))
}

/** 租约/队列列表；state=ACTIVE 返回活跃、队列、释放中、孤儿。 */
export async function listGpuLeases(
  params: { state?: string; limit?: number } = {}
): Promise<GpuLease[]> {
  const raw = await api.get<GpuLease[]>('/gpu-leases', { params })
  return (raw ?? []).map(normalizeLease)
}

/** 服务端搜索租约（分页）。 */
export async function searchGpuLeases(
  params: { state?: string; q?: string; page?: number; size?: number } = {}
): Promise<PageResult<GpuLease>> {
  const raw = await api.get<RawPage<GpuLease>>('/gpu-leases/page', { params })
  const page = toPage(raw)
  return { ...page, items: page.items.map(normalizeLease) }
}

/** 租约数值字段统一转 number：后端 boxed Long 会序列化为字符串。 */
function normalizeLease(raw: GpuLease): GpuLease {
  const num = (value?: number | string | null): number | undefined =>
    value == null ? undefined : Number(value)
  return {
    ...raw,
    id: String(raw.id),
    nodeId: raw.nodeId == null ? undefined : String(raw.nodeId),
    requiredMb: Number(raw.requiredMb),
    priority: Number(raw.priority),
    observedMb: num(raw.observedMb as number | string | undefined),
    releaseBaselineMb: num(raw.releaseBaselineMb as number | string | undefined),
    ownerPid: num(raw.ownerPid as number | string | undefined),
    actualMb: num(raw.actualMb as number | string | undefined),
    deviceUsedMb: num(raw.deviceUsedMb as number | string | undefined),
    deviceTotalMb: num(raw.deviceTotalMb as number | string | undefined),
    taskContext: raw.taskContext == null ? undefined : {
      ...raw.taskContext,
      progress: num(raw.taskContext.progress as number | string | undefined),
      actualVramMb: num(raw.taskContext.actualVramMb as number | string | undefined),
      peakVramMb: num(raw.taskContext.peakVramMb as number | string | undefined)
    }
  }
}

/** break-glass 窗口。 */
export interface GpuBreakGlass {
  id: string
  tenantId?: string
  actor: string
  reason: string
  budgetMb: number
  usedMb: number
  expiresAt: string
  revokedAt?: string
  createdAt: string
  active: boolean
}

/** 当前有效 break-glass 窗口；无窗口返回 null。 */
export async function getGpuBreakGlass(): Promise<GpuBreakGlass | null> {
  const raw = await api.get<GpuBreakGlass | null>('/gpu-break-glass')
  return raw == null ? null : { ...raw, id: String(raw.id), tenantId: raw.tenantId == null ? undefined : String(raw.tenantId) }
}

/** 开启 break-glass（最多 15 分钟）。 */
export async function openGpuBreakGlass(
  body: { reason: string; budgetMb: number; durationSeconds: number }
): Promise<GpuBreakGlass> {
  const raw = await api.post<GpuBreakGlass>('/gpu-break-glass', body)
  return { ...raw, id: String(raw.id), tenantId: raw.tenantId == null ? undefined : String(raw.tenantId) }
}

/** 提前关闭 break-glass。 */
export async function closeGpuBreakGlass(reason = 'manual'): Promise<void> {
  await api.delete('/gpu-break-glass', { params: { reason } })
}

/** 管理员确认清理孤儿租约。 */
export async function ackGpuLease(id: string, reason: string): Promise<void> {
  await api.post(`/gpu-leases/${id}/ack`, { reason })
}

/** 设置设备级未纳管基线；allowanceMb=0 表示清除。 */
export async function setGpuAllowance(
  nodeId: string, deviceIndex: number, allowanceMb: number, reason: string
): Promise<void> {
  await api.put(`/gpu-devices/${encodeURIComponent(nodeId)}/${deviceIndex}/unmanaged-allowance`, {
    allowanceMb: Math.max(0, Math.floor(allowanceMb)),
    reason
  })
}
