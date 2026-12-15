<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 组件详情：卡片式信息架构（状态/指标优先，时间线与日志全宽）。 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  PhArrowCounterClockwise, PhArrowLeft, PhArrowsClockwise, PhArrowUp, PhChartLine, PhClockCounterClockwise, PhCpu, PhCube, PhGearSix,
  PhInfo, PhPlay, PhRocketLaunch, PhStethoscope, PhStop, PhTerminalWindow, PhTrash, PhDotsThreeVertical
} from '@phosphor-icons/vue'
import { ConfirmDialog, DetailCard, DropdownMenu, LogPanel, PageHeader, RecordNav, StatusTag } from '@/components/common'
import type { DropdownItem } from '@/components/common/DropdownMenu.vue'
import {
  componentAction, deployComponent, diagnoseComponent, getComponent, getComponentImageVersions, getComponentLogs, getComponentMetrics, inspectComponent, removeComponent, retryComponent,
  listComponentsPage, previewComponentImage, rollbackComponent, updateComponentConfig, upgradeComponent,
  type ComponentDiagnose, type ComponentEvent, type ComponentImageVersions, type ComponentMetrics, type ContainerInspect, type ImagePreview
} from '@/api/components'
import { listBaseImagePage, type BaseImageRecord } from '@/api/images'
import type { NodeComponent } from '@/api/nodes'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useRecordNav } from '@/composables/useRecordNav'
import { tt } from '@/utils/i18nText'
import { useDraftFields } from '@/composables/useDraftForm'
import { roleIcon, roleLabel } from '@/utils/componentRole'
import ContainerConsole from '@/components/nodes/ContainerConsole.vue'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatDate, formatBytes } = useLocale()
const id = String(route.params.componentId)
const nav = useRecordNav<{ componentId: string }>({
  id: () => id,
  basePath: '/components',
  getId: (it) => String(it.componentId),
  fetchPage: (ctx) => listComponentsPage({ page: ctx.page, size: ctx.size })
})
const component = ref<NodeComponent | null>(null)
const events = ref<ComponentEvent[]>([])
const logs = ref<string[]>([])
const metrics = ref<ComponentMetrics | null>(null)
const metricsAt = ref(0)
const metricsFailures = ref(0)
const metricsError = ref('')
const nowMs = ref(Date.now())
const metricsStale = computed(() => metrics.value !== null && nowMs.value - metricsAt.value > 15000)
const metricsAgo = computed(() => Math.max(0, Math.round((nowMs.value - metricsAt.value) / 1000)))
let metricsTick = 0
const inspect = ref<ContainerInspect | null>(null)
const removeVisible = ref(false)
const upgradeVisible = ref(false)
const upgradeImage = ref('')
const upgradeTag = ref('')
const upgradeVersions = ref<ComponentImageVersions | null>(null)
const preview = ref<ImagePreview | null>(null)
const imageDialogVisible = ref(false)
const consoleVisible = ref(false)
const configVisible = ref(false)
const configEnv = ref<Array<{ k: string; v: string }>>([])
const configOriginalKeys = ref<string[]>([])
const configCpu = ref<number | null>(null)
const configMemory = ref<number | null>(null)
const configGpu = ref<number | null>(null)
const configLogLevel = ref('')
const configDraft = useDraftFields('component-config-' + id, { configEnv, configCpu, configMemory, configGpu, configLogLevel })
const diagVisible = ref(false)
const diagLoading = ref(false)
const diagnose = ref<ComponentDiagnose | null>(null)
const logLevels = ['debug', 'info', 'warn', 'error']
let timer: ReturnType<typeof setInterval> | null = null

