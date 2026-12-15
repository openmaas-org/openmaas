<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
import { computed, onMounted, ref, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  PhArrowsClockwise, PhBroom, PhCheckCircle, PhCircle, PhClock, PhEye, PhListBullets,
  PhMinusCircle, PhPause, PhPlay, PhPlus, PhQuestion, PhRecycle, PhSquaresFour,
  PhSpinnerGap, PhStop, PhTrash, PhWarningCircle, PhXCircle
} from '@phosphor-icons/vue'
import {
  ConfirmDialog,
  DataTable,
  FilterDropdown,
  InfoHint,
  PageHeader,
  PaginationBar,
  RefreshControl,
  SearchInput,
  StatusTag
} from '@/components/common'
import {
  batchComponents,
  batchRemoveComponents,
  cleanupComponents,
  componentAction,
  getComponentMetrics,
  listComponentsPage,
  listComponentRoleSummary,
  listComponentRoles,
  previewComponentCleanup,
  pruneComponents,
  removeComponent,
  type CleanupPreview,
  type ComponentBatchResult,
  type ComponentRole,
  type ComponentRoleSummary
} from '@/api/components'
import { listNodes, type Node, type NodeComponent } from '@/api/nodes'
import DeployComponentDialog from '@/components/nodes/DeployComponentDialog.vue'
import { useToast } from '@/composables/useToast'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { usePageSize } from '@/composables/usePageSize'
import { useLocale } from '@/composables/useLocale'
import { useAppStore } from '@/stores/app'
import { tt } from '@/utils/i18nText'
import { roleIcon, roleLabel, roleTone } from '@/utils/componentRole'
import { useQueryState } from '@/composables/useQueryState'
import type { ColumnDef } from '@/types/ui'

type Kind = 'service' | 'job'
type BatchAction = 'start' | 'stop' | 'restart' | 'uninstall' | 'remove'

const router = useRouter()
const route = useRoute()
const toast = useToast()
const appStore = useAppStore()
const { formatDate, formatBytes } = useLocale()

const rows = ref<NodeComponent[]>([])
const loading = ref(false)
const page = ref(1)
const { size } = usePageSize('components', 10)
const total = ref(0)
const deployVisible = ref(false)
const viewMode = ref<'list' | 'role'>('list')
const kind = ref<Kind>('service')
const roleFilter = ref('')
const keyword = ref('')
const nodeFilter = ref('')
const statusFilter = ref('')
const archivedFilter = ref<'active' | 'archived' | 'all'>('active')
const removeTarget = ref<NodeComponent | null>(null)
const removeVisible = ref(false)
const selected = ref<Array<string | number>>([])
const batchVisible = ref(false)
const batchResults = ref<Array<ComponentBatchResult & { name?: string }>>([])
const batchPending = ref<{ action: BatchAction; ids: string[] } | null>(null)
const cleanupPending = ref<CleanupPreview | null>(null)
const cleanupVisible = ref(false)
const prunePending = ref<{ ids: string[]; nodes: string[] } | null>(null)
const roleSummary = ref<ComponentRoleSummary[]>([])
const roles = ref<ComponentRole[]>([])
const nodes = ref<Node[]>([])
const metricsMap = ref<Record<string, { cpuPercent: number; memPercent: number }>>({})
const metricsCache: Record<string, { cpuPercent: number; memPercent: number; at: number }> = {}
let metricsRunning = false

const { sync: syncQuery } = useQueryState(
  { viewMode, page, size, kind, nodeFilter, roleFilter, statusFilter, archivedFilter },
  {
    viewMode: 'list',
    page: 1,
    size: 10,
    kind: 'service',
    nodeFilter: '',
    roleFilter: '',
    statusFilter: '',
    archivedFilter: 'active'
  }
)

const columns: ColumnDef<NodeComponent>[] = [
  { key: 'name', label: tt('node.comp.name', '实例名'), width: 190 },
  { key: 'status', label: tt('common.status', '状态'), width: 132, align: 'center' },
  { key: 'nodeId', label: tt('node.col.node', '节点'), width: 119 },
  { key: 'role', label: tt('node.comp.role', '组件类型'), width: 140 },
  { key: 'imageRef', label: tt('node.comp.image', '镜像'), width: 192 },
  { key: 'resources', label: tt('node.comp.reserve', '资源预留'), width: 130 },
  { key: 'updatedAt', label: tt('common.updatedAt', '更新时间'), width: 140, align: 'center', formatter: (v) => (v ? formatDate(String(v)) : '—') },
  { key: 'actions', label: tt('common.actions', '操作'), width: 224, fixed: 'right', align: 'right' }
]

