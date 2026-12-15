<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * NodesView 计算节点（M3）：节点列表 / 组件列表 / 一键接入。
 *
 * 数据来源：node-service（/api/v1/nodes、/api/v1/components）。
 */
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhDotsThreeVertical } from '@phosphor-icons/vue'
import { DataTable, DropdownMenu, InfoHint, PageHeader, PaginationBar, RefreshControl, SearchInput, StatusTag } from '@/components/common'
import DeployComponentDialog from '@/components/nodes/DeployComponentDialog.vue'
import { decommissionNode, getJoinCommand, listAllNodes, listNodesPage, purgeNode, renameNode, setNodeStatus, type AgentArtifactRef, type JoinCommand, type Node, type NodeComponent, type RuntimeNode } from '@/api/nodes'
import { componentAction, listComponentsPage } from '@/api/components'
import { useToast } from '@/composables/useToast'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { usePageSize } from '@/composables/usePageSize'
import { useQueryState } from '@/composables/useQueryState'
import { useLocale } from '@/composables/useLocale'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'

const router = useRouter()
const route = useRoute()
const toast = useToast()
const { formatRelative } = useLocale()

const tab = ref<'nodes' | 'components' | 'runtime' | 'join'>('nodes')
const nodes = ref<Node[]>([])
const components = ref<NodeComponent[]>([])
const runtimeNodes = ref<RuntimeNode[]>([])
const runtimeLoading = ref(false)
const loading = ref(false)
const keyword = ref('')
const statusFilter = ref<string | number | null>(null)
const showRemoved = ref(false)
const page = ref(1)
const { size } = usePageSize('nodes', 10)
const total = ref(0)
const compPage = ref(1)
const { size: compSize } = usePageSize('nodes.components', 10)

/** 列表状态 ↔ URL query 同步（子列表/分页，刷新与返回保持）。 */
const { sync: syncQuery } = useQueryState(
  { tab, page, size, compPage, compSize },
  { tab: 'nodes', page: 1, size: 10, compPage: 1, compSize: 10 }
)
const compTotal = ref(0)

const deployVisible = ref(false)
const deployNodeId = ref('')

const joinInfo = ref<JoinCommand | null>(null)
const joinError = ref('')
const joinOs = ref<'linux' | 'windows'>('linux')
const joinLoading = ref(false)

const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('node.status.online', '在线'), value: 'online' },
  { label: tt('node.status.offline', '离线'), value: 'offline' },
  { label: tt('node.status.disabled', '已禁用'), value: 'disabled' },
  { label: tt('node.status.decommissioned', '已移除'), value: 'decommissioned' }
]

const nodeColumns: ColumnDef<Node>[] = [
  { key: 'hostname', label: tt('node.col.name', '名称'), width: 150 },
  { key: 'status', label: tt('common.status', '状态'), width: 90 },
  { key: 'ipAddress', label: tt('node.ip', 'IP'), width: 120, formatter: (v) => (v ? String(v) : '—') },
  { key: 'os', label: tt('node.env.os', '操作系统'), width: 150 },
  { key: 'cpu', label: tt('node.env.cpuModel', 'CPU'), width: 150 },
  { key: 'vendor', label: tt('node.col.vendor', '厂商'), width: 70, formatter: (v) => (v ? String(v) : '—') },
  { key: 'componentCount', label: tt('node.col.components', '组件'), width: 70 },
  { key: 'gpuCount', label: tt('node.col.gpu', 'GPU'), width: 60 },
  { key: 'lastHeartbeatAt', label: tt('node.col.heartbeat', '心跳'), width: 110, formatter: (v) => (v ? formatRelative(String(v)) : '—') },
  { key: 'actions', label: tt('common.actions', '操作'), width: 210, fixed: 'right', align: 'right' }
]

const componentColumns: ColumnDef<NodeComponent>[] = [
  { key: 'name', label: tt('node.comp.name', '实例名'), minWidth: 160 },
  { key: 'role', label: tt('node.comp.role', '类型'), width: 150 },
  { key: 'nodeId', label: tt('node.nodeId', '节点'), width: 140 },
  { key: 'status', label: tt('common.status', '状态'), width: 110 },
  { key: 'ports', label: tt('node.comp.ports', '端口'), width: 160, formatter: (v) => formatPorts(v) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 320, fixed: 'right', align: 'right' }
]