const running = computed(() => ['running', 'deploying'].includes(component.value?.status || ''))
/** 服务端动作白名单；旧接口无白名单时按状态兜底。 */
function allowed(action: string): boolean {
  if (component.value?.allowedActions?.length) return component.value.allowedActions.includes(action)
  const st = component.value?.status || ''
  if (action === 'start') return ['stopped', 'failed', 'unknown'].includes(st)
  if (action === 'stop') return ['running', 'deploying'].includes(st)
  if (action === 'restart') return ['running', 'stopped', 'failed', 'unknown'].includes(st)
  if (action === 'remove') return !component.value?.builtin
  return false
}
const canStart = computed(() => allowed('start'))
const canStop = computed(() => allowed('stop'))
const canRestart = computed(() => allowed('restart'))
const canRemove = computed(() => allowed('remove'))
const statusTone = computed(() => {
  const st = component.value?.status || ''
  if (st === 'running') return 'success' as const
  if (['deploying', 'stopping'].includes(st)) return 'warning' as const
  if (st === 'failed') return 'danger' as const
  return 'neutral' as const
})
const primaryAction = computed(() => {
  if (canStart.value) return { key: 'start', label: tt('node.act.start', '启动'), icon: PhPlay }
  if (canRestart.value) return { key: 'restart', label: tt('node.act.restart', '重启'), icon: PhArrowsClockwise }
  if (canStop.value) return { key: 'stop', label: tt('node.act.stop', '停止'), icon: PhStop }
  return null
})
const moreItems = computed<DropdownItem[]>(() => {
  const items: DropdownItem[] = []
  const primary = primaryAction.value?.key
  if (primary !== 'stop' && canStop.value) items.push({ key: 'stop', label: tt('node.act.stop', '停止'), icon: PhStop })
  if (primary !== 'start' && canStart.value) items.push({ key: 'start', label: tt('node.act.start', '启动'), icon: PhPlay })
  if (primary !== 'restart' && canRestart.value) items.push({ key: 'restart', label: tt('node.act.restart', '重启'), icon: PhArrowsClockwise })
  if (canRestart.value) {
    items.push({ key: 'retry', label: tt('node.act.retry', '重试'), icon: PhArrowsClockwise })
    items.push({ key: 'config', label: tt('node.act.config', '编辑配置'), icon: PhGearSix })
  }
  items.push({ key: 'redeploy', label: tt('node.redeploy', '重新部署'), icon: PhRocketLaunch })
  items.push({ key: 'upgrade', label: tt('node.act.upgrade', '升级镜像'), icon: PhArrowUp })
  if (component.value?.prevImage) items.push({ key: 'rollback', label: tt('node.act.rollback', '回滚上一版本'), icon: PhArrowCounterClockwise })
  if (canRemove.value) items.push({ key: 'remove', label: tt('common.delete', '删除'), icon: PhTrash, danger: true })
  return items
})
function onMore(key: string): void {
  if (['start', 'stop', 'restart'].includes(key)) { void act(key); return }
  if (key === 'retry') { void onRetry(); return }
  if (key === 'redeploy') { void redeploy(); return }
  if (key === 'config') { openConfig(); return }
  if (key === 'upgrade') { void openUpgrade(); return }
  if (key === 'rollback') { void onRollback(); return }
  if (key === 'remove') removeVisible.value = true
}
const resourceText = computed(() => {
  const r = component.value?.resources || {}
  const parts: string[] = []
  if (r.cpu) parts.push(tt('componentDetail.cores', '{n} 核', { n: r.cpu }))
  if (r.memory) parts.push(formatBytes(Number(r.memory) * 1024 * 1024))
  if (r.gpuCount) parts.push(`GPU ${r.gpuCount}`)
  return parts.join(' · ') || '—'
})
const envEntries = computed(() => Object.entries(component.value?.env || {}))
const volumes = computed(() => component.value?.volumes || [])
const appInfo = computed(() => {
  const role = component.value?.role
  const env = component.value?.env || {}
  if (role === 'image-builder') {
    return [
      { k: tt('componentDetail.builderBackend', '构建后端'), v: env.MAAS_BUILDER_BACKEND || '—' },
      { k: tt('componentDetail.registry', '本地仓库'), v: env.MAAS_REGISTRY_URL || '—' },
      { k: tt('componentDetail.imageService', '镜像服务'), v: env.MAAS_IMAGE_URL || '—' },
      { k: tt('componentDetail.contentScan', '内容扫描'), v: env.MAAS_BUILDER_INSPECT === 'true' ? tt('componentDetail.on', '开启') : tt('componentDetail.off', '关闭') }
    ]
  }
  return envEntries.value.filter(([k]) => k.startsWith('MAAS_')).map(([k, v]) => ({ k, v }))
})
const timelineItems = computed(() => events.value.slice().sort((a, b) => (a.createdAt || '').localeCompare(b.createdAt || '')).map((e) => {
  const text = `${e.type} ${e.detail || ''} ${e.reason || ''}`.toLowerCase()
  return {
    label: e.type + (e.detail ? ' · ' + e.detail : ''),
    time: e.createdAt ? formatDate(e.createdAt) : '',
    reason: e.reason || '',
    danger: /fail|error|timeout|unhealthy|oom|失败|错误|异常/.test(text)
  }
}))

async function load(): Promise<void> {
  try {
    const detail = await getComponent(id)
    component.value = detail.component
    events.value = detail.events
  } catch (e) { toast.error((e as Error).message) }
}
async function loadMetrics(): Promise<void> {
  if (document.hidden) return
  metricsTick++
  if (metricsFailures.value >= 2 && metricsTick % 3 !== 0) return
  try {
    metrics.value = await getComponentMetrics(id)
    metricsAt.value = Date.now(); metricsFailures.value = 0; metricsError.value = ''
  } catch (e) {
    metricsFailures.value++
    metricsError.value = (e as Error).message
  }
}
async function loadInspect(): Promise<void> {
  try { inspect.value = await inspectComponent(id) } catch { inspect.value = null }
}
async function loadLogs(): Promise<void> {
  try { const res = await getComponentLogs(id, { tail: 300 }); logs.value = res.lines } catch { /* ignore */ }
}
function stopTimer(): void { if (timer) { clearInterval(timer); timer = null } }
onMounted(async () => {
  await load(); await Promise.all([loadMetrics(), loadInspect(), loadLogs()])
  timer = setInterval(() => { nowMs.value = Date.now(); void loadMetrics(); if (running.value) { void load(); void loadInspect(); void loadLogs() } }, 5000)
})
onBeforeUnmount(stopTimer)