const roleColumns: ColumnDef<ComponentRoleSummary>[] = [
  { key: 'role', label: tt('node.comp.role', '角色'), width: 260 },
  { key: 'total', label: tt('node.total', '总数'), width: 90, align: 'center' },
  { key: 'running', label: tt('node.running', '运行中'), width: 100, align: 'center' },
  { key: 'stopped', label: tt('node.stopped', '已停止'), width: 100, align: 'center' },
  { key: 'failed', label: tt('node.failed', '失败'), width: 90, align: 'center' },
  { key: 'unknown', label: tt('node.unknown', '未知/离线'), width: 110, align: 'center' }
]

const NODE_STATUS_META: Record<string, { label: string; tone: string; icon: Component }> = {
  online: { label: tt('node.status.online', '在线'), tone: 'success', icon: PhCheckCircle },
  offline: { label: tt('node.status.offline', '离线'), tone: 'neutral', icon: PhXCircle },
  disabled: { label: tt('node.status.disabled', '已禁用'), tone: 'warning', icon: PhPause },
  decommissioning: { label: tt('node.status.decommissioning', '移除中'), tone: 'warning', icon: PhSpinnerGap },
  decommissioned: { label: tt('node.status.decommissioned', '已移除'), tone: 'neutral', icon: PhMinusCircle },
  unknown: { label: tt('node.unknown', '未知/离线'), tone: 'neutral', icon: PhQuestion }
}

const COMPONENT_STATUS_META: Record<string, { label: string; tone: string; icon: Component }> = {
  pending: { label: tt('node.pending', '等待部署'), tone: 'neutral', icon: PhClock },
  deploying: { label: tt('node.deploying', '部署中'), tone: 'warning', icon: PhSpinnerGap },
  running: { label: tt('node.running', '运行中'), tone: 'success', icon: PhCheckCircle },
  stopping: { label: tt('node.stopping', '停止中'), tone: 'warning', icon: PhSpinnerGap },
  stopped: { label: tt('node.stopped', '已停止'), tone: 'neutral', icon: PhCircle },
  failed: { label: tt('node.failed', '失败'), tone: 'danger', icon: PhWarningCircle },
  unknown: { label: tt('node.unknown', '未知/离线'), tone: 'neutral', icon: PhQuestion },
  removed: { label: tt('node.removed', '已移除'), tone: 'neutral', icon: PhXCircle }
}

const roleMap = computed(() => new Map(roles.value.map((item) => [item.role, item])))
const isZh = computed(() => appStore.locale.startsWith('zh'))
const ROLE_CANONICAL: Record<string, string> = {
  scanner: 'image-scanner',
  clamd: 'security-clamd',
  provenance: 'model-provenance',
  'inference-worker': 'model-inference-worker'
}

function roleName(role?: string): string {
  if (!role) return '—'
  const canonical = ROLE_CANONICAL[role] || role
  const item = roleMap.value.get(canonical)
  if (!item) return roleLabel(canonical)
  return isZh.value ? (item.nameZh || item.nameEn || canonical) : (item.nameEn || item.nameZh || canonical)
}

function roleDescription(role?: string): string {
  const canonical = role ? ROLE_CANONICAL[role] || role : ''
  return canonical ? (roleMap.value.get(canonical)?.description || '') : ''
}

function roleGroupName(item: { groupCode?: string; groupNameZh?: string; groupNameEn?: string }): string {
  if (item.groupCode === 'other' || !item.groupCode) {
    return tt('components.unregisteredOther', '未登记/其他')
  }
  return isZh.value ? (item.groupNameZh || item.groupNameEn || item.groupCode)
    : (item.groupNameEn || item.groupNameZh || item.groupCode)
}

const roleSummarySorted = computed(() => [...roleSummary.value].sort((a, b) => {
  const left = roleMap.value.get(a.role)
  const right = roleMap.value.get(b.role)
  return (left?.groupOrder ?? 900) - (right?.groupOrder ?? 900)
    || (left?.order ?? 999) - (right?.order ?? 999)
    || a.role.localeCompare(b.role)
}))

const roleOptions = computed(() => {
  const values = new Map<string, ComponentRole>()
  roles.value.forEach((item) => values.set(item.role, item))
  roleSummary.value.forEach((item) => {
    if (!values.has(item.role)) values.set(item.role, item)
  })
  return [
    { value: '', label: tt('node.allTypes', '全部组件类型'), description: '' },
    ...Array.from(values.values()).map((item) => ({
      value: item.role,
      label: `${roleName(item.role)} (${item.role})`,
      description: item.description || '',
      meta: item.required ? tt('node.requiredComponent', '内置必装') : '',
      icon: roleIcon(item.role),
      tone: roleTone(item.role),
      group: roleGroupName(item)
    }))
  ]
})

