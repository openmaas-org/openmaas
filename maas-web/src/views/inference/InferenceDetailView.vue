<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * InferenceDetailView 推理实例详情 —— 对照推理模块 第 3 步
 *
 * 状态卡（含运行时长实时刷新）+ 连接信息（端点/API Key 复制）+ 资源规格 + 操作区（停止/删除）。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhCopy, PhDownloadSimple, PhPlugsConnected, PhSpinnerGap, PhWarningCircle } from '@phosphor-icons/vue'
import { ConfirmDialog, DetailTabs, ErrorState, LineChart, LogPanel, PageHeader, StatCard, StatusTag, type DetailTab, type LineSeries } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { usePolling } from '@/composables/usePolling'
import { useEventStream } from '@/composables/useEventStream'
import { deleteInference, disableInferenceAuth, enableInferenceAuth, getInference, getInferenceLogs, getInferenceStats, getInferenceStatsSeries, getInferenceVersions, loadInferenceLora, revokeInferenceApiKey, rollbackInference, rotateInferenceApiKey, stopInference, unloadInferenceLora, updateInference, type InferenceLogLine, type InferenceStats, type InferenceStatsSeries, type InferenceVersion } from '@/api/inference'
import InferenceFormDialog from './InferenceFormDialog.vue'
import InferenceApiKeyDialog from './InferenceApiKeyDialog.vue'
import { getColdTaskIds } from '@/api/gpu'
import { useGpuWake } from '@/composables/useGpuWake'
import { getArtifact, listArtifacts, type Artifact } from '@/api/artifacts'
import { parseInferenceConfig, type InferenceInstance } from '@/api/types'
import { ApiError } from '@/api/client'
import { copyText } from '@/utils/clipboard'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatDate } = useLocale()

const id = computed(() => String(route.params.id))
const instance = ref<InferenceInstance | null>(null)

// SSE：推理实例局部更新（SSE 主，轮询兜底）
const stream = useEventStream(['inference-instance', 'inference-log'], (e) => {
  const d = e.data as Record<string, unknown>
  if (e.topic === 'inference-log') {
    applyLogEvent(d)
    return
  }
  if (!instance.value || String(d.id) !== String(instance.value.id)) return
  const prev = instance.value.status
  if (typeof d.status === 'string') instance.value.status = d.status as typeof instance.value.status
  if (typeof d.errorMessage === 'string') (instance.value as unknown as Record<string, unknown>).errorMessage = d.errorMessage || undefined
  if (instance.value.status !== 'failed' && prev !== instance.value.status) void load(true)
})
const artifactName = ref('')
const loading = ref(true)
const failed = ref(false)
const notFound = ref(false)
const confirmAction = ref<'' | 'stop' | 'delete'>('')
const keyAction = ref<'' | 'rotate' | 'revoke'>('')
const keyDialogVisible = ref(false)
const rotatedKey = ref('')
const logs = ref<InferenceLogLine[]>([])
const logsLoading = ref(false)
/** 已加载日志 ID，用于 SSE 增量去重。 */
const logIds = new Set<string>()
/** 端点级请求统计。 */
const stats = ref<InferenceStats | null>(null)
const statsSeries = ref<InferenceStatsSeries | null>(null)
const statsLoading = ref(false)
const statsWindow = ref('1h')
/** 推理参数编辑。 */
const paramMaxModelLen = ref(16384)
const paramMaxTokens = ref(8192)
const paramsSaving = ref(false)
/** 临时免密。 */
const authMinutes = ref(30)
const authAction = ref<'' | 'disable' | 'enable'>('')
const authSaving = ref(false)
/** 趋势图系列。 */
const statSeries = computed<LineSeries[]>(() => [
  { key: 'requests', label: tt('inferenceDetail.statsTrendRequests', '请求'), color: '#4f7cff', axis: 'left' },
  { key: 'p95LatencyMs', label: tt('inferenceDetail.statsTrendLatency', 'P95 延迟'), color: '#f59e0b', axis: 'right', unit: 'ms' },
  { key: 'p95TtftMs', label: tt('inferenceDetail.statsTrendTtft', 'P95 TTFT'), color: '#10b981', axis: 'right', unit: 'ms' }
])
const statPoints = computed<Array<Record<string, unknown>>>(() =>
  (statsSeries.value?.points ?? []) as unknown as Array<Record<string, unknown>>)
const statsTimeLabel = (value: unknown): string => {
  const date = new Date(String(value))
  return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
}
/** 详情页 Tab。 */
const tabKeys = ['overview', 'versions', 'logs'] as const
type TabKey = typeof tabKeys[number]
const initialTab = (typeof route.query.tab === 'string' && tabKeys.includes(route.query.tab as TabKey)
  ? route.query.tab : 'overview') as TabKey
const tab = ref<TabKey>(initialTab)
const tabs = computed<DetailTab[]>(() => [
  { key: 'overview', label: tt('inferenceDetail.overview', '概览') },
  { key: 'versions', label: tt('inferenceDetail.versions', '版本历史') },
  { key: 'logs', label: tt('inferenceDetail.logs', '日志') }
])
/** 版本历史（含制品名称）。 */
type VersionRow = InferenceVersion & { artifactName?: string }
const versions = ref<VersionRow[]>([])
const versionsLoading = ref(false)
const rollbackTarget = ref<VersionRow | null>(null)
/** LoRA 制品与操作。 */
const loraArtifacts = ref<Artifact[]>([])
const selectedLoraId = ref('')
const loraAction = ref<'' | 'load' | 'unload'>('')
const loraLoading = ref(false)
const editVisible = ref(false)
const coldIds = ref<Set<string>>(new Set())
const { wake, isWaking } = useGpuWake()
const now = ref(Date.now())
let timer: ReturnType<typeof setInterval> | undefined
let statsTimer: ReturnType<typeof setInterval> | undefined