async function act(action: string): Promise<void> {
  try { await componentAction(id, action); toast.success(tt('node.actionSent', '已下发指令')); await load() } catch (e) { toast.error((e as Error).message) }
}
/** 重试（自愈）：按已落库规格重建容器（不存在则重建、存在则替换）。 */
async function onRetry(): Promise<void> {
  try { await retryComponent(id); toast.success(tt('node.retrySent', '已下发重试指令')); await load() } catch (e) { toast.error((e as Error).message) }
}
/** 打开诊断：拉取 DB 元数据 + 节点侧容器实况（停止态也可取）。 */
async function openDiagnose(): Promise<void> {
  diagVisible.value = true
  diagLoading.value = true
  diagnose.value = null
  try { diagnose.value = await diagnoseComponent(id, 200) } catch (e) { toast.error((e as Error).message) } finally { diagLoading.value = false }
}
/** 删除（一步彻底；预置组件禁用）。 */
async function onRemove(): Promise<void> {
  try { await removeComponent(id); toast.success(tt('node.removed', '已删除')); router.push('/components') } catch (e) { toast.error((e as Error).message) } finally { removeVisible.value = false }
}
async function redeploy(): Promise<void> {
  const c = component.value
  if (!c) return
  try {
    const res = await deployComponent(c.nodeId || '', {
      role: c.role || '', name: c.name || c.componentId, image: c.image || '', tag: c.tag || '', replicas: c.replicas,
      env: c.env, volumes: c.volumes, ports: c.ports, resources: c.resources,
      restartPolicy: c.restartPolicy, logLevel: c.logLevel
    }, true)
    toast.success(res.status === 'running' ? tt('node.deployOk', '部署成功，组件运行中') : tt('node.actionSent', '已下发指令'))
    await load()
  } catch (e) { toast.error((e as Error).message) }
}
async function onRollback(): Promise<void> {
  try { await rollbackComponent(id); toast.success(tt('node.actionSent', '已下发指令')); await load() } catch (e) { toast.error((e as Error).message) }
}
function cmpVersion(a: string, b: string): number {
  const pa = a.split(/[.-]/).map((x) => Number(x) || 0)
  const pb = b.split(/[.-]/).map((x) => Number(x) || 0)
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    const d = (pa[i] || 0) - (pb[i] || 0)
    if (d !== 0) return d > 0 ? 1 : -1
  }
  return 0
}
const upgradeVersionsList = computed(() => upgradeVersions.value?.versions?.length ? upgradeVersions.value.versions : [component.value?.tag || ''])
const upgradeDirection = computed(() => {
  const cur = component.value?.tag || ''
  const d = cmpVersion(upgradeTag.value, cur)
  return d > 0 ? 'upgrade' : d < 0 ? 'downgrade' : 'same'
})
async function openUpgrade(): Promise<void> {
  upgradeImage.value = component.value?.image || ''
  upgradeTag.value = component.value?.tag || ''
  preview.value = null
  upgradeVersions.value = null
  upgradeVisible.value = true
  try { upgradeVersions.value = await getComponentImageVersions(id) } catch { /* 不可达回退当前版本 */ }
}
function openConfig(): void {
  const c = component.value
  configEnv.value = Object.entries(c?.env || {}).map(([k, v]) => ({ k, v }))
  configOriginalKeys.value = configEnv.value.map((r) => r.k)
  configCpu.value = c?.resources?.cpu ?? null
  configMemory.value = c?.resources?.memory ?? null
  configGpu.value = c?.resources?.gpuCount ?? null
  configLogLevel.value = c?.logLevel || ''
  configDraft.restore()
  configVisible.value = true
}
function addEnvRow(): void { configEnv.value.push({ k: '', v: '' }) }
function removeEnvRow(i: number): void { configEnv.value.splice(i, 1) }
async function onSaveConfig(): Promise<void> {
  const env: Record<string, string | null> = {}
  const kept = new Set(configEnv.value.map((r) => r.k.trim()).filter(Boolean))
  for (const row of configEnv.value) { const k = row.k.trim(); if (k) env[k] = row.v }
  for (const k of configOriginalKeys.value) { if (!kept.has(k)) env[k] = null }
  const resources = (configCpu.value || configMemory.value || configGpu.value)
    ? { cpu: configCpu.value, memory: configMemory.value, gpuCount: configGpu.value }
    : undefined
  try {
    await updateComponentConfig(id, { env, resources, logLevel: configLogLevel.value || undefined })
    configDraft.clear()
    toast.success(tt('node.configSaved', '配置已保存，正在重建容器'))
    configVisible.value = false
    await load()
  } catch (e) { toast.error((e as Error).message) }
}
async function onPreview(): Promise<void> {
  try { preview.value = await previewComponentImage(upgradeImage.value, upgradeTag.value) } catch (e) { toast.error((e as Error).message) }
}
async function onUpgrade(): Promise<void> {
  try {
    await upgradeComponent(id, { image: upgradeImage.value, tag: upgradeTag.value })
    toast.success(tt('node.actionSent', '已下发指令'))
    upgradeVisible.value = false
    await load()
  } catch (e) { toast.error((e as Error).message) }
}
/** 镜像热点：匹配基础镜像则跳详情，否则弹预览。 */
async function openImage(): Promise<void> {
  const ref = component.value?.imageRef || `${component.value?.image || ''}:${component.value?.tag || ''}`
  const short = (ref.split('/').pop() || '').split(':')[0]
  try {
    const res = await listBaseImagePage({ page: 1, size: 50, keyword: short })
    const hit: BaseImageRecord | undefined = res.items.find((b) => (b.name || '').includes(short))
    if (hit) { router.push(`/images/base-images/${hit.id}`); return }
  } catch { /* ignore */ }
  try { preview.value = await previewComponentImage(component.value?.image || '', component.value?.tag || '') } catch { /* ignore */ }
  imageDialogVisible.value = true
}
</script>

