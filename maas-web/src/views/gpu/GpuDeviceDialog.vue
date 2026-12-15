<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU 卡详情：实时 / 趋势 / 进程（容器快照 + 10s 刷新）。 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { FloatingPanel, LineChart, ProgressBar, RecordNav, StatusTag } from '@/components/common'
import type { LineSeries, LineRefLine } from '@/components/common'
import {
  getGpuDevice, getGpuMetrics, killGpuProcess, type GpuContainer, type GpuDevice, type GpuMetricPoint
} from '@/api/gpu'
import { useLocale } from '@/composables/useLocale'
import { useToast } from '@/composables/useToast'
import GpuAllowanceDialog from '@/components/gpu/GpuAllowanceDialog.vue'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  visible: boolean
  nodeId: string
  hostname?: string
  deviceIndex: number
  device?: GpuDevice
  /** 是否有上/下一条（跨节点设备导航）。 */
  hasPrev?: boolean
  hasNext?: boolean
  /** 位置显示（如 3 / 12）。 */
  position?: string
  /** 从卡片入口指定初始 Tab。 */
  initialTab?: 'realtime' | 'trend' | 'process'
  /** 是否最小化。 */
  minimized?: boolean
  /** 当前设备级未纳管基线（字节）。 */
  allowanceBytes?: number
}>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'prev'): void
  (e: 'next'): void
  (e: 'allowance-saved'): void
  (e: 'update:minimized', value: boolean): void
  (e: 'restore'): void
}>()

const toast = useToast()
const { formatBytes } = useLocale()

const tab = ref<'realtime' | 'trend' | 'process'>('realtime')
const range = ref<'5m' | '1h' | '24h'>('1h')
const points = ref<GpuMetricPoint[]>([])
const trendLoading = ref(false)
const trendError = ref('')
const detailError = ref('')
const detailLoading = ref(false)
const current = ref<GpuDevice | undefined>(props.device)
const lastUpdatedAt = ref(0)
const allowanceVisible = ref(false)
let pollTimer: ReturnType<typeof setInterval> | null = null
let detailSeq = 0
let trendSeq = 0

/** 当前设备（打开时优先用接口最新快照）。 */
const activeDevice = computed(() => current.value ?? props.device)
/** 容器快照；旧数据无快照时降级为原始 GPU PID。 */
const containers = computed<GpuContainer[]>(() => {
  const list = activeDevice.value?.containers ?? []
  if (list.length) return list
  const pids = activeDevice.value?.pids ?? []
  if (!pids.length) return []
  return [{
    name: tt('gpu.containerMissing', 'GPU 进程（容器信息未上报）'),
    componentId: undefined,
    taskId: undefined,
    runtimeType: undefined,
    pids,
    vramUsedBytes: undefined
  }]
})
const processCount = computed(() => containers.value.reduce((n, c) => n + (c.pids?.length ?? 0), 0))
const lastUpdatedLabel = computed(() => lastUpdatedAt.value
  ? new Date(lastUpdatedAt.value).toLocaleTimeString()
  : '—')
/** 最近心跳超过 60s 时提示数据可能过期。 */
const isStale = computed(() => {
  const seen = activeDevice.value?.lastSeenAt
  return !!seen && Date.now() - new Date(seen).getTime() > 60_000
})

const pct = (v: number): string => `${v.toFixed(2)}%`
const celsius = (v: number): string => `${v.toFixed(1)}℃`
const watt = (v: number): string => `${v.toFixed(1)}W`

/** 图1：利用率（共享 0–100% 纵轴）。 */
const UTIL_SERIES: LineSeries[] = [
  { key: 'gpuUtilization', label: tt('gpu.util', '利用率%'), color: 'var(--color-primary)', axis: 'left', unit: '%', format: pct },
  { key: 'memoryUtilization', label: tt('gpu.memUtil', '显存%'), color: 'var(--color-success)', axis: 'left', unit: '%', format: pct }
]
/** 图2：温度（左轴 ℃）+ 功率（右轴 W）。 */
const THERMAL_SERIES: LineSeries[] = [
  { key: 'temperatureCelsius', label: tt('gpu.temp', '温度'), color: 'var(--color-warning)', axis: 'left', unit: '℃', format: celsius },
  { key: 'powerWatts', label: tt('gpu.power', '功率'), color: 'var(--color-danger)', axis: 'right', unit: 'W', format: watt }
]
/** 温度阈值参考线。 */
const TEMP_REFS: LineRefLine[] = [{ axis: 'left', value: 85, label: '85℃' }]