const config = computed(() => parseInferenceConfig(instance.value?.configJson))
function cfg(...keys: string[]): string {
  for (const k of keys) {
    const v = config.value[k]
    if (v !== undefined && v !== null && v !== '') return String(v)
  }
  return '—'
}

const uptime = computed(() => {
  const s = instance.value?.startedAt
  if (!s || instance.value?.status !== 'running') return ''
  const seconds = Math.max(0, Math.floor((now.value - new Date(s).getTime()) / 1000))
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  const sec = seconds % 60
  return tt('inferenceDetail.uptime', '已运行 {h}h {m}m {s}s', { h, m, s: sec })
})

const statusIcon = computed(() => {
  const s = instance.value?.status
  if (s === 'failed' || s === 'degraded') return PhWarningCircle
  if (s === 'running') return null
  return PhSpinnerGap
})

const healthLabel = computed(() => {
  const h = instance.value?.healthStatus
  if (h === 'healthy') return tt('inferenceDetail.healthy', '健康')
  if (h === 'unhealthy') return tt('inferenceDetail.unhealthy', '不健康')
  return tt('inferenceDetail.unknown', '未知')
})

async function load(silent = false): Promise<void> {
  if (!silent) {
    loading.value = true
    failed.value = false
    notFound.value = false
  }
  try {
    const it = await getInference(id.value)
    instance.value = it
    getColdTaskIds().then((ids) => { coldIds.value = ids }).catch(() => undefined)
    artifactName.value = it.artifactId
      ? await getArtifact(it.artifactId).then((a) => a.name).catch(() => '')
      : ''
    const cfg = parseInferenceConfig(it.configJson)
    if (!paramsSaving.value) {
      paramMaxModelLen.value = Number(cfg.max_model_len ?? 16384)
      paramMaxTokens.value = Number(cfg.max_tokens ?? 8192)
    }
    if (!silent) void loadLoraArtifacts()
  } catch (e) {
    if (silent) {
      if (import.meta.env.DEV) console.warn('[Polling] fetch failed:', e)
    } else if (e instanceof ApiError && e.code === 404) {
      notFound.value = true
    } else {
      failed.value = true
    }
  } finally {
    if (!silent) loading.value = false
    polling.sync()
  }
}

/** 实例处于过渡态（需轮询）。 */
const isTransitioning = computed(() =>
  ['creating', 'deploying', 'upgrading'].includes(instance.value?.status ?? '')
)

/** 3s 轮询：过渡态时启动，失焦暂停，离开页面清理。 */
const polling = usePolling(
  () => load(true),
  () => !stream.connected.value && isTransitioning.value,
  3000
)

async function copy(text: string): Promise<void> {
  const ok = await copyText(text)
  if (ok) toast.success(tt('inferenceDetail.copied', '已复制'))
  else toast.error(tt('common.copyFailed', '复制失败'))
}

function onEdited(): void {
  editVisible.value = false
  void load()
}

/** 加载端点日志（DB 回放 + SSE 增量）。 */
async function loadLogs(): Promise<void> {
  logsLoading.value = true
  try {
    const rows = await getInferenceLogs(id.value, { limit: 2000 })
    logIds.clear()
    for (const row of rows) {
      if (row.id) logIds.add(String(row.id))
    }
    logs.value = rows
  } catch {
    logs.value = []
    logIds.clear()
  } finally {
    logsLoading.value = false
  }
}

/** 处理 inference-log 增量事件（仅日志页签追加，避免无谓渲染）。 */
function applyLogEvent(d: Record<string, unknown>): void {
  if (tab.value !== 'logs') return
  if (String(d.endpointId ?? '') !== id.value) return
  const message = typeof d.message === 'string' ? d.message : ''
  if (!message) return
  const logId = d.id == null ? '' : String(d.id)
  if (logId && logIds.has(logId)) return
  if (logId) logIds.add(logId)
  logs.value.push({
    id: logId || undefined,
    time: typeof d.time === 'string' ? d.time : new Date().toISOString(),
    level: typeof d.level === 'string' ? d.level : 'INFO',
    message
  })
  if (logs.value.length > 3000) logs.value.splice(0, logs.value.length - 3000)
}

const logLines = computed(() => logs.value.map((line) => {
  const time = line.time ? new Date(line.time).toLocaleString() : ''
  return `${time} [${line.level || 'INFO'}] ${line.message || ''}`.trim()
}))

