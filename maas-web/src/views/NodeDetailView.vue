<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * NodeDetailView 节点详情：概览（分组两列）/ 组件 / 日志；支持重命名。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useBackToList } from '@/composables/useBackToList'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhCaretLeft, PhCaretRight } from '@phosphor-icons/vue'
import { DataTable, PageHeader, PaginationBar, ProgressBar, StatusTag } from '@/components/common'
import { decommissionNode, getJoinCommand, getNode, getNodeEngines, getNodeEvents, getNodeFit, listNodes, purgeNode, renameNode, setNodeStatus, updateNodeAgent, type AgentArtifactRef, type Node, type NodeComponent, type NodeEngines, type NodeEvent, type NodeFit, checkNodeUpdate } from '@/api/nodes'
import { listBaseModels } from '@/api/baseModels'
import type { BaseModel } from '@/api/types'
import { copyText } from '@/utils/clipboard'
import { componentAction, getComponentLogs, listNodeComponents, pruneNodeComponents } from '@/api/components'
import DeployComponentDialog from '@/components/nodes/DeployComponentDialog.vue'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { usePageSize } from '@/composables/usePageSize'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const goBack = useBackToList('/nodes')
const toast = useToast()
const { formatBytes, formatDate, formatRelative } = useLocale()

const nodeId = computed(() => String(route.params.nodeId || ''))
const node = ref<Node | null>(null)
const components = ref<NodeComponent[]>([])
const tab = ref<'overview' | 'components' | 'logs' | 'events'>('overview')
const compPage = ref(1)
const { size: compSize } = usePageSize('node.components', 10)
/** 组件分页切片。 */
const pagedComponents = computed(() => {
  const start = (compPage.value - 1) * compSize.value
  return components.value.slice(start, start + compSize.value)
})
/** 组件气泡：类型·镜像·端口。 */
function compHint(row: NodeComponent): string {
  return [row.role, row.imageRef || row.image, formatPorts(row.ports)].filter(Boolean).join(' · ')
}
const loading = ref(false)

const logs = ref<string[]>([])
const logTarget = ref('')
const logKeyword = ref('')
const logLevel = ref('')
const logLoading = ref(false)
const controlPlane = ref('')
const deployVisible = ref(false)
const events = ref<NodeEvent[]>([])
/** 代理更新进行中（下发后轮询至版本/摘要变化）。 */
const updating = ref(false)
/** 节点顺序（与列表默认顺序一致，用于上一个/下一个）。 */
const order = ref<string[]>([])
/** 可用引擎（P1：推荐/可用/实验）。 */
const engines = ref<NodeEngines | null>(null)
/** 模型适配（P2）。 */
const baseModels = ref<BaseModel[]>([])
const fitModelId = ref<string>('')
const fitContext = ref<number | null>(null)
const fitResult = ref<NodeFit | null>(null)
const fitLoading = ref(false)

const componentColumns: ColumnDef<NodeComponent>[] = [
  { key: 'name', label: tt('node.comp.name', '实例名'), minWidth: 150 },
  { key: 'role', label: tt('node.comp.role', '类型'), width: 150 },
  { key: 'status', label: tt('common.status', '状态'), width: 110 },
  { key: 'ports', label: tt('node.comp.ports', '端口'), width: 150 },
  { key: 'containerId', label: tt('node.comp.container', '容器'), width: 140 },
  { key: 'actions', label: tt('common.actions', '操作'), width: 240, fixed: 'right', align: 'right' }
]

const shortId = computed(() => (nodeId.value.length > 16 ? `${nodeId.value.slice(0, 10)}…${nodeId.value.slice(-4)}` : nodeId.value))
/** 当前节点在顺序中的位置（1 基），未找到为 0。 */
const orderIndex = computed(() => order.value.indexOf(nodeId.value) + 1)
/** 上一个/下一个节点 ID（两端为 null）。 */
const prevNodeId = computed(() => {
  const i = order.value.indexOf(nodeId.value)
  return i > 0 ? order.value[i - 1] : null
})
const nextNodeId = computed(() => {
  const i = order.value.indexOf(nodeId.value)
  return i >= 0 && i < order.value.length - 1 ? order.value[i + 1] : null
})
const diskPercent = computed(() => percent(node.value?.env?.diskTotalBytes, node.value?.env?.diskFreeBytes))
const memPercent = computed(() => percent(node.value?.env?.memTotalBytes, node.value?.env?.memFreeBytes))

function percent(total?: number, free?: number): number {
  if (!total || free == null) return 0
  return Math.min(100, Math.max(0, Math.round(((total - free) / total) * 100)))
}

/** 摘要短码（sha256: 前缀省略，取前 12 位）。 */
function shortDigest(digest?: string): string {
  if (!digest) return '—'
  const bare = digest.replace(/^sha256:/, '')
  return bare.length > 12 ? bare.slice(0, 12) : bare
}