const runtimeColumns: ColumnDef<RuntimeNode>[] = [
  { key: 'nodeId', label: tt('node.nodeId', '节点ID'), minWidth: 200 },
  { key: 'runtimeType', label: tt('node.comp.role', '类型'), width: 150, formatter: (v) => tt(`node.type.${String(v)}`, String(v)) },
  { key: 'online', label: tt('common.status', '状态'), width: 100 },
  { key: 'backends', label: tt('node.runtime.backends', '支持方法'), minWidth: 220 },
  { key: 'lastHeartbeatAt', label: tt('node.lastHeartbeat', '最后心跳'), width: 130, formatter: (v) => (v ? formatRelative(String(v)) : '—') }
]

/** 服务端已过滤/分页，表格直接使用。 */
const rows = computed(() => nodes.value)

function shortId(id: string): string {
  return id && id.length > 14 ? `${id.slice(0, 8)}…${id.slice(-4)}` : id
}

/** 摘要短码（sha256: 前缀省略，取前 12 位）。 */
function shortDigest(digest?: string): string {
  if (!digest) return '—'
  const bare = digest.replace(/^sha256:/, '')
  return bare.length > 12 ? bare.slice(0, 12) : bare
}

/** 镜像引用文本：路径:版本 @摘要短码。 */
function refLabel(ref?: AgentArtifactRef): string {
  if (!ref) return '—'
  const base = ref.image || '—'
  const ver = ref.version && !base.endsWith(`:${ref.version}`) ? `:${ref.version}` : ''
  return `${base}${ver} @${shortDigest(ref.digest)}`
}

/** 更新原因文案。 */
function reasonLabel(reason?: string, arch?: string): string {
  if (reason === 'version') return tt('node.updateReason.version', '版本不一致')
  if (reason === 'digest') return tt('node.updateReason.digest', '镜像摘要不一致')
  if (reason === 'registry_unreachable') return tt('node.updateReason.registry', '镜像仓库不可达')
  if (reason === 'no_arch_image') {
    return tt('node.updateReason.noArch', '无 {arch} 构建', { arch: arch || '当前架构' })
  }
  return tt('node.updateReason.unknown', '未知')
}

/** 列表气泡：当前镜像引用。 */
function currentHint(row: Node): string {
  return `${tt('node.updateCurrent', '当前')}：${refLabel(row.agentUpdate?.current)}`
}

/** 列表气泡：目标镜像引用。 */
function targetHint(row: Node): string {
  return `${tt('node.updateTarget', '目标')}：${refLabel(row.agentUpdate?.target)}`
}

function nodeActionItems(row: Node): Array<{ key: string; label: string; danger?: boolean }> {
  const items: Array<{ key: string; label: string; danger?: boolean }> = []
  if (row.status === 'disabled') items.push({ key: 'enable', label: tt('node.enable', '启用') })
  if (row.status === 'online' || row.status === 'offline') items.push({ key: 'disable', label: tt('node.disable', '禁用') })
  if (row.status !== 'decommissioned' && row.status !== 'decommissioning') {
    items.push({ key: 'rename', label: tt('node.rename', '重命名') })
    items.push({ key: 'decommission', label: tt('node.decommission', '移除'), danger: true })
  }
  if (row.status === 'decommissioned') {
    items.push({ key: 'purge', label: tt('node.purge', '彻底删除'), danger: true })
  }
  return items
}

function onNodeAction(row: Node, key: string): void {
  if (key === 'enable' || key === 'disable') toggle(row)
  else if (key === 'rename') askRename(row)
  else if (key === 'decommission') decommission(row)
  else if (key === 'purge') purge(row)
}

function askRename(row: Node): void {
  const name = window.prompt(tt('node.renameHint', '输入新的节点名称'), row.hostname || '')
  if (name && name.trim()) {
    renameNode(row.nodeId, name.trim()).then(() => fetchAll(true)).catch((e) => toast.error((e as Error).message))
  }
}

function formatPorts(value: unknown): string {
  if (!Array.isArray(value) || value.length === 0) return '—'
  return value.map((p: { containerPort?: number; hostPort?: number | null }) =>
    p.hostPort ? `${p.hostPort}→${p.containerPort}` : String(p.containerPort)).join(', ')
}