/** 保存推理参数；max_model_len 需停止后生效。 */
async function saveParams(): Promise<void> {
  if (!instance.value || !canSaveParams.value) return
  paramsSaving.value = true
  try {
    const config = parseInferenceConfig(instance.value.configJson)
    config.max_model_len = paramMaxModelLen.value
    config.max_tokens = paramMaxTokens.value
    instance.value = await updateInference(instance.value.id, {
      configJson: JSON.stringify(config)
    })
    toast.success(tt('inferenceDetail.paramsSaved', '推理参数已保存'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    paramsSaving.value = false
  }
}

/** 开启/恢复鉴权。 */
async function doAuthAction(): Promise<void> {
  const action = authAction.value
  authAction.value = ''
  if (!instance.value) return
  authSaving.value = true
  try {
    instance.value = action === 'disable'
      ? await disableInferenceAuth(instance.value.id, authMinutes.value)
      : await enableInferenceAuth(instance.value.id)
    toast.success(tt(action === 'disable' ? 'inferenceDetail.authDisableSuccess' : 'inferenceDetail.authEnableSuccess',
      action === 'disable' ? '已开启临时免密' : '已恢复 API Key 鉴权'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    authSaving.value = false
  }
}

/** 加载端点请求统计。 */
async function loadStats(): Promise<void> {
  statsLoading.value = true
  try {
    const [snapshot, series] = await Promise.all([
      getInferenceStats(id.value, statsWindow.value),
      getInferenceStatsSeries(id.value, statsWindow.value)
    ])
    stats.value = snapshot
    statsSeries.value = series
  } catch {
    stats.value = null
    statsSeries.value = null
  } finally {
    statsLoading.value = false
  }
}

/** 导出当前统计快照。 */
function exportStats(): void {
  if (!stats.value) return
  const blob = new Blob([JSON.stringify(stats.value, null, 2)], { type: 'application/json;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `inference-stats-${id.value}-${statsWindow.value}.json`
  link.click()
  URL.revokeObjectURL(url)
}

/** 加载版本历史，并补制品名称。 */
async function loadVersions(): Promise<void> {
  versionsLoading.value = true
  try {
    const rows = await getInferenceVersions(id.value)
    const names = await Promise.all(rows.map((row) => row.artifactId
      ? getArtifact(row.artifactId).then((a) => a.name).catch(() => '')
      : Promise.resolve('')))
    versions.value = rows.map((row, index) => ({ ...row, artifactName: names[index] }))
  } catch {
    versions.value = []
  } finally {
    versionsLoading.value = false
  }
}

/** 加载当前基模可用的 LoRA 制品。 */
async function loadLoraArtifacts(): Promise<void> {
  if (!instance.value?.baseModelId || instance.value.engine !== 'vllm') {
    loraArtifacts.value = []
    return
  }
  try {
    const page = await listArtifacts({ page: 1, size: 200, status: 'available' })
    loraArtifacts.value = page.items.filter((a) =>
      a.artifactType === 'adapter' && a.baseModelId === instance.value?.baseModelId)
  } catch {
    loraArtifacts.value = []
  }
}

/** 加载/卸载 LoRA；仅 stopped/failed 允许，避免运行中重启冲突。 */
async function doLoraAction(): Promise<void> {
  const action = loraAction.value
  loraAction.value = ''
  if (!instance.value || !action) return
  loraLoading.value = true
  try {
    if (action === 'load') {
      if (!selectedLoraId.value) return
      instance.value = await loadInferenceLora(instance.value.id, selectedLoraId.value)
      selectedLoraId.value = ''
      toast.success(tt('inferenceDetail.loraLoadSuccess', 'LoRA 已提交加载'))
    } else {
      instance.value = await unloadInferenceLora(instance.value.id)
      toast.success(tt('inferenceDetail.loraUnloadSuccess', '已卸载 LoRA'))
    }
    await load()
    await loadVersions()
    await loadLogs()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loraLoading.value = false
  }
}

/** 切换版本；仅 stopped/failed 可用。 */
async function doRollback(): Promise<void> {
  const target = rollbackTarget.value
  rollbackTarget.value = null
  if (!instance.value || !target?.artifactId) return
  try {
    instance.value = await rollbackInference(instance.value.id, target.artifactId)
    toast.success(tt('inferenceDetail.rollbackSuccess', '已切换版本，请启动端点'))
    await load()
    await loadVersions()
    await loadLogs()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 轮换/撤销 API Key。 */
async function doKeyAction(): Promise<void> {
  const action = keyAction.value
  keyAction.value = ''
  if (!instance.value || !action) return
  try {
    if (action === 'rotate') {
      const updated = await rotateInferenceApiKey(instance.value.id)
      instance.value = updated
      if (updated.apiKeyOnce) {
        rotatedKey.value = updated.apiKeyOnce
        keyDialogVisible.value = true
      } else {
        toast.error(tt('inference.apiKeyMissing', '未返回 API Key，请轮换 Key 后重试'))
      }
      toast.success(tt('inferenceDetail.rotateKeySuccess', 'API Key 已轮换'))
    } else {
      instance.value = await revokeInferenceApiKey(instance.value.id)
      toast.success(tt('inferenceDetail.revokeKeySuccess', 'API Key 已撤销'))
    }
    await loadLogs()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function doConfirm(): Promise<void> {
  const action = confirmAction.value
  if (!instance.value) return
  try {
    if (action === 'stop') {
      await stopInference(instance.value.id)
      toast.success(tt('inferenceDetail.stopSuccess', '已停止'))
      await load()
      await loadLogs()
    } else if (action === 'delete') {
      await deleteInference(instance.value.id)
      toast.success(tt('inferenceDetail.deleteSuccess', '已删除'))
      void router.push('/inference')
    }
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    confirmAction.value = ''
  }
}

const canStop = computed(() => instance.value?.status === 'running' || instance.value?.status === 'degraded')
const canDelete = computed(() => instance.value?.status === 'failed' || instance.value?.status === 'stopped')

/** cold：stopped 且曾因空闲超时卸载。 */
const isCold = computed(() => instance.value?.status === 'stopped' && coldIds.value.has(id.value))
const displayStatus = computed(() => (isCold.value ? 'cold' : instance.value?.status ?? ''))
const canWake = computed(() => instance.value?.status === 'stopped')
const canRollback = computed(() => ['stopped', 'failed'].includes(instance.value?.status ?? ''))
const canEditMaxModelLen = computed(() => ['stopped', 'failed'].includes(instance.value?.status ?? ''))
const currentMaxModelLen = computed(() => Number(parseInferenceConfig(instance.value?.configJson).max_model_len ?? 16384))
const currentMaxTokens = computed(() => Number(parseInferenceConfig(instance.value?.configJson).max_tokens ?? 8192))
const paramsDirty = computed(() => paramMaxModelLen.value !== currentMaxModelLen.value
  || paramMaxTokens.value !== currentMaxTokens.value)
const canSaveParams = computed(() => paramsDirty.value && !paramsSaving.value
  && paramMaxTokens.value > 0 && paramMaxModelLen.value > 0
  && (paramMaxModelLen.value === currentMaxModelLen.value || canEditMaxModelLen.value))
const authDisabled = computed(() => instance.value?.authMode === 'none'
  && !!instance.value?.authDisabledUntil
  && new Date(instance.value.authDisabledUntil).getTime() > now.value)
const authRemaining = computed(() => {
  if (!authDisabled.value || !instance.value?.authDisabledUntil) return ''
  const seconds = Math.max(0, Math.floor((new Date(instance.value.authDisabledUntil).getTime() - now.value) / 1000))
  const minutes = Math.floor(seconds / 60)
  return `${minutes}m ${seconds % 60}s`
})
const canEditLora = computed(() => instance.value?.engine === 'vllm'
  && ['stopped', 'failed'].includes(instance.value?.status ?? ''))
const currentVersionId = computed(() => versions.value.find((v) =>
  v.artifactId === instance.value?.artifactId
  && (v.loraName ?? '') === (instance.value?.loraName ?? ''))?.id)
const waking = computed(() => (instance.value ? isWaking(instance.value.id) : false))

async function doWake(): Promise<void> {
  if (!instance.value) return
  const ok = await wake(instance.value.id)
  if (ok) toast.success(tt('gpu.action.wakeSuccess', '模型已唤醒'))
  else toast.error(tt('gpu.action.wakeTimeout', '唤醒超时，请稍后重试'))
  await load()
  await loadLogs()
}

watch(statsWindow, () => void loadStats())
watch(tab, (value) => {
  const query = { ...route.query }
  if (value === 'overview') delete query.tab
  else query.tab = value
  if (route.query.tab !== query.tab) void router.replace({ query })
})
watch(() => route.query.tab, (value) => {
  const next = (typeof value === 'string' && tabKeys.includes(value as TabKey) ? value : 'overview') as TabKey
  if (next !== tab.value) tab.value = next
})
watch(tab, (value) => {
  if (value === 'logs') void loadLogs()
  if (value === 'versions') void loadVersions()
})

onMounted(() => {
  void load()
  void loadLogs()
  void loadVersions()
  void loadStats()
  timer = setInterval(() => {
    now.value = Date.now()
  }, 1000)
  statsTimer = setInterval(() => {
    if (tab.value === 'overview' && instance.value) void loadStats()
  }, 30000)
})
onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
  if (statsTimer) clearInterval(statsTimer)
})
</script>

<template>
  <div>
    <PageHeader :title="instance?.name || tt('inferenceDetail.title', '推理实例详情')" :subtitle="tt('inference.subtitle', '部署与管理 OpenAI 兼容推理服务')">
      <template #actions>
        <StatusTag v-if="instance" :status="instance.engine" type="engine" />
        <StatusTag v-if="instance" :status="displayStatus" type="inference" />
        <button class="btn" type="button" @click="router.push('/inference/openai')">
          <PhPlugsConnected :size="15" /> {{ tt('inference.openaiAccess', 'OpenAI 接入') }}
        </button>
        <button class="btn" type="button" @click="router.push('/inference')">
          <PhArrowLeft :size="15" /> {{ tt('inferenceDetail.backToList', '返回列表') }}
        </button>
      </template>
    </PageHeader>

    <ErrorState v-if="notFound" :message="tt('inferenceDetail.notFound', '推理实例不存在')" @retry="() => router.push('/inference')" />
    <ErrorState v-else-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="() => load()" />

    <template v-else-if="loading">
      <div class="panel skeleton" />
      <div class="panel skeleton" />
      <div class="panel skeleton" />
    </template>

    <template v-else-if="instance">
      <section class="panel status-card">
        <div class="status-card__head">
          <component :is="statusIcon" v-if="statusIcon" :size="20" class="status-card__icon" :class="{ spin: statusIcon === PhSpinnerGap }" />
          <StatusTag :status="displayStatus" type="inference" />
          <span v-if="uptime" class="muted">{{ uptime }}</span>
          <span v-if="instance.errorMessage" class="status-card__error">{{ instance.errorMessage }}</span>
        </div>
        <dl class="kv">
          <div><dt>{{ tt('training.createdAt', '创建时间') }}</dt><dd>{{ formatDate(instance.createdAt) }}</dd></div>
          <div><dt>{{ tt('common.updatedAt', '更新时间') }}</dt><dd>{{ formatDate(instance.updatedAt) }}</dd></div>
          <div><dt>{{ tt('inferenceDetail.lastHealthCheck', '最后健康检查') }}</dt><dd>{{ instance.lastHealthAt ? formatDate(instance.lastHealthAt) : '—' }} ({{ healthLabel }})</dd></div>
        </dl>
      </section>

      <DetailTabs v-model="tab" :tabs="tabs" sticky />

      <template v-if="tab === 'overview'">
      <section class="panel">
        <div class="panel__head">
          <h3 class="panel__title">{{ tt('inferenceDetail.stats', '请求统计') }}</h3>
          <div class="stats-toolbar">
            <select v-model="statsWindow" class="field__control">
              <option value="1h">{{ tt('inferenceDetail.stats1h', '最近 1 小时') }}</option>
              <option value="6h">{{ tt('inferenceDetail.stats6h', '最近 6 小时') }}</option>
              <option value="24h">{{ tt('inferenceDetail.stats24h', '最近 24 小时') }}</option>
              <option value="all">{{ tt('inferenceDetail.statsAll', '保留期内') }}</option>
            </select>
            <button class="btn" type="button" :disabled="statsLoading" @click="loadStats">
              {{ tt('common.refresh', '刷新') }}
            </button>
            <button class="btn" type="button" :disabled="!stats" @click="exportStats">
              <PhDownloadSimple :size="14" /> {{ tt('inferenceDetail.exportStats', '导出 JSON') }}
            </button>
          </div>
        </div>
        <div class="stats-grid">
          <StatCard :label="tt('inferenceDetail.statsRequests', '请求数')" :value="stats?.requests ?? '—'" :sub="stats ? tt('inferenceDetail.statsErrors', '错误 {errors}', { errors: stats.errors }) : ''" />
          <StatCard :label="tt('inferenceDetail.statsErrorRate', '错误率')" :value="stats ? `${stats.errorRate.toFixed(1)}%` : '—'" :sub="stats ? tt('inferenceDetail.statsWindowHint', '窗口：{window}', { window: statsWindow }) : ''" />
          <StatCard :label="tt('inferenceDetail.statsLatency', '延迟')" :value="stats ? `${stats.p50LatencyMs} / ${stats.p95LatencyMs} ms` : '—'" :sub="tt('inferenceDetail.statsLatencyHint', 'p50 / p95')" />
          <StatCard :label="tt('inferenceDetail.statsTtft', 'TTFT')" :value="stats ? `${stats.p50TtftMs} / ${stats.p95TtftMs} ms` : '—'" :sub="tt('inferenceDetail.statsTtftHint', '首 token p50 / p95')" />
          <StatCard :label="tt('inferenceDetail.statsTokens', 'Tokens')" :value="stats ? stats.promptTokens + stats.completionTokens : '—'" :sub="stats ? `${stats.promptTokens} / ${stats.completionTokens}` : ''" />
          <StatCard :label="tt('inferenceDetail.statsThroughput', '吞吐')" :value="stats ? `${stats.tokensPerSecond} tok/s` : '—'" :sub="tt('inferenceDetail.statsThroughputHint', '窗口内平均生成速度')" />
          <StatCard :label="tt('inferenceDetail.statsConcurrency', '并发')" :value="stats ? `${stats.currentConcurrency} / ${stats.maxConcurrency}` : '—'" :sub="tt('inferenceDetail.statsConcurrencyHint', '当前 / 启动以来最大')" />
          <StatCard :label="tt('inferenceDetail.statsColdWakes', 'Cold 唤醒')" :value="stats?.coldWakes ?? '—'" :sub="tt('inferenceDetail.statsMemoryHint', '内存统计，重启后重置')" />
        </div>
        <div v-if="statPoints.length" class="stats-chart">
          <h4 class="stats-chart__title">{{ tt('inferenceDetail.statsTrend', '趋势') }}</h4>
          <LineChart :series="statSeries" :points="statPoints" x-field="time" :x-format="statsTimeLabel" :height="220" />
        </div>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('inferenceDetail.connectionInfo', '连接信息') }}</h3>
        <div class="conn">
          <span class="conn__label">{{ tt('inferenceDetail.openaiBaseUrl', 'OpenAI Base URL') }}</span>
          <template v-if="instance.publicEndpointUrl || instance.endpointUrl">
            <code class="conn__value">{{ instance.publicEndpointUrl || instance.endpointUrl }}</code>
            <button class="btn" type="button" @click="copy(instance.publicEndpointUrl || instance.endpointUrl || '')">
              <PhCopy :size="14" /> {{ tt('inferenceDetail.copyEndpoint', '复制端点') }}
            </button>
            <button class="btn" type="button" @click="router.push('/inference/openai')">
              <PhPlugsConnected :size="14" /> {{ tt('inferenceDetail.openaiManage', '管理 OpenAI 接入') }}
            </button>
            <span v-if="instance.endpointUrl && instance.publicEndpointUrl" class="conn__hint">
              {{ tt('inferenceDetail.internalEndpoint', '内部地址：{url}', { url: instance.endpointUrl }) }}
            </span>
            <span class="conn__hint">
              {{ tt('inferenceDetail.openaiHint', '使用租户级推理 API Key 与模型别名调用 /v1/chat/completions；下方端点 Key 仅用于旧版 /api/v1/inference/chat') }}
            </span>
          </template>
          <span v-else class="muted">{{ tt('inferenceDetail.endpointPending', '端点将在部署完成后生成') }}</span>
        </div>
        <div class="conn">
          <span class="conn__label">{{ tt('inferenceDetail.apiKeyPrefix', 'API Key 前缀') }}</span>
          <code class="conn__value">{{ instance.apiKeyPrefix || '—' }}</code>
          <div class="conn__actions">
            <span class="conn__hint">{{ tt('inferenceDetail.apiKeyOnceHint', '完整 Key 仅在创建或轮换时显示一次') }}</span>
            <span class="conn__hint">{{ tt('inferenceDetail.legacyKeyHint', '端点级 Key 仅用于旧版 /api/v1/inference/chat') }}</span>
            <button class="btn" type="button" @click="keyAction = 'rotate'">
              {{ tt('inferenceDetail.rotateKey', '轮换 Key') }}
            </button>
            <button v-if="!instance.apiKeyRevokedAt" class="btn btn--danger" type="button" @click="keyAction = 'revoke'">
              {{ tt('inferenceDetail.revokeKey', '撤销 Key') }}
            </button>
            <span v-else class="muted">{{ tt('inferenceDetail.keyRevoked', '已撤销') }}</span>
          </div>
        </div>
        <div class="conn">
          <span class="conn__label">{{ tt('inferenceDetail.authMode', '鉴权模式') }}</span>
          <strong :class="{ 'text-danger': authDisabled }">{{ authDisabled ? tt('inferenceDetail.authNone', '临时免密') : tt('inferenceDetail.authApiKey', 'API Key') }}</strong>
          <span v-if="authDisabled" class="conn__hint">{{ tt('inferenceDetail.authRemaining', '剩余 {time}', { time: authRemaining }) }}</span>
          <div class="conn__actions">
            <template v-if="!authDisabled">
              <select v-model.number="authMinutes" class="field__control" :disabled="authSaving">
                <option :value="15">{{ tt('inferenceDetail.authMinutes', '{minutes} 分钟', { minutes: 15 }) }}</option>
                <option :value="30">{{ tt('inferenceDetail.authMinutes', '{minutes} 分钟', { minutes: 30 }) }}</option>
                <option :value="60">{{ tt('inferenceDetail.authMinutes', '{minutes} 分钟', { minutes: 60 }) }}</option>
                <option :value="120">{{ tt('inferenceDetail.authMinutes', '{minutes} 分钟', { minutes: 120 }) }}</option>
              </select>
              <button class="btn btn--danger" type="button" :disabled="authSaving" @click="authAction = 'disable'">
                {{ tt('inferenceDetail.authDisable', '临时免密') }}
              </button>
            </template>
            <button v-else class="btn" type="button" :disabled="authSaving" @click="authAction = 'enable'">
              {{ tt('inferenceDetail.authEnable', '恢复鉴权') }}
            </button>
          </div>
        </div>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('inferenceDetail.params', '推理参数') }}</h3>
        <div class="param-grid">
          <label class="param-field">
            <span>{{ tt('createInference.maxModelLen', '最大上下文长度') }}</span>
            <input v-model.number="paramMaxModelLen" class="field__control" type="number" min="128" step="128" :disabled="!canEditMaxModelLen" />
            <span class="conn__hint">{{ canEditMaxModelLen ? tt('inferenceDetail.paramsModelLenHint', '修改后需启动/重新加载生效') : tt('inferenceDetail.paramsRequiresStop', '需先停止端点再修改') }}</span>
          </label>
          <label class="param-field">
            <span>{{ tt('createInference.maxTokens', '默认输出上限') }}</span>
            <input v-model.number="paramMaxTokens" class="field__control" type="number" min="1" :disabled="paramsSaving" />
            <span class="conn__hint">{{ tt('inferenceDetail.paramsTokensHint', '即时生效；受上下文长度限制') }}</span>
          </label>
        </div>
        <div class="param-actions">
          <button class="btn btn--primary" type="button" :disabled="!canSaveParams" @click="saveParams">
            {{ paramsSaving ? tt('common.loading', '加载中...') : tt('common.save', '保存') }}
          </button>
        </div>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('inferenceDetail.resourceSpec', '资源规格') }}</h3>
        <dl class="kv">
          <div><dt>{{ tt('createInference.engine', '推理引擎') }}</dt><dd>{{ tt(`inferenceEngine.${instance.engine}`, instance.engine) }}</dd></div>
          <div><dt>{{ tt('inferenceDetail.deploymentType', '部署类型') }}</dt><dd>{{ instance.deploymentType ? tt(`deploymentType.${instance.deploymentType}`, instance.deploymentType) : '—' }}</dd></div>
          <div><dt>{{ tt('inference.artifact', '制品') }}</dt><dd>{{ artifactName || instance.artifactId }}</dd></div>
          <div><dt>{{ tt('createInference.replicas', '副本数') }}</dt><dd>{{ instance.replicas ?? '—' }}</dd></div>
          <div><dt>{{ tt('createInference.gpuCount', 'GPU 数量') }}</dt><dd>{{ instance.gpuCount ?? '—' }}</dd></div>
          <div><dt>{{ tt('createInference.maxTokens', '最大 Token 数') }}</dt><dd>{{ cfg('max_tokens', 'maxTokens') }}</dd></div>
          <div><dt>{{ tt('createInference.temperature', '温度') }}</dt><dd>{{ cfg('temperature') }}</dd></div>
          <div><dt>{{ tt('createInference.topP', 'Top P') }}</dt><dd>{{ cfg('top_p', 'topP') }}</dd></div>
        </dl>
      </section>

      <section v-if="instance.engine === 'vllm'" class="panel">
        <h3 class="panel__title">{{ tt('inferenceDetail.loraTitle', 'LoRA') }}</h3>
        <dl class="kv">
          <div><dt>{{ tt('inferenceDetail.currentLora', '当前 LoRA') }}</dt><dd>{{ instance.loraName || tt('inferenceDetail.noLora', '未加载') }}</dd></div>
        </dl>
        <div class="actions lora-actions">
          <select v-model="selectedLoraId" class="field__control" :disabled="!canEditLora || loraLoading">
            <option value="">{{ tt('inferenceDetail.selectLora', '选择 LoRA 制品') }}</option>
            <option v-for="a in loraArtifacts" :key="a.id" :value="a.id">{{ a.name }}</option>
          </select>
          <button class="btn btn--primary" type="button" :disabled="!canEditLora || !selectedLoraId || loraLoading" @click="loraAction = 'load'">
            {{ tt('inferenceDetail.loadLora', '加载/切换') }}
          </button>
          <button v-if="instance.loraName" class="btn btn--danger" type="button" :disabled="!canEditLora || loraLoading" @click="loraAction = 'unload'">
            {{ tt('inferenceDetail.unloadLora', '卸载') }}
          </button>
          <span v-if="!canEditLora" class="muted">{{ tt('inferenceDetail.loraRequiresStop', '需先停止端点') }}</span>
          <span v-else-if="loraArtifacts.length === 0" class="muted">{{ tt('inferenceDetail.noLoraArtifacts', '暂无可用 LoRA 制品') }}</span>
        </div>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('inferenceDetail.actions', '操作') }}</h3>
        <div class="actions">
          <button class="btn" type="button" @click="editVisible = true">
            {{ tt('inference.edit.action', '编辑') }}
          </button>
          <button v-if="canWake" class="btn btn--primary" type="button" :disabled="waking" @click="doWake">
            {{ waking ? tt('gpu.action.waking', '正在唤醒…') : tt('gpu.action.wake', '唤醒') }}
          </button>
          <button v-if="canStop" class="btn btn--primary" type="button" @click="confirmAction = 'stop'">
            {{ tt('inferenceDetail.stop', '停止') }}
          </button>
          <button v-if="canDelete" class="btn btn--danger" type="button" @click="confirmAction = 'delete'">
            {{ tt('inferenceDetail.delete', '删除') }}
          </button>
          <span v-if="!canStop && !canDelete && !canWake" class="muted">{{ tt('inferenceDetail.noActions', '当前状态无可执行操作') }}</span>
        </div>
      </section>
      </template>

      <template v-else-if="tab === 'versions'">
      <section class="panel">
        <div class="panel__head">
          <h3 class="panel__title">{{ tt('inferenceDetail.versions', '版本历史') }}</h3>
          <button class="btn" type="button" :disabled="versionsLoading" @click="loadVersions">
            {{ tt('common.refresh', '刷新') }}
          </button>
        </div>
        <div v-if="versions.length" class="version-table">
          <div class="version-row version-row--head">
            <span>{{ tt('inferenceDetail.versionArtifact', '制品') }}</span>
            <span>{{ tt('inferenceDetail.versionAction', '动作') }}</span>
            <span>{{ tt('createInference.engine', '引擎') }}</span>
            <span>{{ tt('inferenceDetail.versionTime', '时间') }}</span>
            <span>{{ tt('inferenceDetail.versionOperator', '操作人') }}</span>
            <span></span>
          </div>
          <div v-for="v in versions" :key="v.id" class="version-row">
            <span class="version-artifact" :data-label="tt('inferenceDetail.versionArtifact', '制品')">
              {{ v.artifactName || v.artifactId || tt('inference.baseOnly', '仅基座模型') }}
              <span v-if="v.id === currentVersionId" class="version-current">{{ tt('inferenceDetail.currentVersion', '当前') }}</span>
            </span>
            <span :data-label="tt('inferenceDetail.versionAction', '动作')">{{ tt(`inferenceVersion.${v.action}`, v.action) }}</span>
            <span :data-label="tt('createInference.engine', '引擎')">{{ v.engine ? tt(`inferenceEngine.${v.engine}`, v.engine) : '—' }}</span>
            <span :data-label="tt('inferenceDetail.versionTime', '时间')">{{ v.createdAt ? formatDate(v.createdAt) : '—' }}</span>
            <span :data-label="tt('inferenceDetail.versionOperator', '操作人')">{{ v.operator || '—' }}</span>
            <span class="version-actions" :data-label="tt('inferenceDetail.actions', '操作')">
              <button v-if="canRollback && v.artifactId" class="link link--primary" type="button" @click="rollbackTarget = v">
                {{ tt('inferenceDetail.rollback', '回滚') }}
              </button>
            </span>
          </div>
        </div>
        <p v-else class="muted">{{ versionsLoading ? tt('common.loading', '加载中...') : tt('inferenceDetail.versionEmpty', '暂无版本历史') }}</p>
      </section>
      </template>

      <template v-else-if="tab === 'logs'">
      <section class="panel">
        <div class="panel__head">
          <h3 class="panel__title">{{ tt('inferenceDetail.logs', '日志') }}</h3>
          <button class="btn" type="button" :disabled="logsLoading" @click="loadLogs">
            {{ tt('common.refresh', '刷新') }}
          </button>
        </div>
        <LogPanel
          :lines="logLines"
          :loading="logsLoading"
          :height="320"
          :empty-text="tt('inferenceDetail.logEmpty', '暂无日志')"
        />
      </section>
      </template>
    </template>

    <InferenceFormDialog
      :visible="editVisible"
      mode="edit"
      :initial-data="instance"
      @close="editVisible = false"
      @success="onEdited"
    />

    <ConfirmDialog
      :visible="!!confirmAction"
      :title="confirmAction === 'stop' ? tt('inferenceDetail.stop', '停止') : tt('inferenceDetail.delete', '删除')"
      :message="confirmAction === 'stop'
        ? tt('inferenceDetail.stopConfirm', '确定停止推理实例「{name}」？', { name: instance?.name || '' })
        : tt('inferenceDetail.deleteConfirm', '确定删除推理实例「{name}」？', { name: instance?.name || '' })"
      :danger="confirmAction === 'delete'"
      @update:visible="(v) => { if (!v) confirmAction = '' }"
      @confirm="doConfirm"
    />

    <ConfirmDialog
      :visible="!!keyAction"
      :title="keyAction === 'rotate' ? tt('inferenceDetail.rotateKey', '轮换 Key') : tt('inferenceDetail.revokeKey', '撤销 Key')"
      :message="keyAction === 'rotate'
        ? tt('inferenceDetail.rotateKeyConfirm', '旧 Key 将立即失效，并生成新 Key。是否继续？')
        : tt('inferenceDetail.revokeKeyConfirm', '当前 Key 将失效，端点继续运行，但调用将返回 401。是否继续？')"
      :danger="keyAction === 'revoke'"
      @update:visible="(v) => { if (!v) keyAction = '' }"
      @confirm="doKeyAction"
    />

    <ConfirmDialog
      :visible="!!loraAction"
      :title="loraAction === 'load' ? tt('inferenceDetail.loadLora', '加载/切换') : tt('inferenceDetail.unloadLora', '卸载')"
      :message="loraAction === 'load'
        ? tt('inferenceDetail.loraLoadConfirm', '将重启加载 LoRA，端点会短暂不可用。是否继续？')
        : tt('inferenceDetail.loraUnloadConfirm', '将回退基模并重启加载。是否继续？')"
      :danger="loraAction === 'unload'"
      @update:visible="(v) => { if (!v) loraAction = '' }"
      @confirm="doLoraAction"
    />

    <ConfirmDialog
      :visible="!!rollbackTarget"
      :title="tt('inferenceDetail.rollback', '回滚')"
      :message="tt('inferenceDetail.rollbackConfirm', '确定切换到该版本？端点需要重新启动，当前服务会中断。')"
      :confirm-text="tt('inferenceDetail.rollback', '回滚')"
      @update:visible="(v) => { if (!v) rollbackTarget = null }"
      @confirm="doRollback"
    />

    <ConfirmDialog
      :visible="!!authAction"
      :title="authAction === 'disable' ? tt('inferenceDetail.authDisable', '临时免密') : tt('inferenceDetail.authEnable', '恢复鉴权')"
      :message="authAction === 'disable'
        ? tt('inferenceDetail.authDisableConfirm', '开启后 {minutes} 分钟内可无 Key 调用，到期自动恢复。是否继续？', { minutes: authMinutes })
        : tt('inferenceDetail.authEnableConfirm', '确定立即恢复 API Key 鉴权？')"
      :danger="authAction === 'disable'"
      @update:visible="(v) => { if (!v) authAction = '' }"
      @confirm="doAuthAction"
    />

    <InferenceApiKeyDialog
      :visible="keyDialogVisible"
      :api-key="rotatedKey"
      :endpoint-name="instance?.name"
      @close="keyDialogVisible = false; rotatedKey = ''"
    />
  </div>