function nodeMeta(node: Node): string {
  const status = NODE_STATUS_META[node.status]?.label || node.status
  return [
    status,
    node.ipAddress,
    node.architecture,
    node.gpuCount ? `GPU ${node.gpuCount}` : ''
  ].filter(Boolean).join(' · ')
}

const nodeOptions = computed(() => {
  const known = new Map(nodes.value.map((node) => [node.nodeId, node]))
  const extra = rows.value
    .filter((row) => !known.has(row.nodeId))
    .map((row) => ({
      nodeId: row.nodeId,
      hostname: row.nodeHostname || row.nodeId,
      status: row.nodeStatus || 'unknown',
      ipAddress: '',
      architecture: row.nodeArchitecture,
      gpuCount: 0
    } as unknown as Node))
  const all = [...nodes.value, ...extra]
  all.sort((a, b) => {
    const rank = (s?: string): number => s === 'online' ? 0 : s === 'offline' ? 1 : 2
    return rank(a.status) - rank(b.status) || (a.hostname || a.nodeId).localeCompare(b.hostname || b.nodeId)
  })
  return [
    { value: '', label: tt('node.allNodes', '全部节点'), description: '' },
    ...all.map((node) => ({
      value: node.nodeId,
      label: node.hostname || node.nodeId,
      description: nodeMeta(node),
      meta: node.nodeId,
      icon: NODE_STATUS_META[node.status]?.icon || PhQuestion,
      tone: NODE_STATUS_META[node.status]?.tone || 'neutral'
    }))
  ]
})

const statusOptions = [
  { value: '', label: tt('common.all', '全部状态'), icon: PhCircle, tone: 'neutral' },
  ...Object.entries(COMPONENT_STATUS_META).map(([value, meta]) => ({
    value, label: meta.label, icon: meta.icon, tone: meta.tone
  }))
]

const archivedOptions = [
  { value: 'active', label: tt('node.archiveActive', '活跃作业'), icon: PhCircle, tone: 'success' },
  { value: 'archived', label: tt('node.archiveArchived', '已归档'), icon: PhClock, tone: 'neutral' },
  { value: 'all', label: tt('node.archiveAll', '全部作业'), icon: PhListBullets, tone: 'neutral' }
]

const selectedRows = computed(() => rows.value.filter((row) => selected.value.map(String).includes(row.componentId)))

function can(row: NodeComponent, action: string): boolean {
  return Boolean(row.allowedActions?.includes(action))
}

function isJob(row: NodeComponent): boolean {
  return row.kind === 'job'
}

function rowRoleName(row: NodeComponent): string {
  return isJob(row) ? tt('node.tab.jobs', '作业容器') : roleName(row.role)
}


const auto = useAutoRefresh({
  key: 'components',
  fetch: (silent, manual) => refresh(silent, manual),
  defaultInterval: 10
})
let lastSilent = false