<template>
  <div>
    <PageHeader :title="component?.name || tt('node.componentDetail', '组件详情')" :subtitle="component?.componentId">
      <template #actions>
        <button class="btn" type="button" @click="router.back()"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
        <RecordNav :has-prev="!!nav.prev.value" :has-next="!!nav.next.value" @prev="nav.goPrev" @next="nav.goNext" />
        <button v-if="primaryAction" class="btn btn--primary" type="button" @click="act(primaryAction.key)">
          <component :is="primaryAction.icon" :size="15" />{{ primaryAction.label }}
        </button>
        <button class="btn" type="button" @click="openDiagnose"><PhStethoscope :size="15" />{{ tt('node.act.diagnose', '诊断') }}</button>
        <button class="btn" type="button" @click="consoleVisible = true"><PhTerminalWindow :size="15" />{{ tt('node.console', '控制台') }}</button>
        <DropdownMenu :items="moreItems" @select="onMore">
          <template #trigger>
            <span class="more-trigger" :title="tt('node.moreActions', '更多')" :aria-label="tt('node.moreActions', '更多')">
              <PhDotsThreeVertical :size="16" />
            </span>
          </template>
        </DropdownMenu>
      </template>
    </PageHeader>

    <div class="detail-grid">
      <DetailCard :title="tt('images.overview', '概览')" :icon="PhInfo" :tone="statusTone">
        <template #badge><StatusTag :status="component?.status || ''" type="component" /></template>
        <dl class="kv">
          <dt>{{ tt('node.comp.role', '组件类型') }}</dt>
          <dd class="role-cell"><component :is="roleIcon(component?.role)" :size="16" /> {{ roleLabel(component?.role) }}</dd>
          <dt>{{ tt('node.col.node', '节点') }}</dt>
          <dd><button class="link" type="button" @click="component && router.push(`/nodes/${component.nodeId}`)">{{ component?.nodeHostname || component?.nodeId }}</button>
            <span v-if="component?.nodeArchitecture" class="chip">{{ component.nodeArchitecture }}</span></dd>
          <dt>{{ tt('node.comp.image', '镜像') }}</dt>
          <dd><button class="link mono" type="button" @click="openImage">{{ component?.imageRef || `${component?.image}:${component?.tag}` }}</button></dd>
          <dt>{{ tt('common.createdAt', '创建时间') }}</dt><dd>{{ component?.createdAt ? formatDate(component.createdAt) : '—' }}</dd>
          <dt>{{ tt('node.comp.deployedAt', '部署时间') }}</dt><dd>{{ component?.deployedAt ? formatDate(component.deployedAt) : '—' }}</dd>
          <dt>{{ tt('common.updatedAt', '更新时间') }}</dt><dd>{{ component?.updatedAt ? formatDate(component.updatedAt) : '—' }}</dd>
        </dl>
        <p v-if="component?.errorMessage" class="callout" :class="component.status === 'failed' ? 'callout--danger' : 'callout--warning'">
          <strong>{{ component.status === 'failed' ? tt('node.comp.error', '错误') : tt('node.comp.lastError', '最近错误') }}</strong>{{ component.errorMessage }}
        </p>
      </DetailCard>

      <DetailCard :title="tt('node.comp.metrics', '实时指标')" :icon="PhChartLine" tone="primary">
        <template #actions>
          <button class="icon-btn" type="button" :title="tt('common.refresh', '刷新')" :aria-label="tt('common.refresh', '刷新')" @click="loadMetrics"><PhArrowsClockwise :size="15" /></button>
        </template>
        <p v-if="!metrics && metricsFailures >= 3" class="bad">
          {{ metricsError || tt('node.comp.noMetrics', '指标不可用') }}
          <button class="link" type="button" @click="loadMetrics">{{ tt('common.retry', '重试') }}</button>
        </p>
        <p v-else-if="!metrics" class="muted">{{ tt('node.comp.metricsLoading', '正在获取指标…') }}</p>
        <div v-else class="meters">
          <p v-if="metricsStale" class="stale">{{ tt('node.comp.metricsStale', '数据可能延迟（更新于 {s} 秒前）', { s: metricsAgo }) }}</p>
          <div class="meter" :class="{ warn: metrics.cpuPercent > 90 }">
            <div class="meter__head"><span>CPU</span><span>{{ metrics.cpuPercent }}%</span></div>
            <div class="meter__bar"><i :style="{ width: Math.min(100, metrics.cpuPercent) + '%' }" /></div>
          </div>
          <div class="meter" :class="{ warn: metrics.memPercent > 90 }">
            <div class="meter__head"><span>MEM</span><span>{{ formatBytes(metrics.memUsedBytes) }} / {{ metrics.memLimitBytes ? formatBytes(metrics.memLimitBytes) : '∞' }}（{{ metrics.memPercent }}%）</span></div>
            <div class="meter__bar"><i :style="{ width: Math.min(100, metrics.memPercent) + '%' }" /></div>
          </div>
        </div>
      </DetailCard>

      <DetailCard :title="tt('node.comp.runtime', '资源与端口')" :icon="PhCpu">
        <dl class="kv">
          <dt>{{ tt('node.comp.reserve', '资源预留') }}</dt><dd>{{ resourceText }}</dd>
          <dt>{{ tt('node.comp.replicas', '副本') }}</dt><dd>{{ component?.replicas }}</dd>
          <dt>{{ tt('node.comp.restartPolicy', '重启策略') }}</dt><dd>{{ component?.restartPolicy || inspect?.restartPolicy || '—' }}</dd>
          <dt>{{ tt('node.comp.ports', '端口') }}</dt>
          <dd><span v-for="p in (component?.ports || [])" :key="p.containerPort" class="chip">{{ p.containerPort }}/{{ p.protocol || 'tcp' }}</span><span v-if="!(component?.ports || []).length">—</span></dd>
          <dt>{{ tt('node.comp.volumes', '挂载卷') }}</dt>
          <dd><span v-for="v in volumes" :key="v" class="chip mono">{{ v }}</span><span v-if="!volumes.length">—</span></dd>
        </dl>
      </DetailCard>

      <DetailCard :title="tt('node.comp.imageContainer', '镜像与容器')" :icon="PhCube" tone="primary">
        <template #actions>
          <button class="icon-btn" type="button" :title="tt('node.act.diagnose', '诊断')" :aria-label="tt('node.act.diagnose', '诊断')" @click="openDiagnose"><PhStethoscope :size="15" /></button>
          <button class="icon-btn" type="button" :title="tt('node.console', '控制台')" :aria-label="tt('node.console', '控制台')" @click="consoleVisible = true"><PhTerminalWindow :size="15" /></button>
        </template>
        <dl class="kv">
          <dt>{{ tt('node.comp.image', '镜像') }}</dt><dd class="mono">{{ component?.imageRef || `${component?.image}:${component?.tag}` }}</dd>
          <dt>Digest</dt><dd class="mono">{{ inspect?.imageDigest || component?.imageDigest || '—' }}</dd>
          <dt>{{ tt('images.platform', '平台') }}</dt><dd>{{ inspect?.imagePlatform || component?.imagePlatform || '—' }}</dd>
          <template v-if="inspect">
            <dt>{{ tt('node.comp.containerId', '容器 ID') }}</dt><dd class="mono">{{ inspect.containerId || component?.containerId || '—' }}</dd>
            <dt>{{ tt('common.status', '状态') }}</dt><dd>{{ inspect.status || '—' }}</dd>
            <dt>{{ tt('node.comp.startedAt', '启动时间') }}</dt><dd>{{ inspect.startedAt ? formatDate(inspect.startedAt) : (component?.lastStartedAt ? formatDate(component.lastStartedAt) : '—') }}</dd>
            <dt>{{ tt('node.comp.health', '健康') }}</dt><dd>{{ inspect.health || '—' }}</dd>
          </template>
        </dl>
        <p v-if="!inspect" class="muted">{{ tt('node.comp.noInspect', '暂无容器信息（节点离线或组件未运行）') }}</p>
        <div class="row-actions"><button class="btn" type="button" @click="openImage">{{ tt('node.comp.viewImage', '查看镜像') }}</button></div>
      </DetailCard>

      <DetailCard :title="tt('node.comp.application', '应用信息')" :icon="PhGearSix" tone="info">
        <p v-if="!appInfo.length" class="muted">—</p>
        <dl v-else class="kv">
          <template v-for="item in appInfo" :key="item.k"><dt>{{ item.k }}</dt><dd class="mono">{{ item.v }}</dd></template>
        </dl>
      </DetailCard>

      <DetailCard :title="tt('node.comp.env', '环境变量')" :icon="PhTerminalWindow">
        <template #actions>
          <button class="icon-btn" type="button" :title="tt('node.act.config', '编辑配置')" :aria-label="tt('node.act.config', '编辑配置')" :disabled="!canRestart" @click="openConfig"><PhGearSix :size="15" /></button>
        </template>
        <p v-if="!envEntries.length" class="muted">—</p>
        <div v-else class="env-scroll">
          <table class="tbl">
            <tbody><tr v-for="[k, v] in envEntries" :key="k"><td class="mono key">{{ k }}</td><td class="mono">{{ v }}</td></tr></tbody>
          </table>
        </div>
      </DetailCard>

      <DetailCard :title="tt('node.comp.events', '事件时间线')" :icon="PhClockCounterClockwise" tone="info" full-width>
        <p v-if="!timelineItems.length" class="muted">{{ tt('node.comp.noEvents', '暂无事件') }}</p>
        <div v-else class="timeline-scroll">
          <ol class="tl">
            <li v-for="(e, i) in timelineItems" :key="i" class="tl__item" :class="{ 'tl__item--danger': e.danger }">
              <div class="tl__head"><span class="tl__label">{{ e.label }}</span><span class="tl__time">{{ e.time }}</span></div>
              <div v-if="e.reason" class="tl__reason bad">{{ e.reason }}</div>
            </li>
          </ol>
        </div>
      </DetailCard>

      <DetailCard :title="tt('node.comp.logs', '日志')" :icon="PhTerminalWindow" full-width>
        <LogPanel :lines="logs" :empty-text="tt('node.comp.noLogs', '暂无日志')" />
      </DetailCard>
    </div>

    <Teleport to="body">
      <div v-if="configVisible" class="dialog-overlay" @mousedown.self="configVisible = false">
        <div class="dialog-box">
          <h3 class="dialog-title">{{ tt('node.act.config', '编辑配置') }}</h3>
          <p class="muted cfg-hint">{{ tt('node.configHint', '保存后将重建容器以生效（短暂中断）') }}</p>
          <div class="cfg-block">
            <div class="cfg-head"><span>{{ tt('node.comp.env', '环境变量') }}</span><button class="btn" type="button" @click="addEnvRow">+ {{ tt('node.configAddEnv', '新增') }}</button></div>
            <div v-for="(row, i) in configEnv" :key="i" class="cfg-env-row">
              <input v-model="row.k" class="control cfg-k" placeholder="KEY" />
              <input v-model="row.v" class="control" placeholder="value" />
              <button class="link" type="button" @click="removeEnvRow(i)">×</button>
            </div>
            <p v-if="!configEnv.length" class="muted">—</p>
          </div>
          <div class="cfg-grid">
            <label class="field"><span>CPU ({{ tt('node.comp.cores', '核') }})</span><input v-model.number="configCpu" type="number" min="0" step="0.5" class="control" /></label>
            <label class="field"><span>{{ tt('node.comp.memoryMib', '内存 (MiB)') }}</span><input v-model.number="configMemory" type="number" min="0" step="64" class="control" /></label>
            <label class="field"><span>GPU</span><input v-model.number="configGpu" type="number" min="0" class="control" /></label>
            <label class="field"><span>{{ tt('node.comp.logLevel', '日志级别') }}</span>
              <select v-model="configLogLevel" class="control"><option value="">—</option><option v-for="l in logLevels" :key="l" :value="l">{{ l }}</option></select>
            </label>
          </div>
          <div class="dialog-actions">
            <button class="btn" type="button" @click="configVisible = false">{{ tt('common.cancel', '取消') }}</button>
            <button class="btn btn--primary" type="button" @click="onSaveConfig">{{ tt('common.save', '保存') }}</button>
          </div>
        </div>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="upgradeVisible" class="dialog-overlay" @mousedown.self="upgradeVisible = false">
        <div class="dialog-box">
          <h3 class="dialog-title">{{ tt('node.act.upgrade', '升级镜像') }}</h3>
          <label class="field"><span>{{ tt('node.comp.image', '镜像') }}</span><input v-model="upgradeImage" class="control mono" readonly /></label>
          <label class="field"><span>{{ tt('node.comp.tag', '版本') }} <em class="dir" :class="upgradeDirection">{{ upgradeDirection === 'upgrade' ? tt('node.upgradeDirUp', '升级') : upgradeDirection === 'downgrade' ? tt('node.upgradeDirDown', '降级') : tt('node.upgradeDirSame', '当前版本') }}</em></span>
            <select v-model="upgradeTag" class="control">
              <option v-for="v in upgradeVersionsList" :key="v" :value="v">{{ v }}{{ v === component?.tag ? tt('componentDetail.currentTag', ' (当前)') : '' }}</option>
            </select>
          </label>
          <div class="preview">
            <button class="btn" type="button" @click="onPreview">{{ tt('node.act.preview', '预览') }}</button>
            <span v-if="preview" class="muted mono">{{ preview.reachable ? (preview.digest || '') : tt('componentDetail.registryUnreachable', 'registry 不可达') }} {{ (preview.platforms || []).join(',') }}</span>
          </div>
          <div class="dialog-actions">
            <button class="btn" type="button" @click="upgradeVisible = false">{{ tt('common.cancel', '取消') }}</button>
            <button class="btn btn--primary" type="button" @click="onUpgrade">{{ tt('node.deployConfirm', '确认') }}</button>
          </div>
        </div>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="imageDialogVisible" class="dialog-overlay" @mousedown.self="imageDialogVisible = false">
        <div class="dialog-box">
          <h3 class="dialog-title">{{ tt('node.comp.imageSection', '镜像') }}</h3>
          <dl class="kv">
            <dt>{{ tt('node.comp.image', '镜像') }}</dt><dd class="mono">{{ component?.imageRef || `${component?.image}:${component?.tag}` }}</dd>
            <dt>Digest</dt><dd class="mono">{{ preview?.digest || '—' }}</dd>
            <dt>{{ tt('images.platform', '平台') }}</dt><dd>{{ (preview?.platforms || []).join(', ') || '—' }}</dd>
          </dl>
          <div class="dialog-actions"><button class="btn btn--primary" type="button" @click="imageDialogVisible = false">{{ tt('common.close', '关闭') }}</button></div>
        </div>
      </div>
    </Teleport>

    <ContainerConsole v-if="component" :visible="consoleVisible" :component-id="id" :component-name="component.name"
      :status="component.status" @close="consoleVisible = false" />

    <Teleport to="body">
      <div v-if="diagVisible" class="dialog-overlay" @mousedown.self="diagVisible = false">
        <div class="dialog-box dialog-box--wide">
          <h3 class="dialog-title">{{ tt('node.act.diagnose', '诊断') }}</h3>
          <p v-if="diagLoading" class="muted">{{ tt('node.diag.loading', '正在采集容器诊断…') }}</p>
          <template v-else-if="diagnose">
            <p v-if="diagnose.containerError" class="bad">{{ diagnose.containerError }}</p>
            <dl class="kv">
              <dt>{{ tt('node.col.node', '节点') }}</dt><dd class="mono">{{ diagnose.nodeId || '—' }}</dd>
              <dt>{{ tt('common.status', '状态') }}</dt>
              <dd>{{ diagnose.status || '—' }}<span v-if="diagnose.container && !diagnose.container.exists">（{{ tt('node.diag.missing', '容器不存在') }}）</span></dd>
              <template v-if="diagnose.container">
                <dt>{{ tt('node.diag.containerStatus', '容器状态') }}</dt><dd>{{ diagnose.container.status || '—' }}<span v-if="diagnose.container.health"> / {{ diagnose.container.health }}</span></dd>
                <dt>{{ tt('node.diag.exitCode', '退出码') }}</dt><dd>{{ diagnose.container.exitCode ?? '—' }}<span v-if="diagnose.container.oomKilled" class="bad"> OOM</span></dd>
                <dt>{{ tt('node.diag.restartCount', '重启次数') }}</dt><dd>{{ diagnose.container.restartCount ?? '—' }}</dd>
                <dt>{{ tt('node.comp.image', '镜像') }}</dt><dd class="mono">{{ diagnose.container.image || '—' }}</dd>
                <dt>{{ tt('node.diag.privileged', '特权') }}</dt><dd>{{ diagnose.container.privileged ? 'yes' : 'no' }}</dd>
                <dt>{{ tt('node.comp.volumes', '挂载卷') }}</dt>
                <dd><span v-for="b in (diagnose.container.binds || [])" :key="b" class="chip mono">{{ b }}</span><span v-if="!(diagnose.container.binds || []).length">—</span></dd>
              </template>
              <template v-if="diagnose.container && diagnose.container.error">
                <dt>{{ tt('node.comp.error', '错误') }}</dt><dd class="bad">{{ diagnose.container.error }}</dd>
              </template>
            </dl>
            <div class="diag-logs">
              <p class="muted">{{ tt('node.comp.logs', '日志') }}</p>
              <LogPanel :lines="diagnose.container?.logs || []" :empty-text="tt('node.comp.noLogs', '暂无日志')" />
            </div>
          </template>
          <div class="dialog-actions">
            <button class="btn" type="button" :disabled="!canRestart" @click="onRetry">{{ tt('node.act.retry', '重试') }}</button>
            <button class="btn btn--primary" type="button" @click="diagVisible = false">{{ tt('common.close', '关闭') }}</button>
          </div>
        </div>
      </div>
    </Teleport>


    <div class="record-nav-bottom">
      <RecordNav :has-prev="!!nav.prev.value" :has-next="!!nav.next.value" @prev="nav.goPrev" @next="nav.goNext" />
    </div>

    <ConfirmDialog v-model:visible="removeVisible" :title="tt('node.hardRemove', '彻底删除')"
      :message="tt('node.deleteConfirm', '确定删除组件「{name}」？将卸载容器并删除记录。', { name: component?.name || '' })" danger @confirm="onRemove" />
  </div>