</template>

<style scoped>
.panel {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-5);
  margin-bottom: var(--space-4);
}
.panel__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}
.panel__title {
  margin: 0 0 var(--space-3);
  font-size: var(--fs-h3);
}
.panel__head .panel__title {
  margin-bottom: 0;
}
.skeleton {
  height: 120px;
  background: var(--bg-hover);
}
.status-card__head {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}
.status-card__icon {
  color: var(--color-warning);
}
.spin {
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
.status-card__error {
  color: var(--color-danger);
  font-size: var(--fs-small);
}
.kv {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-2) var(--space-5);
  margin: 0;
}
.kv div {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
  border-bottom: 1px dashed var(--border);
  padding-bottom: var(--space-1);
}
.kv dt {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.kv dd {
  margin: 0;
  color: var(--text-primary);
}
.conn {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) 0;
  border-bottom: 1px dashed var(--border);
}
.conn__label {
  width: 96px;
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.conn__value {
  flex: 1;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-mono);
  color: var(--text-primary);
  word-break: break-all;
}
.conn__hint {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.conn__actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: var(--space-2);
}
.conn__actions .field__control {
  width: auto;
  min-width: 100px;
}
.text-danger {
  color: var(--color-danger);
}
.param-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-3);
}
.param-field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  color: var(--text-secondary);
  font-size: var(--fs-small);
}
.param-actions {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-3);
}
.field__control {
  height: 32px;
  padding: 0 var(--space-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-primary);
}
.version-table {
  display: flex;
  flex-direction: column;
  gap: 1px;
  overflow-x: auto;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
}
.version-row {
  min-width: 720px;
}
.version-row {
  display: grid;
  grid-template-columns: 2fr 1fr 1fr 1.2fr 1fr 60px;
  gap: var(--space-3);
  align-items: center;
  padding: var(--space-2) var(--space-3);
  background: var(--bg-surface);
  font-size: var(--fs-small);
}
.version-row--head {
  background: var(--bg-muted);
  color: var(--text-tertiary);
}
.version-artifact {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
  word-break: break-all;
}
.version-current {
  padding: 0 6px;
  border-radius: var(--radius-full);
  background: var(--color-primary-soft, var(--bg-hover));
  color: var(--color-primary);
  font-size: 11px;
}
.version-actions {
  text-align: right;
}
.lora-actions {
  margin-top: var(--space-3);
}
.lora-actions .field__control {
  max-width: 320px;
}
.stats-toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}
.stats-toolbar .field__control {
  width: auto;
  min-width: 140px;
}
.stats-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
}
.stats-chart {
  margin-top: var(--space-5);
  padding-top: var(--space-4);
  border-top: 1px solid var(--border);
}
.stats-chart__title {
  margin: 0 0 var(--space-2);
  font-size: var(--fs-h4);
}
@media (max-width: 900px) {
  .stats-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 720px) {
  .version-row--head { display: none; }
  .version-row {
    min-width: 0;
    grid-template-columns: 1fr;
    gap: var(--space-1);
  }
  .version-row > span::before {
    content: attr(data-label) '：';
    color: var(--text-tertiary);
  }
  .version-actions { text-align: left; }
}
.actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}
.muted {
  color: var(--text-tertiary);
}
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
.btn--danger {
  background: var(--color-danger);
  border-color: var(--color-danger);
  color: var(--color-text-inverse);
}
</style>