/** 镜像引用文本：路径:版本。 */
function refImage(ref?: AgentArtifactRef): string {
  if (!ref) return '—'
  const base = ref.image || '—'
  return ref.version && !base.endsWith(`:${ref.version}`) ? `${base}:${ref.version}` : base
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

/** 引擎状态文案（P1 三态）。 */
function engineStatusLabel(status: string): string {
  if (status === 'recommended') return tt('node.engines.status.recommended', '推荐')
  if (status === 'compatible') return tt('node.engines.status.compatible', '可用')
  return tt('node.engines.status.experimental', '实验')
}

/** 引擎状态样式类。 */
function engineStatusClass(status: string): string {
  if (status === 'recommended') return 'tag-ok'
  if (status === 'compatible') return 'tag-info'
  return 'tag-warn'
}

/** 引擎 id → 展示名。 */
function engineName(id?: string | null): string {
  if (!id) return '—'
  return engines.value?.engines.find((e) => e.engine === id)?.displayName || id
}

/** 内存类型文案。 */
function memoryKindLabel(kind: string): string {
  if (kind === 'unified') return tt('node.fit.kind.unified', '统一内存')
  if (kind === 'discrete') return tt('node.fit.kind.discrete', '独立显存')
  return tt('node.fit.kind.cpu', '系统内存')
}

/** 加载基座模型列表（供适配选择）。 */
async function loadBaseModels(): Promise<void> {
  try {
    baseModels.value = (await listBaseModels({ page: 1, size: 100, status: 'available' })).items
  } catch {
    baseModels.value = []
  }
}

/** 评估模型在节点上的适配性。 */
async function runFit(): Promise<void> {
  if (!fitModelId.value) return
  fitLoading.value = true
  try {
    fitResult.value = await getNodeFit(nodeId.value, {
      modelId: fitModelId.value,
      contextLength: fitContext.value && fitContext.value > 0 ? fitContext.value : undefined,
      batch: 1
    })
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    fitLoading.value = false
  }
}

/** 复制文本并提示。 */
async function copy(text?: string): Promise<void> {
  if (!text) return
  const ok = await copyText(text)
  if (ok) toast.success(tt('common.copied', '已复制'))
  else toast.error(tt('common.copyFailed', '复制失败'))
}

function gpuVramPercent(g: { memoryTotalBytes?: number; memoryUsedBytes?: number }): number {
  if (!g.memoryTotalBytes) return 0
  return Math.min(100, Math.round(((g.memoryUsedBytes ?? 0) / g.memoryTotalBytes) * 100))
}

function formatPorts(value: unknown): string {
  if (!Array.isArray(value) || value.length === 0) return '—'
  return value.map((p: { containerPort?: number }) => p.containerPort).filter((v) => v != null).join(', ')
}

async function load(): Promise<void> {
  loading.value = true
  try {
    node.value = await getNode(nodeId.value)
    if (!controlPlane.value) {
      controlPlane.value = (await getJoinCommand().catch(() => null))?.host || ''
    }
    components.value = await listNodeComponents(nodeId.value)
    engines.value = await getNodeEngines(nodeId.value).catch(() => null)
    if (!logTarget.value && components.value.length) {
      logTarget.value = components.value[0].name
    }
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

async function action(component: NodeComponent, cmd: string): Promise<void> {
  try {
    await componentAction(component.componentId, cmd)
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function onPruneComponents(): Promise<void> {
  try { await pruneNodeComponents(nodeId.value); toast.success(tt('node.pruneSent', '已通知回收失效容器')) } catch (e) { toast.error((e as Error).message) }
}

async function rename(): Promise<void> {
  const name = window.prompt(tt('node.renameHint', '输入新的节点名称'), node.value?.hostname || '')
  if (!name || !name.trim()) return
  try {
    node.value = await renameNode(nodeId.value, name.trim())
    toast.success(tt('common.save', '保存'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function canMutate(): boolean {
  return node.value != null
    && node.value.status !== 'decommissioning'
    && node.value.status !== 'decommissioned'
}

async function onToggle(): Promise<void> {
  if (!node.value) return
  const target = node.value.status === 'disabled' ? 'online' : 'disabled'
  if (target === 'disabled' && !window.confirm(tt('node.disableConfirm', '禁用后将断开该节点连接，确认？'))) return
  try {
    node.value = await setNodeStatus(nodeId.value, target)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function onCheckUpdate(): Promise<void> {
  try {
    const info = await checkNodeUpdate(nodeId.value)
    if (node.value) node.value = { ...node.value, updateAvailable: info.updateAvailable, agentUpdate: info }
    if (info.reason === 'no_arch_image') {
      toast.info(reasonLabel(info.reason, info.nodeArch))
    } else {
      toast.success(info.updateAvailable ? tt('node.agentUpdate.available', '检测到可更新') : tt('node.agentUpdate.latest', '已是最新'))
    }
  } catch (e) { toast.error((e as Error).message) }
}

async function onUpdateAgent(): Promise<void> {
  if (updating.value) return
  if (!window.confirm(tt('node.updateAgentConfirm', '更新会重启节点代理，期间短暂断连，确认？'))) return
  const beforeVersion = node.value?.agentVersion
  const beforeDigest = node.value?.agentDigest
  updating.value = true
  try {
    await updateNodeAgent(nodeId.value)
    toast.success(tt('node.agentUpdating', '已下发更新，节点将短暂断连后恢复'))
    const done = await waitForAgentUpdate(beforeVersion, beforeDigest)
    if (done) toast.success(tt('node.agentUpdated', '代理已更新完成'))
    else toast.info(tt('node.agentUpdateTimeout', '更新已下发，暂未检测到版本变化，请稍后刷新'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    updating.value = false
  }
}

/** 轮询至节点代理版本或摘要变化（最多 90s）。 */
async function waitForAgentUpdate(beforeVersion?: string, beforeDigest?: string): Promise<boolean> {
  for (let i = 0; i < 30; i += 1) {
    await new Promise((resolve) => window.setTimeout(resolve, 3000))
    try {
      const fresh = await getNode(nodeId.value)
      node.value = fresh
      if (fresh.agentVersion !== beforeVersion || fresh.agentDigest !== beforeDigest) {
        return true
      }
    } catch {
      // 节点重连期间可能短暂 404/502，忽略继续轮询
    }
  }
  return false
}

async function onDecommission(): Promise<void> {
  if (!window.confirm(tt('node.decommissionConfirm', '确定移除该节点？将先卸载其组件并保留台账。'))) return
  try {
    node.value = await decommissionNode(nodeId.value)
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function onPurge(): Promise<void> {
  if (!window.confirm(tt('node.purgeConfirm', '确定彻底删除该节点及其组件记录？不可恢复。'))) return
  try {
    await purgeNode(nodeId.value)
    goBack()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function openEvents(): void {
  tab.value = 'events'
  getNodeEvents(nodeId.value).then((r) => { events.value = r }).catch(() => { events.value = [] })
}

async function loadLogs(): Promise<void> {
  const target = components.value.find((c) => c.name === logTarget.value)
  if (!target) return
  logLoading.value = true
  try {
    const res = await getComponentLogs(target.componentId, {
      tail: 200,
      keyword: logKeyword.value || undefined,
      level: logLevel.value || undefined
    })
    logs.value = res.lines
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    logLoading.value = false
  }
}

function openLogs(): void {
  tab.value = 'logs'
  void loadLogs()
}

/** 加载节点顺序（与列表默认顺序一致，用于上一个/下一个）。 */
async function loadOrder(): Promise<void> {
  try {
    order.value = (await listNodes()).map((n) => n.nodeId)
  } catch {
    order.value = nodeId.value ? [nodeId.value] : []
  }
}

/** 切换到上一个（-1）/下一个（1）节点。 */
function navigate(dir: -1 | 1): void {
  const target = dir < 0 ? prevNodeId.value : nextNodeId.value
  if (target) router.push(`/nodes/${target}`)
}

/** 键盘快捷键：`[` 上一个、`]` 下一个（输入控件聚焦时不触发）。 */
function onKeydown(e: KeyboardEvent): void {
  const el = e.target as HTMLElement | null
  if (el && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA'
    || el.tagName === 'SELECT' || el.isContentEditable)) {
    return
  }
  if (e.key === '[') {
    e.preventDefault()
    navigate(-1)
  } else if (e.key === ']') {
    e.preventDefault()
    navigate(1)
  }
}

onMounted(() => {
  void loadOrder()
  void load()
  void loadBaseModels()
  window.addEventListener('keydown', onKeydown)
})
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))

// 路由复用同一组件：切换节点时重置本节点数据并按当前 Tab 重新加载
watch(nodeId, () => {
  logs.value = []
  events.value = []
  logTarget.value = ''
  components.value = []
  engines.value = null
  fitResult.value = null
  fitModelId.value = ''
  void loadOrder()
  void load()
  if (tab.value === 'logs') void loadLogs()
  else if (tab.value === 'events') openEvents()
})
</script>

<template>
  <div>
    <PageHeader :title="node?.hostname || nodeId" :subtitle="node?.ipAddress || ''"
      :breadcrumb="[{ label: tt('page.nodes', '计算节点'), to: '/nodes' }, { label: node?.hostname || nodeId }]">
      <template #actions>
        <div class="detail-actions">
          <div v-if="order.length > 1" class="nav-btns">
            <button class="btn btn--icon" type="button" :disabled="!prevNodeId"
              :title="tt('node.prevNode', '上一个节点（[）')" @click="navigate(-1)"><PhCaretLeft :size="15" /></button>
            <span class="nav-count">{{ orderIndex }} / {{ order.length }}</span>
            <button class="btn btn--icon" type="button" :disabled="!nextNodeId"
              :title="tt('node.nextNode', '下一个节点（]）')" @click="navigate(1)"><PhCaretRight :size="15" /></button>
          </div>
          <StatusTag v-if="node" :status="node.status" type="node" />
          <button v-if="node?.status === 'disabled'" class="btn" type="button" @click="onToggle">{{ tt('node.enable', '启用') }}</button>
          <button v-else-if="node?.status === 'online' || node?.status === 'offline'" class="btn" type="button" @click="onToggle">{{ tt('node.disable', '禁用') }}</button>
          <button v-if="node?.status === 'online'" class="btn" type="button" @click="deployVisible = true">{{ tt('node.deploy', '部署组件') }}</button>
          <button v-if="node?.status === 'online'" class="btn" type="button" @click="onCheckUpdate">{{ tt('node.checkUpdate', '刷新更新检测') }}</button>
          <button v-if="node?.status === 'online'" class="btn" :class="{ 'btn--primary': node?.updateAvailable }" type="button" :disabled="updating" @click="onUpdateAgent">{{ updating ? tt('node.agentUpdatingShort', '更新中…') : (node?.updateAvailable ? tt('node.updateAgent', '更新代理') : tt('node.reconnectAgent', '重启/重连代理')) }}</button>
          <button v-if="canMutate()" class="btn" type="button" @click="rename">{{ tt('node.rename', '重命名') }}</button>
          <button v-if="canMutate()" class="btn btn--danger" type="button" @click="onDecommission">{{ tt('node.decommission', '移除') }}</button>
          <button v-if="node?.status === 'decommissioned'" class="btn btn--danger" type="button" @click="onPurge">{{ tt('node.purge', '彻底删除') }}</button>
          <button class="btn" type="button" @click="goBack()"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
        </div>
      </template>
    </PageHeader>

    <nav class="tabs">
      <button class="tabs__item" :class="{ 'is-active': tab === 'overview' }" @click="tab = 'overview'">{{ tt('node.tab.overview', '概览') }}</button>
      <button class="tabs__item" :class="{ 'is-active': tab === 'components' }" @click="tab = 'components'">{{ tt('node.tab.components', '组件') }}</button>
      <button class="tabs__item" :class="{ 'is-active': tab === 'logs' }" @click="openLogs()">{{ tt('node.tab.logs', '日志') }}</button>
      <button class="tabs__item" :class="{ 'is-active': tab === 'events' }" @click="openEvents()">{{ tt('node.tab.events', '事件') }}</button>
    </nav>

    <template v-if="tab === 'overview'">
      <div class="grid2">
        <section class="panel">
          <h3 class="panel__title">{{ tt('node.group.identity', '标识') }}</h3>
          <dl class="kv">
            <div><dt>{{ tt('node.name', '节点名称') }}</dt><dd>{{ node?.hostname || '—' }}</dd></div>
            <div><dt>{{ tt('node.nodeId', '节点 ID') }}</dt><dd><span class="mono" :title="nodeId">{{ shortId }}</span></dd></div>
            <div><dt>{{ tt('common.status', '状态') }}</dt><dd><StatusTag v-if="node" :status="node.status" type="node" /></dd></div>
            <div><dt>{{ tt('node.agentVersion', 'Agent 版本') }}</dt><dd>{{ node?.agentVersion || '—' }}</dd></div>
            <div><dt>{{ tt('node.agentImage', 'Agent 镜像') }}</dt><dd class="mono break" :title="node?.agentImage || ''">{{ node?.agentImage || '—' }}</dd></div>
            <div><dt>{{ tt('node.agentUpdatedAt', '版本更新时间') }}</dt><dd>{{ node?.agentUpdatedAt ? formatDate(node.agentUpdatedAt) : '—' }}</dd></div>
            <div><dt>{{ tt('node.registeredAt', '注册时间') }}</dt><dd>{{ node?.registeredAt ? formatDate(node.registeredAt) : '—' }}</dd></div>
            <div><dt>{{ tt('node.lastHeartbeat', '最后心跳') }}</dt><dd>{{ node?.lastHeartbeatAt ? formatRelative(node.lastHeartbeatAt) : '—' }}</dd></div>
          </dl>
        </section>

        <section v-if="node?.agentUpdate" class="panel">
          <h3 class="panel__title">
            {{ tt('node.agentUpdate.title', 'Agent 更新') }}
            <span v-if="node.updateAvailable" class="tag-warn">{{ reasonLabel(node.agentUpdate.reason, node.agentUpdate.nodeArch) }}</span>
            <span v-else-if="node.agentUpdate?.reason === 'no_arch_image'" class="tag-warn">{{ reasonLabel(node.agentUpdate.reason, node.agentUpdate.nodeArch) }}</span>
            <span v-else class="tag-ok">{{ tt('node.agentUpdate.latest', '已是最新') }}</span>
          </h3>
          <table class="cmp">
            <thead>
              <tr>
                <th></th>
                <th>{{ tt('node.updateCurrent', '当前') }}</th>
                <th>{{ tt('node.updateTarget', '目标') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td>{{ tt('node.agentUpdate.image', '镜像') }}</td>
                <td><span class="mono break" :title="node.agentUpdate.current?.image || ''">{{ refImage(node.agentUpdate.current) }}</span>
                  <button class="copy-btn" type="button" :title="tt('common.copy', '复制')" @click="copy(node.agentUpdate.current?.image)">⧉</button></td>
                <td><span class="mono break" :title="node.agentUpdate.target?.image || ''">{{ refImage(node.agentUpdate.target) }}</span>
                  <button class="copy-btn" type="button" :title="tt('common.copy', '复制')" @click="copy(node.agentUpdate.target?.image)">⧉</button></td>
              </tr>
              <tr>
                <td>{{ tt('node.agentUpdate.version', '版本') }}</td>
                <td>{{ node.agentUpdate.current?.version || '—' }}</td>
                <td>{{ node.agentUpdate.target?.version || '—' }}</td>
              </tr>
              <tr>
                <td>{{ tt('node.agentUpdate.digest', '摘要') }}</td>
                <td><span class="mono" :title="node.agentUpdate.current?.digest || ''">{{ shortDigest(node.agentUpdate.current?.digest) }}</span>
                  <button class="copy-btn" type="button" :title="tt('common.copy', '复制')" @click="copy(node.agentUpdate.current?.digest)">⧉</button></td>
                <td><template v-if="node.agentUpdate.target?.digest">
                    <span class="mono" :title="node.agentUpdate.target?.digest || ''">{{ shortDigest(node.agentUpdate.target?.digest) }}</span>
                    <button class="copy-btn" type="button" :title="tt('common.copy', '复制')" @click="copy(node.agentUpdate.target?.digest)">⧉</button>
                  </template>
                  <span v-else class="muted">{{ tt('node.agentUpdate.unavailable', '不可用（镜像仓库不可达）') }}</span></td>
              </tr>
            </tbody>
          </table>
          <div class="panel__actions">
            <button class="btn btn--primary" type="button" :disabled="updating || node.status !== 'online' || !node.updateAvailable" @click="onUpdateAgent">
              {{ updating ? tt('node.agentUpdatingShort', '更新中…') : tt('node.updateAgent', '更新代理') }}
            </button>
          </div>
        </section>

        <section class="panel">
          <h3 class="panel__title">{{ tt('node.group.system', '系统') }}</h3>
          <dl class="kv">
            <div><dt>{{ tt('node.env.os', '操作系统') }}</dt><dd>{{ node?.env?.os || '—' }}</dd></div>
            <div><dt>{{ tt('node.env.cpuModel', 'CPU') }}</dt><dd>{{ node?.env?.cpuModel || '—' }}</dd></div>
            <div><dt>{{ tt('node.env.cpu', 'CPU 核数') }}</dt><dd>{{ node?.env?.cpuCores ?? '—' }}</dd></div>
            <div><dt>{{ tt('node.kernel', '内核') }}</dt><dd>{{ node?.env?.kernel || '—' }}</dd></div>
            <div><dt>{{ tt('node.env.arch', '架构') }}</dt><dd>{{ node?.architecture || node?.env?.arch || '—' }}</dd></div>
            <div><dt>{{ tt('node.env.python', 'Python') }}</dt><dd>{{ node?.env?.pythonVersion || '—' }}</dd></div>
            <div><dt>{{ tt('node.docker', 'Docker') }}</dt><dd>{{ node?.env?.dockerVersion || '—' }}</dd></div>
          </dl>
        </section>

        <section class="panel">
          <h3 class="panel__title">{{ tt('node.group.resources', '资源') }}</h3>
          <div class="meter">
            <div class="meter__head"><span>{{ tt('node.env.disk', '磁盘') }}</span>
              <span>{{ formatBytes((node?.env?.diskTotalBytes ?? 0) - (node?.env?.diskFreeBytes ?? 0)) }} / {{ formatBytes(node?.env?.diskTotalBytes ?? 0) }}</span>
            </div>
            <ProgressBar :value="diskPercent" :height="8" />
          </div>
          <div class="meter">
            <div class="meter__head"><span>{{ tt('node.env.memory', '内存') }}</span>
              <span>{{ formatBytes((node?.env?.memTotalBytes ?? 0) - (node?.env?.memFreeBytes ?? 0)) }} / {{ formatBytes(node?.env?.memTotalBytes ?? 0) }}</span>
            </div>
            <ProgressBar :value="memPercent" :height="8" />
          </div>
        </section>

        <section class="panel">
          <h3 class="panel__title">{{ tt('node.group.network', '网络与接入') }}</h3>
          <dl class="kv">
            <div><dt>{{ tt('node.hostname', '主机名') }}</dt><dd>{{ node?.hostname || '—' }}</dd></div>
            <div><dt>{{ tt('node.ip', 'IP') }}</dt><dd>{{ node?.ipAddress || '—' }}</dd></div>
            <div><dt>{{ tt('node.controlPlane', '控制面地址') }}</dt><dd class="mono">{{ controlPlane || '—' }}</dd></div>
            <div><dt>{{ tt('node.accessStatus', '接入状态') }}</dt><dd><StatusTag v-if="node" :status="node.status" type="node" /></dd></div>
            <div><dt>{{ tt('node.vendor', 'GPU 厂商') }}</dt><dd>{{ node?.vendor || '—' }}</dd></div>
            <div><dt>{{ tt('node.env.rocm', 'ROCm') }}</dt><dd>{{ node?.env?.rocmVersion || '—' }}</dd></div>
            <div><dt>{{ tt('node.env.cuda', 'CUDA') }}</dt><dd>{{ node?.env?.cudaVersion || '—' }}</dd></div>
            <div><dt>{{ tt('node.componentCount', '组件数') }}</dt><dd>{{ node?.componentCount ?? 0 }}</dd></div>
            <div><dt>{{ tt('node.gpuCount', 'GPU 数') }}</dt><dd>{{ node?.gpuCount ?? 0 }}</dd></div>
          </dl>
        </section>
      </div>

      <section v-if="engines" class="panel engines-panel">
        <h3 class="panel__title">
          {{ tt('node.engines.title', '可用引擎') }}
          <span v-if="engines.recommendedEngine" class="tag-ok">
            {{ tt('node.engines.recommended', '推荐') }}: {{ engineName(engines.recommendedEngine) }}
          </span>
        </h3>
        <p class="muted engines-hint">{{ tt('node.engines.hint', '按节点硬件能力（厂商/架构/驱动/工具链）评估；模型与显存判定在后续阶段。') }}</p>
        <table class="cmp">
          <thead>
            <tr>
              <th>{{ tt('node.engines.col.engine', '引擎') }}</th>
              <th>{{ tt('node.engines.col.status', '状态') }}</th>
              <th>{{ tt('node.engines.col.reason', '原因') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="e in engines.engines" :key="e.engine">
              <td>
                <span class="engine-name">{{ e.displayName }}</span>
                <span class="muted mono engine-id">{{ e.engine }}</span>
              </td>
              <td><span :class="engineStatusClass(e.status)">{{ engineStatusLabel(e.status) }}</span></td>
              <td class="break">{{ e.reasons.length ? e.reasons.join('；') : '—' }}</td>
            </tr>
          </tbody>
        </table>
      </section>

      <section class="panel fit-panel">
        <h3 class="panel__title">{{ tt('node.fit.title', '模型适配') }}</h3>
        <p class="muted engines-hint">{{ tt('node.fit.hint', '选择基座模型评估在该节点运行的资源需求；不足时给出替代方案（需用户确认，不自动转换）。') }}</p>
        <div class="fit-controls">
          <select v-model="fitModelId" class="control">
            <option value="">{{ tt('node.fit.selectModel', '选择基座模型') }}</option>
            <option v-for="m in baseModels" :key="String(m.id)" :value="String(m.id)">{{ m.name }}</option>
          </select>
          <input v-model.number="fitContext" class="control fit-ctx" type="number" min="1"
            :placeholder="tt('node.fit.context', '上下文长度（可选）')" />
          <button class="btn" type="button" :disabled="!fitModelId || fitLoading" @click="runFit">
            {{ fitLoading ? tt('node.fit.evaluating', '评估中…') : tt('node.fit.evaluate', '评估') }}
          </button>
        </div>

        <template v-if="fitResult">
          <div class="fit-summary">
            <span :class="fitResult.fits ? 'tag-ok' : 'tag-warn'">
              {{ fitResult.fits ? tt('node.fit.fits', '可运行') : tt('node.fit.notFits', '不可运行') }}
            </span>
            <span class="fit-metric">{{ tt('node.fit.required', '所需') }}: {{ formatBytes(fitResult.requiredBytes) }}</span>
            <span class="fit-metric">{{ tt('node.fit.budget', '预算') }}: {{ formatBytes(fitResult.budgetBytes) }}</span>
            <span class="fit-metric">{{ tt('node.fit.memoryKind', '内存类型') }}: {{ memoryKindLabel(fitResult.memoryKind) }}</span>
            <span v-if="fitResult.recommendedEngine" class="fit-metric">{{ tt('node.fit.recommended', '推荐引擎') }}: {{ engineName(fitResult.recommendedEngine) }}</span>
          </div>
          <ul v-if="fitResult.reasons.length" class="fit-reasons">
            <li v-for="(r, i) in fitResult.reasons" :key="i">{{ r }}</li>
          </ul>
          <table v-if="fitResult.alternatives.length" class="cmp">
            <thead>
              <tr>
                <th>{{ tt('node.fit.col.engine', '替代引擎') }}</th>
                <th>{{ tt('node.fit.col.status', '状态') }}</th>
                <th>{{ tt('node.fit.col.reformat', '需重格式化') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="a in fitResult.alternatives" :key="a.engine">
                <td>{{ a.displayName }}</td>
                <td><span :class="engineStatusClass(a.status)">{{ engineStatusLabel(a.status) }}</span></td>
                <td>{{ a.requiresReformat ? tt('node.fit.yes', '是') : tt('node.fit.no', '否') }}</td>
              </tr>
            </tbody>
          </table>
        </template>
      </section>

      <p class="rejoin-hint">{{ tt('node.rejoinHint', '若新字段（Docker/IP/发行版等）缺失，请重启节点上的 node-agent 或重跑接入脚本以重新注册。') }}</p>

      <section v-if="node?.env?.gpus?.length" class="panel">
        <h3 class="panel__title">{{ tt('node.env.gpus', 'GPU 列表') }}</h3>
        <div class="gpu-grid">
          <div v-for="g in node.env.gpus" :key="g.index" class="gpu-card">
            <div class="gpu-card__head">
              <span class="gpu-card__name">#{{ g.index }} {{ g.name }}</span>
              <StatusTag :status="'online'" type="node" />
            </div>
            <div class="meter">
              <div class="meter__head"><span>{{ tt('node.env.vram', '显存') }}</span>
                <span>{{ formatBytes(g.memoryUsedBytes ?? 0) }} / {{ formatBytes(g.memoryTotalBytes ?? 0) }}</span>
              </div>
              <ProgressBar :value="gpuVramPercent(g)" :height="8" />
            </div>
            <div class="gpu-card__meta">
              <span>{{ tt('node.env.util', '利用率') }} {{ g.utilPercent ?? 0 }}%</span>
              <span>{{ tt('node.env.temp', '温度') }} {{ g.tempC ?? '—' }}°C</span>
              <span>{{ tt('node.env.power', '功率') }} {{ g.powerW ?? '—' }}W</span>
              <span>{{ g.rocmVersion || g.cudaVersion || g.vendor }}</span>
              <span v-if="g.unifiedMemory" class="tag">{{ tt('node.env.unified', '统一内存') }}</span>
            </div>
          </div>
        </div>
      </section>
    </template>

    <template v-else-if="tab === 'components'">
      <div class="toolbar">
        <button class="btn" type="button" @click="onPruneComponents">{{ tt('node.reclaim', '回收失效') }}</button>
      </div>
      <DataTable :columns="componentColumns" :rows="pagedComponents" :loading="loading" :empty-title="tt('node.tab.components', '组件')">
        <template #cell-name="{ row }">
          <button class="link" type="button" :title="compHint(row)" @click="router.push(`/components/${row.componentId}`)">{{ row.name }}</button>
        </template>
        <template #cell-status="{ value }"><StatusTag :status="String(value)" type="component" /></template>
        <template #cell-role="{ row }">
          <span>{{ row.role }}<span v-if="row.roleKnown === false" class="role-unknown" :title="tt('node.comp.roleUnknown', '控制面未识别的组件类型（已纳管，仅提示）')"> 未知</span></span>
        </template>
        <template #cell-ports="{ value }">{{ formatPorts(value) }}</template>
        <template #cell-containerId="{ value }"><span class="mono">{{ value ? String(value).slice(0, 12) : '—' }}</span></template>
        <template #cell-actions="{ row }">
          <button class="link" type="button" @click="action(row, 'start')">{{ tt('node.comp.start', '启动') }}</button>
          <button class="link" type="button" @click="router.push(`/components/${row.componentId}`)">{{ tt('common.detail', '详情') }}</button>
              <button class="link" type="button" @click="action(row, 'restart')">{{ tt('node.comp.restart', '重启') }}</button>
          <button class="link" type="button" @click="action(row, 'stop')">{{ tt('node.comp.stop', '停止') }}</button>
          <button class="link link--danger" type="button" @click="action(row, 'uninstall')">{{ tt('node.comp.uninstall', '卸载') }}</button>
        </template>
      </DataTable>
      <PaginationBar :total="components.length" :page="compPage" :size="compSize"
        @update:page="(p) => (compPage = p)" @update:size="(s) => { compSize = s; compPage = 1 }" />
    </template>

    <template v-else-if="tab === 'logs'">
      <div class="logs__bar">
        <select v-model="logTarget" class="control">
          <option v-for="c in components" :key="c.componentId" :value="c.name">{{ c.name }}</option>
        </select>
        <input v-model="logKeyword" class="control" :placeholder="tt('node.log.keyword', '关键字')" />
        <input v-model="logLevel" class="control" :placeholder="tt('node.log.level', '级别')" />
        <button class="btn btn--primary" type="button" :disabled="logLoading" @click="loadLogs">{{ tt('node.log.search', '检索') }}</button>
      </div>
      <pre class="logs">{{ logs.length ? logs.join('\n') : tt('node.log.empty', '暂无日志') }}</pre>
    </template>

    <template v-else>
      <table class="events">
        <thead><tr>
          <th>{{ tt('node.event.time', '时间') }}</th>
          <th>{{ tt('node.event.type', '类型') }}</th>
          <th>{{ tt('node.event.detail', '详情') }}</th>
          <th>{{ tt('node.event.actor', '操作者') }}</th>
        </tr></thead>
        <tbody>
          <tr v-for="(e, i) in events" :key="i">
            <td>{{ e.createdAt ? formatDate(e.createdAt) : '—' }}</td>
            <td>{{ e.type }}</td>
            <td>{{ e.detail || '—' }}</td>
            <td>{{ e.actor || '—' }}</td>
          </tr>
          <tr v-if="!events.length"><td colspan="4" class="empty">{{ tt('node.noEvents', '暂无事件') }}</td></tr>
        </tbody>
      </table>
    </template>
  </div>

  <DeployComponentDialog v-model:visible="deployVisible" :node-id="nodeId" @deployed="load" />
</template>

<style scoped>
.tabs { display: flex; gap: var(--space-1); margin-bottom: var(--space-3); border-bottom: 1px solid var(--border); }
.tabs__item { padding: var(--space-2) var(--space-3); background: none; border: none; border-bottom: 2px solid transparent; margin-bottom: -1px; color: var(--text-secondary); cursor: pointer; }
.tabs__item.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); font-weight: var(--fw-medium); }
.grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-3); margin-bottom: var(--space-3); }
@media (max-width: 900px) { .grid2 { grid-template-columns: 1fr; } }
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); }
.panel__title { margin: 0 0 var(--space-2); font-size: var(--fs-h3); }
.rejoin-hint { color: var(--text-tertiary); font-size: var(--fs-caption); margin: 0 0 var(--space-3); }
.detail-actions { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: var(--space-2); }
.nav-btns { display: inline-flex; align-items: center; gap: 2px; }
.nav-count { min-width: 44px; text-align: center; color: var(--text-tertiary); font-size: var(--fs-small); }
.btn--icon { padding: 0 var(--space-2); }
.btn--danger { border-color: var(--color-danger); color: var(--color-danger); }
.events { width: 100%; border-collapse: collapse; background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-md); }
.events th, .events td { text-align: start; padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--border); font-size: var(--fs-small); }
.events th { color: var(--text-tertiary); font-weight: var(--fw-medium); }
.events .empty { text-align: center; color: var(--text-tertiary); }
.kv { display: flex; flex-direction: column; gap: var(--space-1); margin: 0; }
.kv div { display: flex; justify-content: space-between; gap: var(--space-3); border-bottom: 1px dashed var(--border); padding-bottom: 2px; }
.kv dt { color: var(--text-tertiary); font-size: var(--fs-small); }
.kv dd { margin: 0; color: var(--text-primary); text-align: right; }
.meter { margin-bottom: var(--space-2); }
.meter__head { display: flex; justify-content: space-between; font-size: var(--fs-caption); color: var(--text-tertiary); margin-bottom: 4px; }
.gpu-grid { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-3); }
@media (max-width: 900px) { .gpu-grid { grid-template-columns: 1fr; } }
.gpu-card { border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-3); }
.gpu-card__head { display: flex; justify-content: space-between; align-items: center; margin-bottom: var(--space-2); }
.gpu-card__name { color: var(--text-primary); font-size: var(--fs-small); }
.gpu-card__meta { display: flex; flex-wrap: wrap; gap: var(--space-3); font-size: var(--fs-caption); color: var(--text-tertiary); }
.gpu-card__meta .tag { border: 1px solid var(--border); border-radius: 999px; padding: 0 8px; }
.logs__bar { display: flex; gap: var(--space-2); margin-bottom: var(--space-2); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.logs { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-3); max-height: 480px; overflow: auto; font-family: ui-monospace, monospace; font-size: var(--fs-mono); white-space: pre-wrap; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; margin-left: var(--space-2); }
.link--danger { color: var(--color-danger); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; display: inline-flex; align-items: center; gap: 4px; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.55; cursor: not-allowed; }
.tag-warn { margin-inline-start: var(--space-2); padding: 0 8px; border-radius: 999px; border: 1px solid var(--color-warning, #d68b00); color: var(--color-warning, #d68b00); font-size: var(--fs-caption); font-weight: normal; }
.tag-ok { margin-inline-start: var(--space-2); padding: 0 8px; border-radius: 999px; border: 1px solid var(--color-success, #2e9e5b); color: var(--color-success, #2e9e5b); font-size: var(--fs-caption); font-weight: normal; }
.tag-info { padding: 0 8px; border-radius: 999px; border: 1px solid var(--color-primary); color: var(--color-primary); font-size: var(--fs-caption); }
.engines-panel { margin-bottom: var(--space-3); }
.engines-hint { margin: 0 0 var(--space-2); }
.engine-name { display: block; }
.engine-id { font-size: var(--fs-caption); color: var(--text-tertiary); }
.fit-panel { margin-bottom: var(--space-3); }
.fit-controls { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-bottom: var(--space-3); }
.fit-ctx { width: 180px; }
.fit-summary { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); margin-bottom: var(--space-2); }
.fit-metric { font-size: var(--fs-small); color: var(--text-secondary); }
.fit-reasons { margin: 0 0 var(--space-2); padding-inline-start: var(--space-4); color: var(--color-warning, #d68b00); font-size: var(--fs-small); }
.cmp { width: 100%; border-collapse: collapse; margin-bottom: var(--space-3); }
.cmp th, .cmp td { text-align: start; padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--border); font-size: var(--fs-small); vertical-align: top; }
.cmp th { color: var(--text-tertiary); font-weight: var(--fw-medium); }
.cmp td:first-child { color: var(--text-tertiary); white-space: nowrap; width: 64px; }
.break { word-break: break-all; }
.copy-btn { border: none; background: none; color: var(--text-tertiary); cursor: pointer; margin-inline-start: 4px; }
.copy-btn:hover { color: var(--color-primary); }
.muted { color: var(--text-tertiary); font-size: var(--fs-caption); }
.role-unknown { color: var(--color-danger, #d33); font-size: var(--fs-caption); margin-left: 4px; }
.panel__actions { display: flex; justify-content: flex-end; }
</style>