const componentsList = useResourceList<NodeComponent>({
  namespace: 'components:v2',
  keyParts: () => `${kind.value}|${archivedFilter.value}|${page.value}|${size.value}|${keyword.value}|${nodeFilter.value}|${roleFilter.value}|${statusFilter.value}`,
  fetch: async () => {
    const res = await listComponentsPage({
      page: page.value,
      size: size.value,
      keyword: keyword.value || undefined,
      role: roleFilter.value || undefined,
      nodeId: nodeFilter.value || undefined,
      status: statusFilter.value || undefined,
      kind: kind.value,
      archived: kind.value === 'job' ? archivedFilter.value : undefined
    })
    return { items: res.items, total: res.total }
  },
  apply: (items, totalCount) => {
    rows.value = items
    total.value = totalCount
    void loadMetrics()
    void loadRoleSummary()
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (value) => {
    loading.value = value
  },
  onError: (error) => {
    if (lastSilent) {
      if (import.meta.env.DEV) console.warn('[Polling] component fetch failed:', error)
    } else {
      toast.error((error as Error).message)
    }
  }
})

async function refresh(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await componentsList.refresh(silent, manual)
}

async function loadRoleSummary(): Promise<void> {
  try {
    roleSummary.value = await listComponentRoleSummary({
      keyword: keyword.value || undefined,
      role: roleFilter.value || undefined,
      nodeId: nodeFilter.value || undefined,
      status: statusFilter.value || undefined,
      kind: kind.value,
      archived: kind.value === 'job' ? archivedFilter.value : undefined
    })
  } catch {
    // 聚合失败不阻塞列表
  }
}

async function loadMetrics(): Promise<void> {
  if (metricsRunning) return
  metricsRunning = true
  try {
    const now = Date.now()
    const pending = rows.value
      .filter((row) => row.status === 'running')
      .filter((row) => { const cached = metricsCache[row.componentId]; return !cached || now - cached.at > 5000 })
      .slice(0, 16)
    const queue = [...pending]
    const workers = Array.from({ length: 4 }, async () => {
      while (queue.length) {
        const row = queue.shift()
        if (!row) break
        try {
          const metric = await getComponentMetrics(row.componentId)
          const data = { cpuPercent: metric.cpuPercent, memPercent: metric.memPercent, at: Date.now() }
          metricsCache[row.componentId] = data
          metricsMap.value = { ...metricsMap.value, [row.componentId]: data }
        } catch {
          // 指标失败不影响列表
        }
      }
    })
    await Promise.all(workers)
  } finally {
    metricsRunning = false
  }
}

function shortDateTime(iso?: string): string {
  if (!iso) return '—'
  const date = new Date(iso)
  const pad = (n: number): string => String(n).padStart(2, '0')
  if (Number.isNaN(date.getTime())) return String(iso).replace('T', ' ').slice(0, 19)
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function shortImage(row: NodeComponent): string {
  const ref = row.imageRef || `${row.image || ''}:${row.tag || ''}`
  const base = ref.split('/').pop() || ref
  return base.length > 28 ? base.slice(0, 28) + '…' : base
}

function resourceText(row: NodeComponent): string {
  const r = row.resources || {}
  const parts: string[] = []
  if (r.cpu) parts.push(tt('components.cores', '{n} 核', { n: r.cpu }))
  if (r.memory) parts.push(formatBytes(Number(r.memory) * 1024 * 1024))
  if (r.gpuCount) parts.push(`GPU ${r.gpuCount}`)
  return parts.join(' · ') || '—'
}

const runTag = (row: NodeComponent): string => {
  const metric = metricsMap.value[row.componentId]
  return metric ? `CPU ${metric.cpuPercent}% · MEM ${metric.memPercent}%` : ''
}

function resetFilter(): void {
  keyword.value = ''
  nodeFilter.value = ''
  roleFilter.value = ''
  statusFilter.value = ''
  page.value = 1
  selected.value = []
  syncQuery()
  void refresh()
}

function onSearch(): void {
  page.value = 1
  selected.value = []
  void refresh()
}

function onFilter(): void {
  page.value = 1
  selected.value = []
  syncQuery()
  void refresh()
}

function switchKind(next: Kind): void {
  if (kind.value === next) return
  kind.value = next
  if (next === 'service') archivedFilter.value = 'active'
  page.value = 1
  selected.value = []
  syncQuery()
  void refresh()
}

function switchViewTo(next: 'list' | 'role'): void {
  if (viewMode.value === next) return
  viewMode.value = next
  selected.value = []
  syncQuery()
}

function onPage(next: number): void {
  page.value = next
  selected.value = []
  syncQuery()
  void auto.refreshNow()
}

function onSize(next: number): void {
  size.value = next
  page.value = 1
  selected.value = []
  syncQuery()
  void auto.refreshNow()
}

function actionLabel(action: string): string {
  const labels: Record<string, string> = {
    start: tt('node.act.start', '启动'),
    stop: tt('node.act.stop', '停止'),
    restart: tt('node.act.restart', '重启'),
    uninstall: tt('node.act.uninstall', '卸载'),
    remove: tt('node.act.remove', '删除记录')
  }
  return labels[action] || action
}

function eligible(action: string): NodeComponent[] {
  return selectedRows.value.filter((row) => can(row, action))
}

function batchCount(action: string): number {
  return eligible(action).length
}

function askBatch(action: BatchAction): void {
  const targets = eligible(action)
  if (!targets.length) {
    toast.info(tt('node.batchNone', '所选组件没有可执行的项'))
    return
  }
  batchPending.value = { action, ids: targets.map((row) => row.componentId) }
}

async function doBatch(): Promise<void> {
  const pending = batchPending.value
  batchPending.value = null
  if (!pending) return
  try {
    const results = pending.action === 'remove'
      ? await batchRemoveComponents(pending.ids)
      : await batchComponents(pending.action, pending.ids)
    const ok = results.filter((item) => item.success).length
    const names = new Map(selectedRows.value.map((row) => [row.componentId, row.name]))
    batchResults.value = results.map((item) => ({ ...item, name: names.get(item.componentId) }))
    batchVisible.value = true
    toast.success(tt('node.batchDone', '批量完成：成功 {ok} / {total}', {
      ok: String(ok),
      total: String(results.length)
    }))
    selected.value = []
    await refresh(true)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

async function askCleanup(): Promise<void> {
  try {
    const preview = await previewComponentCleanup()
    if (!preview.total) {
      toast.info(tt('node.cleanupEmpty', '没有失败组件需要清理'))
      return
    }
    cleanupPending.value = preview
    cleanupVisible.value = true
  } catch (error) {
    toast.error((error as Error).message)
  }
}

async function doCleanup(): Promise<void> {
  cleanupVisible.value = false
  cleanupPending.value = null
  try {
    const count = await cleanupComponents()
    toast.success(tt('node.cleanupDone', '已清理 {n} 个失败组件', { n: String(count) }))
    await refresh(true)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

function askPrune(): void {
  const targets = selectedRows.value
  if (!targets.length) {
    toast.info(tt('node.pruneSelect', '请选择要回收的组件'))
    return
  }
  const online = targets.filter((row) => row.nodeStatus === 'online')
  if (!online.length) {
    toast.info(tt('node.pruneOffline', '所选组件的节点均不在线'))
    return
  }
  prunePending.value = {
    ids: online.map((row) => row.componentId),
    nodes: Array.from(new Set(online.map((row) => row.nodeHostname || row.nodeId)))
  }
}

async function doPrune(): Promise<void> {
  const pending = prunePending.value
  prunePending.value = null
  if (!pending) return
  try {
    const results = await pruneComponents(pending.ids)
    const ok = results.filter((item) => item.success).length
    toast.success(tt('node.pruneSent', '已通知回收失效容器（{ok}/{total}）', {
      ok: String(ok), total: String(results.length)
    }))
    selected.value = []
    await refresh(true)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

async function act(row: NodeComponent, action: string): Promise<void> {
  try {
    await componentAction(row.componentId, action)
    toast.success(tt('node.actionSent', '已下发指令'))
    await refresh(true)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

function askRemove(row: NodeComponent): void {
  removeTarget.value = row
  removeVisible.value = true
}

async function doRemove(): Promise<void> {
  const row = removeTarget.value
  removeVisible.value = false
  if (!row) return
  try {
    await removeComponent(row.componentId)
    toast.success(tt('node.removed', '已删除'))
    await refresh(true)
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    removeTarget.value = null
  }
}

function selectRole(role: string): void {
  roleFilter.value = role
  viewMode.value = 'list'
  page.value = 1
  syncQuery()
  void refresh()
}

function openDetail(row: NodeComponent): void {
  router.push({ path: `/components/${row.componentId}`, query: route.query })
}

function openNode(row: NodeComponent): void {
  router.push(`/nodes/${row.nodeId}`)
}

function openTraining(row: NodeComponent): void {
  if (!row.jobId) return
  router.push(`/training/${row.jobId}`)
}

const batchConfirmTitle = computed(() => batchPending.value
  ? tt('node.batchConfirmTitle', '{action}所选组件', { action: actionLabel(batchPending.value.action) })
  : '')
const batchConfirmMessage = computed(() => batchPending.value
  ? tt('node.batchConfirm', '确定对 {n} 个组件执行「{action}」？', {
    n: String(batchPending.value.ids.length),
    action: actionLabel(batchPending.value.action)
  })
  : '')
const pruneConfirmMessage = computed(() => prunePending.value
  ? tt('node.pruneConfirm', '将向 {nodes} 下发失效容器回收，确定继续？', {
    nodes: prunePending.value.nodes.join('、')
  })
  : '')

onMounted(async () => {
  try {
    const [nodeList, roleList] = await Promise.all([
      listNodes({ includeDecommissioned: true }),
      listComponentRoles()
    ])
    nodes.value = nodeList
    roles.value = roleList
  } catch {
    // 选项加载失败不阻塞列表
  }
})
</script>

<template>
  <div>
    <PageHeader :title="tt('page.components', '运行组件')" :subtitle="tt('node.componentsSubtitle', '跨节点查看/部署/回收运行时组件')">
      <template #actions>
        <div class="view-switch" role="group" :aria-label="tt('node.viewSwitch', '视图切换')">
          <button class="view-switch__item" :class="{ 'is-active': viewMode === 'list' }" type="button" @click="switchViewTo('list')">
            <PhListBullets :size="15" />{{ tt('node.viewList', '列表') }}
          </button>
          <button class="view-switch__item" :class="{ 'is-active': viewMode === 'role' }" type="button" @click="switchViewTo('role')">
            <PhSquaresFour :size="15" />{{ tt('node.viewByRole', '按角色') }}
          </button>
        </div>
        <button v-if="kind === 'service'" class="btn btn--primary" type="button" @click="deployVisible = true">
          <PhPlus :size="16" weight="bold" />{{ tt('node.deploy', '部署组件') }}
        </button>
        <button v-if="kind === 'service'" class="btn" type="button" :title="tt('node.cleanupHint', '全局清理 failed 服务组件；在线节点卸载，离线节点仅清理记录')" @click="askCleanup">
          <PhBroom :size="15" />{{ tt('node.cleanupFailed', '清理失败组件') }}
        </button>
        <button v-if="kind === 'service'" class="btn" type="button" :disabled="!selected.length" :title="tt('node.reclaimHint', '通知节点回收已退出的孤儿容器，不直接删除组件记录')" @click="askPrune">
          <PhRecycle :size="15" />{{ tt('node.reclaim', '回收孤儿容器') }}
        </button>
        <button v-if="kind === 'job'" class="btn btn--danger" type="button" :disabled="!selected.length" @click="askBatch('remove')">
          <PhTrash :size="15" />{{ tt('node.cleanupJobs', '清理选中作业') }}
        </button>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v) => (auto.enabled.value = v)"
          @update:interval="(v) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <nav class="tabs">
      <button class="tabs__item" :class="{ 'is-active': kind === 'service' }" @click="switchKind('service')">
        {{ tt('node.tab.services', '服务组件') }}
      </button>
      <button class="tabs__item" :class="{ 'is-active': kind === 'job' }" @click="switchKind('job')">
        {{ tt('node.tab.jobs', '作业容器') }}
      </button>
    </nav>

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('node.searchName', '搜索组件名称')" @update:model-value="onSearch" />
      <FilterDropdown v-model="nodeFilter" :options="nodeOptions" :label="tt('node.col.node', '节点')" @update:model-value="onFilter" />
      <FilterDropdown v-model="roleFilter" :options="roleOptions" :label="tt('node.comp.role', '组件类型')" @update:model-value="onFilter" />
      <FilterDropdown v-model="statusFilter" :options="statusOptions" :label="tt('common.status', '状态')" @update:model-value="onFilter" />
      <FilterDropdown v-if="kind === 'job'" v-model="archivedFilter" :options="archivedOptions" :label="tt('node.archive', '归档')" @update:model-value="onFilter" />
      <button class="btn" type="button" @click="resetFilter"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
      <template v-if="viewMode === 'list' && kind === 'service'">
        <button class="btn" type="button" :disabled="!batchCount('start')" @click="askBatch('start')">
          {{ tt('node.batchStart', '批量启动') }} ({{ batchCount('start') }})
        </button>
        <button class="btn" type="button" :disabled="!batchCount('stop')" @click="askBatch('stop')">
          {{ tt('node.batchStop', '批量停止') }} ({{ batchCount('stop') }})
        </button>
        <button class="btn" type="button" :disabled="!batchCount('restart')" @click="askBatch('restart')">
          {{ tt('node.batchRestart', '批量重启') }} ({{ batchCount('restart') }})
        </button>
        <button class="btn btn--danger" type="button" :disabled="!batchCount('uninstall')" @click="askBatch('uninstall')">
          {{ tt('node.batchUninstall', '批量卸载') }} ({{ batchCount('uninstall') }})
        </button>
      </template>
    </div>

    <DataTable
      v-if="viewMode === 'role'"
      :columns="roleColumns"
      :rows="roleSummarySorted"
      :loading="loading"
      :empty-title="tt('node.emptyComponents', '暂无组件')"
      @row-click="(row) => selectRole(row.role)"
    >
      <template #cell-role="{ row }">
        <button class="link role-cell" type="button" @click.stop="selectRole(row.role)">
          <component :is="roleIcon(row.role)" :size="16" :class="`tone-${roleTone(row.role)}`" />
          <span>{{ roleName(row.role) }}</span>
          <span class="role-code">{{ row.role }}</span>
        </button>
      </template>
      <template #cell-running="{ value }"><span class="ok">{{ value }}</span></template>
      <template #cell-failed="{ value }"><span :class="Number(value) ? 'bad' : 'muted'">{{ value }}</span></template>
    </DataTable>

    <DataTable
      v-else
      :columns="columns"
      :rows="rows"
      :loading="loading"
      selectable
      row-key="componentId"
      v-model:selected="selected"
      :empty-title="tt('node.emptyComponents', '暂无组件')"
      :empty-description="kind === 'job' ? tt('node.emptyJobsDesc', '当前无活跃作业；历史作业可在“已归档”中查看') : ''"
    >
      <template #header-resources>
        <span class="header-with-hint">
          {{ tt('node.comp.reserve', '资源预留') }}
          <InfoHint
            :text="tt('node.reserveHint', '资源预留是调度上限，不代表实时占用')"
            :detail="tt('node.reserveHintDetail', '展示 CPU、内存、GPU 预留值；实时 CPU/内存见状态列')"
            placement="bottom"
          />
        </span>
      </template>
      <template #cell-name="{ row }">
        <div class="cell-main" :title="`${row.name} · ${rowRoleName(row)} · ${row.nodeHostname || row.nodeId}`">
          <button class="link cell-main__link" type="button" @click="openDetail(row)">{{ row.name }}</button>
          <span class="cell-sub">{{ rowRoleName(row) }} · {{ row.nodeHostname || row.nodeId }}</span>
        </div>
      </template>
      <template #cell-status="{ row }">
        <div class="cell-stack" :title="row.errorMessage || ''">
          <StatusTag :status="String(row.status)" type="component" />
          <span v-if="runTag(row)" class="muted run-tag">{{ runTag(row) }}</span>
          <span v-if="row.nodeStatus && row.nodeStatus !== 'online'" class="offline-tag">
            {{ tt('node.nodeOffline', '节点离线') }}
          </span>
          <span v-if="row.archivedAt" class="archived-tag">
            {{ tt('node.archived', '已归档') }}
          </span>
        </div>
      </template>
      <template #cell-nodeId="{ row }">
        <div class="cell-stack">
          <button class="link" type="button" @click="openNode(row)">{{ row.nodeHostname || row.nodeId }}</button>
          <span v-if="row.nodeArchitecture" class="arch">{{ row.nodeArchitecture }}</span>
        </div>
      </template>
      <template #cell-role="{ row }">
        <span class="role-cell" :title="isJob(row) ? rowRoleName(row) : roleDescription(row.role)">
          <component :is="roleIcon(row.role)" :size="16" :class="`tone-${roleTone(row.role)}`" />
          {{ rowRoleName(row) }}
        </span>
      </template>
      <template #cell-imageRef="{ row }"><span class="mono muted" :title="row.imageRef || ''">{{ shortImage(row) }}</span></template>
      <template #cell-resources="{ row }"><span class="resource-text">{{ resourceText(row) }}</span></template>
      <template #cell-updatedAt="{ row }">
        <span class="cell-time">{{ shortDateTime(row.updatedAt) }}</span>
      </template>
      <template #cell-actions="{ row }">
        <div class="row-actions">
          <button class="link link--muted" type="button" @click="openDetail(row)">
            <PhEye :size="14" /> {{ tt('common.detail', '详情') }}
          </button>
          <span class="actions-sep" aria-hidden="true"></span>
          <template v-if="isJob(row)">
            <button v-if="row.jobId" class="link link--muted" type="button" @click="openTraining(row)">
              {{ tt('node.trainingJob', '训练任务') }}
            </button>
          </template>
          <template v-else>
            <button v-if="can(row, 'start')" class="link link--primary" type="button" @click="act(row, 'start')">
              <PhPlay :size="14" /> {{ tt('node.act.start', '启动') }}
            </button>
            <button v-if="can(row, 'restart')" class="link link--muted" type="button" @click="act(row, 'restart')">
              <PhArrowsClockwise :size="14" /> {{ tt('node.act.restart', '重启') }}
            </button>
            <button v-if="can(row, 'stop')" class="link link--muted" type="button" @click="act(row, 'stop')">
              <PhStop :size="14" /> {{ tt('node.act.stop', '停止') }}
            </button>
          </template>
          <span v-if="can(row, 'remove')" class="actions-sep" aria-hidden="true"></span>
          <button v-if="can(row, 'remove')" class="link link--danger" type="button" @click="askRemove(row)">
            <PhTrash :size="14" /> {{ tt('common.delete', '删除') }}
          </button>
        </div>
      </template>
    </DataTable>
    <PaginationBar v-if="viewMode === 'list'" :total="total" :page="page" :size="size"
      @update:page="onPage" @update:size="onSize" />

    <DeployComponentDialog v-model:visible="deployVisible" @deployed="() => refresh(true)" />

    <Teleport to="body">
      <div v-if="batchVisible" class="dialog-overlay" @mousedown.self="batchVisible = false">
        <div class="dialog-box">
          <h3 class="dialog-title">{{ tt('node.batchResult', '批量操作结果') }}</h3>
          <table class="tbl">
            <thead><tr><th>{{ tt('node.comp.name', '实例名') }}</th><th>{{ tt('common.status', '状态') }}</th><th>{{ tt('node.result', '结果') }}</th></tr></thead>
            <tbody>
              <tr v-for="r in batchResults" :key="r.componentId">
                <td>{{ r.name || r.componentId }}</td>
                <td>{{ r.status || '—' }}</td>
                <td><span :class="r.success ? 'ok' : 'bad'">{{ r.success ? tt('node.ok', '成功') : (r.message || tt('node.failed', '失败')) }}</span></td>
              </tr>
            </tbody>
          </table>
          <div class="dialog-actions"><button class="btn btn--primary" type="button" @click="batchVisible = false">{{ tt('common.close', '关闭') }}</button></div>
        </div>
      </div>
    </Teleport>
  </div>

  <ConfirmDialog v-model:visible="removeVisible" :title="tt('common.delete', '删除')"
    :message="tt('node.deleteConfirm', '确定删除组件「{name}」？将卸载容器并删除记录。', { name: removeTarget?.name || '' })"
    danger @confirm="doRemove" @cancel="removeTarget = null" />
  <ConfirmDialog :visible="!!batchPending" :title="batchConfirmTitle" :message="batchConfirmMessage"
    danger @confirm="doBatch" @cancel="batchPending = null" />
  <ConfirmDialog :visible="cleanupVisible"
    :title="tt('node.cleanupFailed', '清理失败组件')"
    :message="tt('node.cleanupConfirm', '将清理 {n} 个失败组件（在线 {online} / 离线 {offline}）。离线节点仅清理记录。确定继续？', {
      n: String(cleanupPending?.total || 0),
      online: String(cleanupPending?.online || 0),
      offline: String(cleanupPending?.offline || 0)
    })"
    danger @confirm="doCleanup" @cancel="cleanupVisible = false; cleanupPending = null" />
  <ConfirmDialog :visible="!!prunePending"
    :title="tt('node.reclaim', '回收失效')"
    :message="pruneConfirmMessage"
    danger @confirm="doPrune" @cancel="prunePending = null" />
</template>

<style scoped>
.tabs { display: flex; gap: var(--space-1); margin-bottom: var(--space-3); border-bottom: 1px solid var(--border); }
.tabs__item { border: none; background: transparent; color: var(--text-secondary); padding: var(--space-2) var(--space-3); cursor: pointer; border-bottom: 2px solid transparent; }
.tabs__item.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); }
.view-switch { display: inline-flex; border: 1px solid var(--border); border-radius: var(--radius-md); overflow: hidden; }
.view-switch__item { display: inline-flex; align-items: center; gap: 5px; border: none; background: var(--bg-surface); color: var(--text-secondary); height: var(--control-height); padding: 0 var(--space-3); cursor: pointer; }
.view-switch__item + .view-switch__item { border-inline-start: 1px solid var(--border); }
.view-switch__item.is-active { background: var(--color-primary-soft); color: var(--color-primary); }
.toolbar { display: flex; gap: var(--space-2); margin-bottom: var(--space-3); flex-wrap: wrap; align-items: center; }
.toolbar-sep { width: 1px; height: 18px; background: var(--border); }
.header-with-hint { display: inline-flex; align-items: center; gap: 2px; }
.resource-text { font-size: var(--fs-small); color: var(--text-secondary); }
.cell-time { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
.row-actions { display: inline-flex; align-items: center; justify-content: flex-end; gap: var(--space-2); flex-wrap: nowrap; white-space: nowrap; }
.row-actions .link { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); }
.row-actions .link svg { width: 13px; height: 13px; }
.actions-sep { width: 1px; height: 14px; background: var(--border); }
:deep(.data-table__table tbody td) { font-size: 13px; }
:deep(.data-table__table th:last-child),
:deep(.data-table__table td:last-child) { padding-inline-end: var(--space-2); }
.cell-stack { display: block; width: 100%; white-space: normal; }
.cell-stack > * { display: block; }
.cell-stack .link { display: block; text-align: left; }
.role-cell { display: inline-flex; align-items: center; gap: 6px; }
.role-code { font-family: var(--font-mono, monospace); font-size: 11px; color: var(--text-tertiary); }
.arch { display: table; margin-top: 2px; padding: 0 6px; border: 1px solid var(--border); border-radius: 999px; font-size: 12px; color: var(--text-secondary); }
.run-tag { display: block; margin-top: 2px; font-size: 10px; }
.offline-tag { margin-top: 2px; font-size: 10px; color: var(--color-warning, #b7791f); }
.archived-tag { margin-top: 2px; font-size: 10px; color: var(--text-tertiary); }
.tone-success { color: var(--color-success); }
.tone-warning { color: var(--color-warning); }
.tone-danger { color: var(--color-danger); }
.tone-info { color: var(--color-info); }
.tone-primary { color: var(--color-primary); }
.tone-neutral { color: var(--text-secondary); }
.cell-main { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.cell-main__link { text-align: start; padding: 0; }
.cell-sub { font-size: var(--fs-small); color: var(--text-tertiary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mono { font-family: var(--font-mono, monospace); }
.ok { color: var(--color-success); }
.bad { color: var(--color-danger); }
.muted { color: var(--text-secondary); }
.dialog-overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: rgba(0,0,0,0.4); }
.dialog-box { width: min(720px, 92vw); max-height: 80vh; overflow: auto; background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); }
.dialog-title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl th, .tbl td { text-align: left; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); }
.dialog-actions { display: flex; justify-content: flex-end; margin-top: var(--space-3); }
</style>