/** 最近一次刷新是否静默（用于错误提示：仅非静默才弹 toast）。 */
let lastSilent = false

/** 节点列表统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const nodesList = useResourceList<Node>({
  namespace: 'nodes:v1',
  keyParts: () => `${tab.value}|${page.value}|${size.value}|${statusFilter.value}|${keyword.value}|${showRemoved.value}|${compPage.value}|${compSize.value}`,
  fetch: async () => {
    const pageRes = await listNodesPage({
      page: page.value, size: size.value,
      status: statusFilter.value ? String(statusFilter.value) : undefined,
      keyword: keyword.value || undefined,
      includeDecommissioned: showRemoved.value
    })
    if (tab.value === 'components') {
      const comps = await listComponentsPage({ page: compPage.value, size: compSize.value })
      components.value = comps.items
      compTotal.value = comps.total
    }
    return { items: pageRes.items, total: pageRes.total }
  },
  apply: (items, totalCount) => {
    nodes.value = items
    total.value = totalCount
  },
  hasRows: () => nodes.value.length > 0,
  setLoading: (value) => {
    loading.value = value
  },
  onError: (e) => {
    if (lastSilent) {
      if (import.meta.env.DEV) console.warn('[Polling] fetch failed:', e)
    } else {
      toast.error((e as Error).message)
    }
  }
})

/** 运行时节点列表（聚合各服务只读接口，展示 backends）。 */
const runtimeList = useResourceList<RuntimeNode>({
  namespace: 'runtime-nodes:v1',
  keyParts: () => 'all',
  fetch: async () => {
    const items = await listAllNodes()
    return { items, total: items.length }
  },
  apply: (items) => {
    runtimeNodes.value = items
  },
  hasRows: () => runtimeNodes.value.length > 0,
  setLoading: (value) => {
    runtimeLoading.value = value
  },
  onError: (e) => {
    if (lastSilent) {
      if (import.meta.env.DEV) console.warn('[Polling] runtime nodes fetch failed:', e)
    } else {
      toast.error((e as Error).message)
    }
  }
})

/** 拉取数据（silent=后台静默刷新，不显示骨架屏；manual=手动刷新显示加载态）。 */
async function fetchAll(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  if (tab.value === 'runtime') {
    await runtimeList.refresh(silent, manual)
    return
  }
  await nodesList.refresh(silent, manual)
}

function onCompPage(p: number): void {
  compPage.value = p
  syncQuery()
}
function onCompSize(s: number): void {
  compSize.value = s
  compPage.value = 1
  syncQuery()
}

/** 组件气泡：类型·节点·镜像·端口。 */
function compHint(row: NodeComponent): string {
  return [row.role, row.nodeHostname || row.nodeId, row.imageRef || row.image, formatPorts(row.ports)]
    .filter(Boolean).join(' · ')
}

function openDeploy(nodeId: string): void {
  deployNodeId.value = nodeId
  deployVisible.value = true
}