</template>

<style scoped>
.record-nav-bottom { display: flex; justify-content: center; margin: var(--space-3) 0; }
.detail-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-4); align-items: start; }
@media (max-width: 1100px) { .detail-grid { grid-template-columns: minmax(0, 1fr); } }
.more-trigger { display: inline-flex; align-items: center; justify-content: center; }
.icon-btn { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-secondary); cursor: pointer; }
.icon-btn:hover:not(:disabled) { color: var(--text-primary); background: var(--bg-hover); }
.icon-btn:disabled { opacity: 0.45; cursor: not-allowed; }
.callout { margin: var(--space-3) 0 0; padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); font-size: var(--fs-small); word-break: break-all; }
.callout--danger { color: var(--color-danger); background: var(--color-danger-soft); border: 1px solid color-mix(in srgb, var(--color-danger) 35%, transparent); }
.callout--warning { color: var(--color-warning); background: var(--color-warning-soft); border: 1px solid color-mix(in srgb, var(--color-warning) 35%, transparent); }
.callout strong { margin-right: var(--space-2); }
.env-scroll { max-height: 280px; overflow: auto; }
.timeline-scroll { max-height: 380px; overflow: auto; padding-right: var(--space-1); }
.kv { display: grid; grid-template-columns: 140px 1fr; gap: var(--space-1) var(--space-3); margin: 0; }
.kv dt { color: var(--text-secondary); }
.kv dd { margin: 0; word-break: break-all; }
.role-cell { display: inline-flex; align-items: center; gap: 6px; }
.mono { font-family: var(--font-mono, monospace); }
.chip { display: inline-block; margin: 0 4px 4px 0; padding: 0 6px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl td { text-align: left; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); vertical-align: top; }
.key { width: 260px; color: var(--text-secondary); }
.meters { display: flex; flex-direction: column; gap: var(--space-3); }
.meter__head { display: flex; justify-content: space-between; font-size: var(--fs-small); color: var(--text-secondary); }
.meter__bar { height: 8px; background: var(--bg-subtle, var(--border)); border-radius: 999px; overflow: hidden; margin-top: 4px; }
.meter__bar i { display: block; height: 100%; background: var(--color-primary); }
.meter.warn .meter__bar i { background: var(--color-danger); }
.meter.warn .meter__head { color: var(--color-danger); }
.tl { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--space-2); }
.tl__item { border-left: 2px solid var(--border); padding-left: var(--space-2); }
.tl__item--danger { border-left-color: var(--color-danger); }
.tl__head { display: flex; justify-content: space-between; gap: var(--space-2); }
.tl__label { font-weight: 500; }
.tl__time { color: var(--text-secondary); font-size: var(--fs-small); }
.tl__reason { font-size: var(--fs-small); }
.row-actions { margin-top: var(--space-2); }
.muted { color: var(--text-secondary); }
.bad { color: var(--color-danger); }
.field { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.dialog-overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: rgba(0,0,0,0.4); }
.dialog-box { width: min(560px, 92vw); background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); display: flex; flex-direction: column; gap: var(--space-3); }
.dialog-box--wide { width: min(760px, 94vw); max-height: 86vh; overflow: auto; }
.diag-logs { display: flex; flex-direction: column; gap: var(--space-1); }
.diag-logs .muted { margin: 0; }
.dialog-title { margin: 0; font-size: var(--fs-h4); }
.dialog-actions { display: flex; justify-content: flex-end; gap: var(--space-2); }
.preview { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; }
.stale { margin: 0; font-size: var(--fs-small); color: var(--color-warning, #d97706); }
.dir { font-style: normal; font-size: var(--fs-small); padding: 0 6px; border-radius: 999px; border: 1px solid var(--border); }
.dir.upgrade { color: var(--color-success); border-color: var(--color-success); }
.dir.downgrade { color: var(--color-warning, #d97706); border-color: var(--color-warning, #d97706); }
.cfg-hint { margin: 0; font-size: var(--fs-small); }
.cfg-block { display: flex; flex-direction: column; gap: var(--space-1); max-height: 200px; overflow: auto; }
.cfg-head { display: flex; justify-content: space-between; align-items: center; color: var(--text-secondary); font-size: var(--fs-small); }
.cfg-env-row { display: flex; gap: var(--space-2); align-items: center; }
.cfg-k { width: 200px; }
.cfg-grid { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-2); }
select.control { height: var(--control-height); }
</style>