/** 时间范围 → {from,to,step}。 */
const rangeParams = computed(() => {
  const to = Date.now()
  const cfg = range.value === '5m' ? [5 * 60_000, 15] : range.value === '1h' ? [60 * 60_000, 15] : [24 * 3600_000, 60]
  return { from: to - cfg[0], to, step: cfg[1] }
})

const usagePercent = computed(() => {
  const d = activeDevice.value
  if (!d || !d.vramTotalBytes) return 0
  return Math.min(100, Math.round((d.vramUsedBytes / d.vramTotalBytes) * 1000) / 10)
})

/** 加载单卡最新快照；auto=true 为轮询静默刷新。 */
async function loadDetail(auto = false): Promise<void> {
  if (!props.visible) return
  const seq = ++detailSeq
  detailError.value = ''
  if (!auto) detailLoading.value = true
  try {
    const device = await getGpuDevice(props.nodeId, props.deviceIndex)
    if (seq !== detailSeq || !props.visible) return
    current.value = device
    lastUpdatedAt.value = Date.now()
  } catch (e) {
    if (seq !== detailSeq) return
    detailError.value = (e as Error).message
    if (!auto) toast.error(detailError.value)
  } finally {
    if (seq === detailSeq) detailLoading.value = false
  }
}

/** 加载趋势；范围/设备切换时以最后一次请求为准。 */
async function loadTrend(): Promise<void> {
  const seq = ++trendSeq
  trendLoading.value = true
  trendError.value = ''
  try {
    const next = await getGpuMetrics(props.nodeId, props.deviceIndex, rangeParams.value)
    if (seq === trendSeq) points.value = next
  } catch (e) {
    if (seq === trendSeq) trendError.value = (e as Error).message
  } finally {
    if (seq === trendSeq) trendLoading.value = false
  }
}

function onRange(r: '5m' | '1h' | '24h'): void {
  range.value = r
  void loadTrend()
}

function onTab(t: 'realtime' | 'trend' | 'process'): void {
  tab.value = t
  if (t === 'trend' && !points.value.length) void loadTrend()
}

/** 手动刷新当前 tab。 */
function refreshNow(): void {
  void loadDetail(false)
  if (tab.value === 'trend') void loadTrend()
}

/** 终止某容器的 GPU 活跃进程（二次确认）。 */
async function onKill(c: GpuContainer): Promise<void> {
  const pids = c.pids ?? []
  if (!pids.length) return
  const name = c.name || c.componentId || 'GPU process'
  if (!window.confirm(tt('gpu.killConfirm', '终止 {n} 个进程？\n容器: {name}\nPID: {pids}', {
    n: String(pids.length), name, pids: pids.join(', ')
  }))) return
  try {
    await killGpuProcess(props.nodeId, props.deviceIndex, pids, 'TERM')
    toast.success(tt('gpu.killSent', '已下发终止'))
    await loadDetail(true)
  } catch (e) {
    const status = (e as { response?: { status?: number } }).response?.status
    if (status === 403) toast.error(tt('gpu.killForbidden', '无权限终止该进程'))
    else toast.error((e as Error).message)
  }
}