async function toggle(node: Node): Promise<void> {
  try {
    await setNodeStatus(node.nodeId, node.disabled ? 'online' : 'disabled')
    await fetchAll(true)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function decommission(node: Node): Promise<void> {
  if (!window.confirm(tt('node.decommissionConfirm', '确定移除该节点？将先卸载其组件并保留台账。'))) return
  try {
    await decommissionNode(node.nodeId)
    await fetchAll(true)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function purge(node: Node): Promise<void> {
  if (!window.confirm(tt('node.purgeConfirm', '确定彻底删除该节点及其组件记录？不可恢复。'))) return
  try {
    await purgeNode(node.nodeId)
    await fetchAll(true)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function action(component: NodeComponent, cmd: string): Promise<void> {
  try {
    await componentAction(component.componentId, cmd)
    await fetchAll(true)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function loadJoin(): Promise<void> {
  joinLoading.value = true
  joinError.value = ''
  try {
    joinInfo.value = await getJoinCommand()
    if (!currentCommand.value) joinError.value = tt('node.joinEmpty', '未获取到接入命令，请重试')
  } catch (e) {
    joinError.value = (e as Error).message || tt('node.joinFailed', '接入命令获取失败')
    toast.error((e as Error).message)
  } finally {
    joinLoading.value = false
  }
}

const currentCommand = computed(() => (joinOs.value === 'linux'
  ? joinInfo.value?.command
  : joinInfo.value?.windowsCommand) || joinInfo.value?.command || '')

async function copyJoin(): Promise<void> {
  const text = currentCommand.value
  // 优先 Clipboard API（HTTPS/localhost）；否则回退 execCommand（http 非安全上下文）
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
      toast.success(tt('common.copied', '已复制'))
      return
    }
  } catch {
    // 继续回退
  }
  const ta = document.createElement('textarea')
  ta.value = text
  ta.style.position = 'fixed'
  ta.style.opacity = '0'
  document.body.appendChild(ta)
  ta.focus()
  ta.select()
  let ok = false
  try {
    ok = document.execCommand('copy')
  } catch {
    ok = false
  }
  document.body.removeChild(ta)
  if (ok) {
    toast.success(tt('common.copied', '已复制'))
  } else {
    toast.error(tt('node.copyManual', '复制失败，请手动选择命令复制'))
  }
}

function switchTab(next: 'nodes' | 'components' | 'runtime' | 'join'): void {
  tab.value = next
  syncQuery()
  if (next === 'join') void loadJoin()
  else if (next === 'runtime') void runtimeList.refresh(false, true)
}

function openJoin(): void {
  switchTab('join')
}

function reload(): void {
  page.value = 1
  void auto.refreshNow()
}
let searchTimer: ReturnType<typeof setTimeout> | null = null
/** 关键字防抖。 */
function onSearch(): void {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(reload, 300)
}
function onPage(p: number): void {
  page.value = p
  syncQuery()
}
function onSize(s: number): void {
  size.value = s
  page.value = 1
  syncQuery()
}

/** 自动刷新（后台静默；节点无进行中概念，固定间隔）。 */
const auto = useAutoRefresh({ key: 'nodes', fetch: (silent, manual) => fetchAll(silent, manual), defaultInterval: 10 })

// 刷新/直达 ?tab=join 时由 useQueryState 恢复标签，需主动拉取接入命令（点击标签路径已加载）
onMounted(() => {
  if (tab.value === 'join') void loadJoin()
  else if (tab.value === 'runtime') void runtimeList.refresh(false, true)
})
</script>

<template>
  <div>
    <PageHeader :title="tt('page.nodes', '计算节点')" :subtitle="tt('node.subtitle', '节点接入与运行时组件编排')">
      <template #actions>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading || runtimeLoading" @update:enabled="(v) => (auto.enabled.value = v)"
          @update:interval="(v) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <nav class="tabs">
      <button class="tabs__item" :class="{ 'is-active': tab === 'nodes' }" @click="switchTab('nodes')">{{ tt('node.tab.nodes', '节点列表') }}</button>
      <button class="tabs__item" :class="{ 'is-active': tab === 'components' }" @click="switchTab('components'); compPage = 1">{{ tt('node.tab.components', '组件列表') }}</button>
      <button class="tabs__item" :class="{ 'is-active': tab === 'runtime' }" @click="switchTab('runtime')">{{ tt('node.tab.runtime', '运行时节点') }}</button>
      <button class="tabs__item" :class="{ 'is-active': tab === 'join' }" @click="openJoin()">{{ tt('node.tab.join', '一键接入') }}</button>
    </nav>

    <template v-if="tab === 'nodes'">
      <div class="toolbar">
        <SearchInput v-model="keyword" :placeholder="tt('node.hostname', '节点名称')" @update:model-value="onSearch" />
        <select v-model="statusFilter" class="control" @change="reload">
          <option v-for="o in statusOptions" :key="String(o.value)" :value="o.value">{{ o.label }}</option>
        </select>
        <label class="checkbox"><input v-model="showRemoved" type="checkbox" @change="reload" />{{ tt('node.showRemoved', '显示已移除') }}</label>
      </div>
      <DataTable :columns="nodeColumns" :rows="rows" :loading="loading" :empty-title="tt('node.tab.nodes', '节点列表')">
        <template #cell-hostname="{ row }">
          <button class="link-text ellipsis" :title="row.hostname || ''" type="button" @click="router.push({ path: `/nodes/${row.nodeId}`, query: route.query })">{{ row.hostname || '—' }}</button>
          <span v-if="row.updateAvailable" class="badge-update">
            {{ tt('node.updateAvailable', '有更新') }}<template v-if="row.agentUpdate?.target?.version"> → {{ row.agentUpdate.target.version }}</template>
          </span>
          <InfoHint v-if="row.agentUpdate?.updateAvailable || row.agentUpdate?.reason === 'no_arch_image'" :text="currentHint(row)"
            :detail="`${targetHint(row)} · ${reasonLabel(row.agentUpdate?.reason, row.agentUpdate?.nodeArch)}`" placement="bottom" />
          <div class="sub mono" :title="row.nodeId">{{ shortId(row.nodeId) }}</div>
        </template>
        <template #cell-os="{ row }"><span class="ellipsis" :title="row.env?.os || ''">{{ row.env?.os || '—' }}</span></template>
        <template #cell-cpu="{ row }"><span class="ellipsis" :title="row.env?.cpuModel || ''">{{ row.env?.cpuModel || '—' }}</span></template>
        <template #cell-status="{ value }"><StatusTag :status="String(value)" type="node" /></template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link" type="button" @click="router.push({ path: `/nodes/${row.nodeId}`, query: route.query })">{{ tt('common.detail', '详情') }}</button>
            <button v-if="row.status === 'online'" class="link" type="button" @click="openDeploy(row.nodeId)">{{ tt('node.deploy', '部署组件') }}</button>
            <DropdownMenu :items="nodeActionItems(row)" @select="(k) => onNodeAction(row, k)">
              <template #trigger><PhDotsThreeVertical :size="16" /></template>
            </DropdownMenu>
          </div>
        </template>
      </DataTable>
      <PaginationBar :total="total" :page="page" :size="size" @update:page="onPage" @update:size="onSize" />
    </template>

    <template v-else-if="tab === 'components'">
      <DataTable :columns="componentColumns" :rows="components" :loading="loading" :empty-title="tt('node.tab.components', '组件列表')">
        <template #cell-name="{ row }">
          <button class="link" type="button" :title="compHint(row)" @click="router.push({ path: `/components/${row.componentId}`, query: route.query })">{{ row.name }}</button>
        </template>
        <template #cell-nodeId="{ row }">
          <button class="link" type="button" @click="router.push({ path: `/nodes/${row.nodeId}`, query: route.query })">{{ row.nodeHostname || row.nodeId }}</button>
        </template>
        <template #cell-role="{ row }">
          <span>{{ row.role }}<span v-if="row.roleKnown === false" class="role-unknown" :title="tt('node.comp.roleUnknown', '控制面未识别的组件类型（已纳管，仅提示）')"> 未知</span></span>
        </template>
        <template #cell-status="{ value }"><StatusTag :status="String(value)" type="component" /></template>
        <template #cell-actions="{ row }">
          <button class="link" type="button" @click="action(row, 'start')">{{ tt('node.comp.start', '启动') }}</button>
          <button class="link" type="button" @click="action(row, 'restart')">{{ tt('node.comp.restart', '重启') }}</button>
          <button class="link" type="button" @click="action(row, 'stop')">{{ tt('node.comp.stop', '停止') }}</button>
          <button class="link link--danger" type="button" @click="action(row, 'uninstall')">{{ tt('node.comp.uninstall', '卸载') }}</button>
        </template>
      </DataTable>
      <PaginationBar :total="compTotal" :page="compPage" :size="compSize" @update:page="onCompPage" @update:size="onCompSize" />
    </template>

    <template v-else-if="tab === 'runtime'">
      <DataTable :columns="runtimeColumns" :rows="runtimeNodes" :loading="runtimeLoading" :empty-title="tt('node.tab.runtime', '运行时节点')">
        <template #cell-online="{ value }">
          <StatusTag :status="value ? 'online' : 'offline'" type="node" />
        </template>
        <template #cell-backends="{ value }">
          <span v-if="Array.isArray(value) && value.length" class="backend-list">
            <span v-for="item in value" :key="String(item)" class="backend-chip">{{ item }}</span>
          </span>
          <span v-else>—</span>
        </template>
      </DataTable>
    </template>

    <template v-else>
      <div class="join">
        <p class="join__hint">{{ tt('node.joinHint', '在目标计算节点执行以下命令接入管理面：') }}</p>
        <p v-if="joinError" class="join__error">{{ joinError }} <button class="link" type="button" @click="loadJoin">{{ tt('common.retry', '重试') }}</button></p>
        <div class="join__os">
          <button class="join__os-btn" :class="{ 'is-active': joinOs === 'linux' }" type="button" @click="joinOs = 'linux'">Linux</button>
          <button class="join__os-btn" :class="{ 'is-active': joinOs === 'windows' }" type="button" @click="joinOs = 'windows'">Windows</button>
        </div>
        <textarea class="join__cmd" readonly :value="joinLoading ? tt('common.loading', '加载中...') : currentCommand" />
        <p v-if="joinInfo?.expiresAt" class="join__expire">{{ tt('node.joinExpires', '命令有效期') }}: {{ new Date(joinInfo.expiresAt * 1000).toLocaleString() }}</p>
        <p class="join__tip">{{ tt('node.joinTips', 'registry 需节点可达并信任（HTTP 用 insecure 或 --yes）；离线用 MAAS_IMAGE_TAR；非 x86 或走代理时用 MAAS_SRC_DIR 本地构建。') }}</p>
        <button class="btn btn--primary" type="button"  @click="copyJoin">{{ tt('common.copy', '复制') }}</button>
      </div>
    </template>

    <DeployComponentDialog v-model:visible="deployVisible" :node-id="deployNodeId" @deployed="() => fetchAll(true)" />
  </div>
</template>

<style scoped>
.tabs { display: flex; gap: var(--space-1); margin-bottom: var(--space-3); border-bottom: 1px solid var(--border); }
.tabs__item { padding: var(--space-2) var(--space-3); background: none; border: none; border-bottom: 2px solid transparent; margin-bottom: -1px; color: var(--text-secondary); cursor: pointer; }
.tabs__item.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); font-weight: var(--fw-medium); }
.backend-list { display: flex; flex-wrap: wrap; gap: 4px; }
.backend-chip { padding: 1px 6px; border: 1px solid var(--border); border-radius: var(--radius-sm); font-size: var(--fs-small); color: var(--text-secondary); }
.toolbar { display: flex; gap: var(--space-2); margin-bottom: var(--space-3); }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); }
.link-text { border: none; background: none; color: var(--color-primary); cursor: pointer; padding: 0; }
.sub { color: var(--text-tertiary); font-size: var(--fs-caption); }
.badge-update { display: inline-block; margin-inline-start: 6px; padding: 0 6px; border-radius: 999px; border: 1px solid var(--color-warning, #d68b00); color: var(--color-warning, #d68b00); font-size: var(--fs-caption); }
.link-text.ellipsis { max-width: 138px; }
.ellipsis { display: inline-block; max-width: 150px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
.row-actions { display: inline-flex; align-items: center; gap: var(--space-2); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.checkbox { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); color: var(--text-secondary); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; margin-left: var(--space-2); }
.link--danger { color: var(--color-danger); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; display: inline-flex; align-items: center; gap: 4px; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.join { display: flex; flex-direction: column; gap: var(--space-3); max-width: 720px; }
.join__hint { color: var(--text-secondary); }
.join__error { margin: 0; color: var(--color-danger, #d33); font-size: var(--fs-small); }
.role-unknown { color: var(--color-danger, #d33); font-size: var(--fs-caption); margin-left: 4px; }
.join__os { display: flex; gap: var(--space-1); }
.join__os-btn { padding: 2px 12px; border: 1px solid var(--border); background: var(--bg-surface); color: var(--text-secondary); border-radius: var(--radius-md); cursor: pointer; font-size: var(--fs-small); }
.join__os-btn.is-active { border-color: var(--color-primary); color: var(--color-primary); }
.join__tip { margin: 0; color: var(--text-tertiary); font-size: var(--fs-caption); }
.join__expire { margin: 0; color: var(--color-primary); font-size: var(--fs-small); font-weight: var(--fw-medium); }
.join__cmd { width: 100%; height: 120px; padding: var(--space-3); font-family: ui-monospace, monospace; background: var(--bg-surface); color: var(--text-primary); border: 1px solid var(--border); border-radius: var(--radius-md); }
</style>