/** 时间标签：24h 显示月日，短范围显示时分秒。 */
function timeLabel(v: unknown): string {
  const d = new Date(String(v))
  if (Number.isNaN(d.getTime())) return String(v ?? '')
  const pad = (n: number): string => String(n).padStart(2, '0')
  const time = `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
  return range.value === '24h'
    ? `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${time.slice(0, 5)}`
    : time
}

function syncFromProp(): void {
  current.value = props.device
  lastUpdatedAt.value = props.device?.lastSeenAt ? new Date(props.device.lastSeenAt).getTime() : 0
}

function stopPolling(): void {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

function startPolling(): void {
  stopPolling()
  pollTimer = setInterval(() => {
    if (!document.hidden) void loadDetail(true)
  }, 10_000)
}

function onVisibility(): void {
  if (!props.visible) return
  if (document.hidden) {
    stopPolling()
  } else {
    void loadDetail(true)
    startPolling()
  }
}

watch(() => props.visible, (open) => {
  if (open) {
    tab.value = props.initialTab || 'realtime'
    points.value = []
    detailError.value = ''
    trendError.value = ''
    syncFromProp()
    void loadDetail()
    startPolling()
  } else {
    stopPolling()
  }
}, { immediate: true })

watch(() => props.initialTab, (next) => {
  if (props.visible && next) tab.value = next
})

/** 切换设备（上下翻页）时清空旧数据并按当前 tab 重载。 */
watch(() => [props.nodeId, props.deviceIndex], () => {
  points.value = []
  detailError.value = ''
  trendError.value = ''
  syncFromProp()
  if (!props.visible) return
  void loadDetail()
  if (tab.value === 'trend') void loadTrend()
})

/** 键盘 ←/→ 切换上/下一台设备（输入控件内不拦截）。 */
function onKey(e: KeyboardEvent): void {
  if (!props.visible) return
  const el = e.target as HTMLElement | null
  const tag = el?.tagName?.toLowerCase()
  if (tag === 'input' || tag === 'textarea' || tag === 'select' || el?.isContentEditable) return
  if (e.key === 'ArrowLeft') { emit('prev'); e.preventDefault() }
  else if (e.key === 'ArrowRight') { emit('next'); e.preventDefault() }
}
onMounted(() => {
  window.addEventListener('keydown', onKey)
  document.addEventListener('visibilitychange', onVisibility)
})
onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKey)
  document.removeEventListener('visibilitychange', onVisibility)
  stopPolling()
  detailSeq += 1
  trendSeq += 1
})
</script>

<template>
  <FloatingPanel :visible="visible" :minimized="minimized" storage-key="gpu-device-v2"
    :title="`GPU ${deviceIndex} · ${hostname || nodeId}`" :width="960" :height="760"
    @close="emit('close')" @update:minimized="emit('update:minimized', $event)" @restore="emit('restore')">
    <template #actions>
      <RecordNav icon-only direction="horizontal" :has-prev="hasPrev" :has-next="hasNext" :position="position"
        @prev="emit('prev')" @next="emit('next')" />
    </template>
    <div class="gd">
      <div class="gd__tabs">
        <button class="tabs__item" :class="{ 'is-active': tab === 'realtime' }" @click="onTab('realtime')">{{ tt('gpu.tab.realtime', '实时') }}</button>
        <button class="tabs__item" :class="{ 'is-active': tab === 'trend' }" @click="onTab('trend')">{{ tt('gpu.tab.trend', '趋势') }}</button>
        <button class="tabs__item" :class="{ 'is-active': tab === 'process' }" @click="onTab('process')">{{ tt('gpu.tab.process', '进程') }}</button>
      </div>

      <div class="gd__meta">
        <span :class="{ 'is-stale': isStale }">
          {{ tt('gpu.lastUpdated', '最后更新') }} {{ lastUpdatedLabel }}
          <template v-if="isStale"> · {{ tt('gpu.stale', '数据可能已过期') }}</template>
        </span>
        <button class="link" type="button" @click="refreshNow">{{ tt('common.refresh', '刷新') }}</button>
      </div>

      <div v-if="tab === 'realtime'" class="gd__body" :aria-busy="detailLoading">
        <p v-if="detailError" class="gd__error">{{ detailError }} <button class="link" type="button" @click="refreshNow">{{ tt('common.retry', '重试') }}</button></p>
        <div v-if="activeDevice" class="kv">
          <div><dt>{{ tt('gpu.vendor', '厂商') }}</dt><dd>{{ activeDevice.vendor || '—' }} {{ activeDevice.arch || '' }}</dd></div>
          <div><dt>{{ tt('gpu.util', '利用率') }}</dt><dd>{{ activeDevice.utilPercent ?? 0 }}%</dd></div>
          <div><dt>{{ tt('gpu.temp', '温度') }}</dt><dd>{{ activeDevice.tempC ?? '—' }}℃</dd></div>
          <div><dt>{{ tt('gpu.power', '功率') }}</dt><dd>{{ activeDevice.powerW ?? '—' }}W</dd></div>
          <div><dt>{{ tt('gpu.vram', '显存') }}</dt><dd>{{ formatBytes(activeDevice.vramUsedBytes) }} / {{ formatBytes(activeDevice.vramTotalBytes) }}</dd></div>
          <div><dt>{{ tt('common.status', '状态') }}</dt><dd><StatusTag :status="activeDevice.state || 'active'" type="gpu" /></dd></div>
        </div>
        <div class="gd__progress"><ProgressBar :value="usagePercent" status="default" /></div>
        <div class="allowance-row">
          <span>{{ tt('gpu.allowance.label', '未纳管基线') }}：{{ allowanceBytes ? formatBytes(allowanceBytes) : tt('gpu.allowance.none', '未设置') }}</span>
          <button class="link" type="button" @click="allowanceVisible = true">{{ tt('gpu.allowance.manage', '管理基线') }}</button>
        </div>
        <h4 class="gd__sub">{{ tt('gpu.containers', '占用容器/任务') }}</h4>
        <div v-if="containers.length" class="tbl">
          <div class="tbl__head tbl__head--realtime"><span>{{ tt('gpu.containerName', '容器') }}</span><span>{{ tt('gpu.runtimeTypeLabel', '运行时') }}</span><span>{{ tt('gpu.task', '任务') }}</span><span>PID</span><span>{{ tt('gpu.vram', '显存') }}</span></div>
          <div v-for="c in containers" :key="(c.componentId || c.name || '') + (c.taskId || '') + (c.pids || []).join(',')" class="tbl__row tbl__row--realtime">
            <span :title="c.componentId">{{ c.name || c.componentId || '—' }}</span>
            <span class="muted">{{ c.runtimeType || '—' }}</span>
            <span class="muted">{{ c.taskId && c.taskId !== c.name ? c.taskId : '—' }}</span>
            <span class="mono">{{ (c.pids || []).join(', ') || '—' }}</span>
            <span class="muted">{{ c.vramUsedBytes == null ? '—' : formatBytes(c.vramUsedBytes) }}</span>
          </div>
        </div>
        <p v-else-if="!detailLoading" class="muted">{{ tt('gpu.noProcess', '未检测到 GPU 活跃进程') }}</p>
        <p v-else class="muted">{{ tt('common.loading', '加载中...') }}</p>
      </div>

      <div v-else-if="tab === 'trend'" class="gd__body gd__trend" :aria-busy="trendLoading">
        <div class="gd__range">
          <button v-for="r in (['5m', '1h', '24h'] as const)" :key="r" class="btn" :class="{ 'btn--primary': range === r }" @click="onRange(r)">{{ r }}</button>
        </div>
        <p v-if="trendError" class="gd__error">{{ trendError }} <button class="link" type="button" @click="loadTrend">{{ tt('common.retry', '重试') }}</button></p>
        <template v-if="points.length">
          <div class="gd__chart-panel">
            <h4 class="gd__chart-title">{{ tt('gpu.trendUtil', '利用率趋势') }}</h4>
            <LineChart fill :series="UTIL_SERIES" :points="points" x-field="time" :x-format="timeLabel"
              :base-range="{ left: [0, 100] }" :left-format="pct" :max-points="2000" :height="160" />
          </div>
          <div class="gd__chart-panel">
            <h4 class="gd__chart-title">{{ tt('gpu.trendThermal', '温度 / 功率趋势') }}</h4>
            <LineChart fill :series="THERMAL_SERIES" :points="points" x-field="time" :x-format="timeLabel"
              :base-range="{ left: [0, 100], right: [0, 100] }" :left-format="celsius" :right-format="watt" :ref-lines="TEMP_REFS" :max-points="2000" :height="160" />
          </div>
        </template>
        <p v-else class="muted">{{ trendLoading ? tt('common.loading', '加载中...') : tt('gpu.noData', '暂无数据') }}</p>
      </div>

      <div v-else-if="tab === 'process'" class="gd__body">
        <p v-if="detailError" class="gd__error">{{ detailError }} <button class="link" type="button" @click="refreshNow">{{ tt('common.retry', '重试') }}</button></p>
        <div v-if="containers.length" class="tbl">
          <div class="tbl__head"><span>{{ tt('gpu.containerName', '容器') }}</span><span>{{ tt('gpu.task', '任务') }}</span><span>{{ tt('gpu.runtimeTypeLabel', '运行时') }}</span><span>PID</span><span>{{ tt('gpu.vram', '显存') }}</span><span /></div>
          <div v-for="c in containers" :key="(c.componentId || c.name || '') + (c.taskId || '') + (c.pids || []).join(',')" class="tbl__row">
            <span :title="c.componentId">{{ c.name || c.componentId || '—' }}</span>
            <span class="mono">{{ c.taskId && c.taskId !== c.name ? c.taskId : '—' }}</span>
            <span>{{ c.runtimeType || '—' }}</span>
            <span class="mono">{{ (c.pids || []).join(', ') || '—' }}</span>
            <span class="muted">{{ c.vramUsedBytes == null ? '—' : formatBytes(c.vramUsedBytes) }}</span>
            <span class="right">
              <button v-if="(c.pids || []).length" class="link link--danger" type="button" @click="onKill(c)">{{ tt('gpu.kill', '终止') }}</button>
            </span>
          </div>
        </div>
        <p v-else class="muted">{{ processCount ? tt('gpu.noContainers', '无占用') : tt('gpu.noProcess', '未检测到 GPU 活跃进程') }}</p>
      </div>

    </div>
  </FloatingPanel>
  <GpuAllowanceDialog v-if="visible" v-model:visible="allowanceVisible" :node-id="nodeId"
    :device-index="deviceIndex" :current-mb="Math.round((allowanceBytes || 0) / (1024 * 1024))"
    @saved="emit('allowance-saved')" />
</template>

<style scoped>
.gd { display: flex; flex-direction: column; height: 100%; min-height: 0; }
.gd__tabs { display: flex; gap: var(--space-1); border-bottom: 1px solid var(--border); padding: 0 var(--space-3); }
.tabs__item { padding: var(--space-2) var(--space-3); background: none; border: none; border-bottom: 2px solid transparent; color: var(--text-secondary); cursor: pointer; }
.tabs__item.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); font-weight: var(--fw-medium); }
.allowance-row { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); margin-top: var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.gd__meta { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); padding: var(--space-1) var(--space-5) 0; color: var(--text-tertiary); font-size: var(--fs-caption); }
.gd__meta .is-stale { color: var(--color-warning); }
.gd__body { flex: 1; min-height: 0; overflow: auto; padding: 16px 24px 24px; }
.gd__progress { max-width: 320px; margin: 8px 0 12px; }
.gd :deep(.line-chart__legend) { gap: var(--space-2); font-size: var(--fs-caption); }
.gd :deep(.axis-label) { font-size: 10px; }
.gd :deep(.refline) { stroke-dasharray: 4 4; stroke-width: 0.5; }
.gd__sub { margin: var(--space-3) 0 var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.gd__error { margin: 0 0 var(--space-2); color: var(--color-danger); font-size: var(--fs-small); }
.gd__range { display: flex; gap: var(--space-2); margin-bottom: var(--space-2); }
.kv { display: grid; grid-template-columns: repeat(2, 1fr); gap: var(--space-2) var(--space-4); margin-bottom: var(--space-3); }
.kv dt { color: var(--text-secondary); }
.kv dd { margin: 0; }
.tbl { font-size: var(--fs-small); }
.tbl__head, .tbl__row { display: grid; grid-template-columns: 1.2fr 1fr 0.8fr 0.9fr 0.7fr 0.4fr; gap: var(--space-2); padding: var(--space-1) 0; border-bottom: 1px solid var(--border); }
.tbl__head--realtime, .tbl__row--realtime { grid-template-columns: 1.4fr 0.9fr 1fr 0.9fr 0.7fr; }
.tbl__head--lease, .tbl__row--lease { grid-template-columns: 0.7fr 0.8fr 1.3fr 1.1fr 0.7fr 0.9fr; }
.lease-badge { display: inline-block; padding: 0 6px; border: 1px solid var(--color-primary); border-radius: 999px; color: var(--color-primary); }
.tbl__head { color: var(--text-secondary); }
.mono { font-family: var(--font-mono, monospace); }
.right { text-align: end; }
.muted { color: var(--text-secondary); }
.gd__trend { display: flex; flex-direction: column; overflow: hidden; }
.gd__chart-panel { display: flex; flex: 1; flex-direction: column; min-width: 0; min-height: 120px; }
.gd__chart-panel :deep(.line-chart) { flex: 1; min-height: 0; }
.gd__chart-title { flex: none; margin: 8px 0 4px; color: var(--text-secondary); font-size: var(--fs-caption); font-weight: 600; }
</style>
