<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 流水线运行详情：阶段、资源、日志与动作。 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhArrowClockwise, PhPlay, PhStopCircle } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import {
  approvePipelineRun,
  cancelPipelineRun,
  getPipelineResources,
  getPipelineRunRecord,
  listPipelineLogs,
  searchPipelineLogs,
  rejectPipelineRun,
  rerunPipelineRun,
  restorePipelineLogs,
  retryPipelineRun,
  startPipelineRun,
  streamPipelineLogs,
  type PipelineLogEntry,
  type PipelineResourceRef,
  type PipelineRunRecord
} from '@/api/pipeline'
import { useToast } from '@/composables/useToast'
import { formatDuration } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const runId = String(route.params.runId || '')
const run = ref<PipelineRunRecord | null>(null)
const logs = ref<PipelineLogEntry[]>([])
const logQuery = ref('')
const logMode = ref<'live' | 'search'>('live')
const searching = ref(false)
const logBox = ref<HTMLElement | null>(null)
const autoScroll = ref(true)
const now = ref(Date.now())
const resources = ref<{ nodes?: Array<Record<string, unknown>>; usage?: { totalBytes?: number; actualUsedBytes?: number; leasedBytes?: number; devices?: Array<Record<string, unknown>> }; allocations?: Array<Record<string, unknown>>; allocationMode?: string } | null>(null)
const loading = ref(false)
let pollTimer: number | undefined
let tickTimer: number | undefined
let logAbort: AbortController | null = null
let pendingLogs: PipelineLogEntry[] = []
let logFlush = 0

const terminal = computed(() => ['SUCCEEDED', 'FAILED', 'CANCELLED'].includes(run.value?.status || ''))
const canCancel = computed(() => !!run.value && !terminal.value)
const canRetry = computed(() => run.value?.canRetry
  ?? (run.value?.status === 'FAILED' && Number(run.value?.retryCount || 0) < Number(run.value?.maxRetry || 0)))
const canRerun = computed(() => run.value?.canRerun ?? run.value?.status === 'FAILED')
const retryRemaining = computed(() => run.value?.retryRemaining
  ?? Math.max(0, Number(run.value?.maxRetry || 0) - Number(run.value?.retryCount || 0)))
const canApprove = computed(() => run.value?.approvalStatus === 'PENDING')
const canStart = computed(() => run.value?.status === 'PREFLIGHTED' && !!run.value?.preflightSnapshotId
  && run.value?.approvalStatus !== 'PENDING' && run.value?.approvalStatus !== 'REJECTED' && run.value?.preflightStatus !== 'BLOCK')
const stages = computed(() => [...(run.value?.stages || [])].sort((a, b) => a.stageOrder - b.stageOrder))
const evalStage = computed(() => stages.value.find((s) => s.stageKey === 'EVALUATION'))
const gpuDevices = computed(() => (resources.value?.usage?.devices || []) as Array<Record<string, unknown>>)
const runAllocations = computed(() => resources.value?.allocations || [])
const nodeCatalog = computed(() => (resources.value?.nodes || []) as Array<Record<string, unknown>>)
const currentNodeId = computed(() => {
  const active = stages.value.find((stage) => stage.status === 'RUNNING')
  if (active?.nodeId) return String(active.nodeId)
  const current = stages.value.find((stage) => stage.stageKey === run.value?.currentStage)
  return current?.nodeId ? String(current.nodeId) : ''
})
const expandedGpu = ref(false)
const gpuNodeGroups = computed(() => {
  const map = new Map<string, {
    nodeId: string
    hostname: string
    state: string
    devices: Array<Record<string, unknown>>
  }>()
  for (const device of gpuDevices.value) {
    const nodeId = String(device.nodeId || '')
    if (!nodeId) continue
    let group = map.get(nodeId)
    if (!group) {
      group = { nodeId, hostname: String(device.hostname || ''), state: '', devices: [] }
      map.set(nodeId, group)
    }
    group.devices.push(device)
    if (!group.hostname && device.hostname) group.hostname = String(device.hostname)
  }
  for (const group of map.values()) {
    const states = group.devices.map((d) => String(d.state || ''))
    group.state = states.includes('active') ? 'active'
      : states.length && states.every((state) => state === 'offline') ? 'offline' : 'idle'
  }
  return [...map.values()]
})
const visibleGpuNodes = computed(() => expandedGpu.value ? gpuNodeGroups.value : gpuNodeGroups.value.slice(0, 6))
const costActual = computed(() => {
  try { return run.value?.costActualJson ? JSON.parse(run.value.costActualJson) : null } catch { return null }
})
const costLabel = computed(() => run.value?.status === 'FAILED' ? tt('pipelineDetail.costEstimated', '预估成本') : tt('pipelineDetail.costBilled', '计费成本'))
const billableMs = computed(() => Number(costActual.value?.billableDurationMs
  ?? costActual.value?.activeDurationMs ?? costActual.value?.durationMs ?? 0))
const errorHint = computed<{ title: string; detail: string } | null>(() => {
  const failed = stages.value.find((stage) => stage.status === 'FAILED')
  const logMessage = logs.value.find((entry) => /tokenizer|qwen3|transformers|architecture/i.test(entry.line))?.line || ''
  const message = `${run.value?.errorMessage || ''} ${failed?.errorMessage || ''} ${logMessage}`.toLowerCase()
  if (message.includes('tokenizer') || message.includes('qwen3')
      || message.includes('transformers') || message.includes('architecture')) {
    return {
      title: tt('pipelineDetail.errImageCompatTitle', '训练镜像与基座不兼容'),
      detail: tt('pipelineDetail.errImageCompatDetail', '当前训练镜像的 Transformers 版本不支持该基座模型。建议改用 Qwen2.5，或升级训练镜像到支持该模型的 Transformers 版本。')
    }
  }
  if (message.includes('retry limit exhausted')) {
    return {
      title: tt('pipelineDetail.errRetryTitle', '重试次数已用尽'),
      detail: tt('pipelineDetail.errRetryDetail', '可使用“重新运行”复制配置创建新运行；如果是镜像/模型兼容性问题，重试通常不会解决。')
    }
  }
  return null
})
const evalMetrics = computed(() => {
  try { return evalStage.value?.metricsJson ? JSON.parse(evalStage.value.metricsJson) : null } catch { return null }
})
const resourceRefs = computed<PipelineResourceRef[]>(() => {
  if (run.value?.resources?.length) return run.value.resources
  const fallback: PipelineResourceRef[] = []
  const push = (kind: string, id: unknown, link: string): void => {
    if (id) fallback.push({ kind, id: String(id), name: kindLabel(kind), link, available: true })
  }
  push('BASE_MODEL', run.value?.baseModelId, `/base-models/${run.value?.baseModelId}`)
  push('DATASET', run.value?.datasetId, `/datasets/${run.value?.datasetId}`)
  push('ARTIFACT', run.value?.artifactId, `/artifacts/${run.value?.artifactId}`)
  push('INFERENCE', run.value?.endpointId, `/inference/${run.value?.endpointId}`)
  return fallback
})

/** 状态样式。 */
function tone(value: string): string {
  if (['SUCCEEDED', 'PASS'].includes(value)) return 'ok'
  if (['FAILED', 'BLOCK', 'CANCELLED'].includes(value)) return 'danger'
  if (['RUNNING', 'QUEUED', 'PREFLIGHTED', 'WARN'].includes(value)) return 'warn'
  return ''
}

/** 加载运行。 */
async function load(): Promise<void> {
  run.value = await getPipelineRunRecord(runId)
  if (terminal.value) stopLogStream()
}

/** 日志时间格式：固定 YYYY-MM-DD HH:mm:ss.SSS，避免不同语言环境格式跳变。 */
function logTime(value?: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  const pad = (n: number, width = 2): string => String(n).padStart(width, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} `
    + `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}.`
    + pad(date.getMilliseconds(), 3)
}

/** 日期时间：固定 YYYY-MM-DD HH:mm:ss。 */
function dateTime(value?: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  const pad = (n: number): string => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} `
    + `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

/** 阶段 key 中文名。 */
function stageLabel(key?: string | null): string {
  const map: Record<string, string> = {
    BASE_MODEL: '基座',
    DATASET: '数据集',
    TRAINING: '训练',
    ARTIFACT: '制品',
    INFERENCE: '推理',
    EVALUATION: '评测'
  }
  return key ? tt(`pipelineDetail.stageName.${key}`, map[key] || key) : '—'
}

/** 资源状态中文名。 */
function statusLabel(value?: string | null): string {
  const map: Record<string, string> = {
    available: '可用',
    registered: '已注册',
    succeeded: '成功',
    stopped: '已停止',
    running: '运行中',
    active: '使用中',
    idle: '空闲',
    online: '在线',
    offline: '离线',
    failed: '失败',
    MISSING: '缺失'
  }
  return value ? tt(`pipelineDetail.resStatus.${value}`, map[value] || value) : ''
}

/** 资源短 ID。 */
function shortId(value: string): string {
  return value.length > 10 ? `…${value.slice(-8)}` : value
}

/** 资源类型中文名。 */
function kindLabel(kind: string): string {
  const map: Record<string, string> = {
    BASE_MODEL: '基座模型',
    DATASET: '数据集',
    ARTIFACT: '模型制品',
    NODE: '计算节点',
    TRAINING: '训练任务',
    INFERENCE: '推理服务',
    EVALUATION: '评测任务'
  }
  return tt(`pipelineDetail.resKind.${kind}`, map[kind] || kind)
}

/** 阶段耗时。 */
function stageDuration(stage: { startedAt?: string | null; finishedAt?: string | null; status: string }): string {
  if (!stage.startedAt) return '—'
  const end = stage.finishedAt ? new Date(stage.finishedAt).getTime() : now.value
  const start = new Date(stage.startedAt).getTime()
  if (Number.isNaN(start) || Number.isNaN(end) || end < start) return '—'
  return formatDuration((end - start) / 1000)
}

/** 日志关键词高亮分段。 */
function highlight(line: string): Array<{ text: string; match: boolean }> {
  const terms = logQuery.value.trim().split(/\s+/).filter(Boolean).slice(0, 5)
  if (!terms.length) return [{ text: line, match: false }]
  const escaped = terms.map((t) => t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'))
  const re = new RegExp(`(${escaped.join('|')})`, 'ig')
  return line.split(re).filter((part) => part !== '').map((part) => ({
    text: part,
    match: terms.some((term) => term.toLowerCase() === part.toLowerCase())
  }))
}

/** 合并实时日志，避免每行触发整数组复制。 */
function appendLog(entry: PipelineLogEntry): void {
  if (logMode.value !== 'live') return
  if (logs.value.some((item) => item.seq === entry.seq)) return
  pendingLogs.push(entry)
  if (!logFlush) {
    logFlush = window.requestAnimationFrame(() => {
      logs.value = [...logs.value, ...pendingLogs]
      pendingLogs = []
      logFlush = 0
      if (autoScroll.value) void scrollLogsToBottom()
    })
  }
}

/** 滚动到日志底部。 */
async function scrollLogsToBottom(): Promise<void> {
  await nextTick()
  if (logBox.value) logBox.value.scrollTop = logBox.value.scrollHeight
}

/** 加载日志并开启 SSE。 */
async function loadLogs(): Promise<void> {
  stopLogStream()
  logMode.value = 'live'
  logs.value = await listPipelineLogs(runId).catch(() => [])
  await nextTick()
  if (autoScroll.value) await scrollLogsToBottom()
  if (terminal.value) return
  logAbort = new AbortController()
  const after = logs.value.at(-1)?.seq ?? 0
  void streamPipelineLogs(runId, after, appendLog, logAbort.signal).catch(() => {})
}

/** 恢复归档日志。 */
async function restoreLogs(): Promise<void> {
  try {
    const result = await restorePipelineLogs(runId)
    toast.success(tt('pipelineDetail.restored', '已恢复日志') + `: ${result.restored}`)
    await loadLogs()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 检索日志；检索期间暂停实时流。 */
async function searchLogs(): Promise<void> {
  if (!logQuery.value.trim()) {
    await loadLogs()
    return
  }
  searching.value = true
  stopLogStream()
  try {
    logMode.value = 'search'
    logs.value = await searchPipelineLogs(runId, logQuery.value.trim())
  } finally {
    searching.value = false
  }
}

/** 返回实时日志。 */
async function returnLive(): Promise<void> {
  logQuery.value = ''
  await loadLogs()
}

/** 用户是否停留在日志底部。 */
function onLogScroll(): void {
  const box = logBox.value
  if (!box) return
  autoScroll.value = box.scrollHeight - box.scrollTop - box.clientHeight < 40
}

/** 加载资源视图。 */
async function loadResources(): Promise<void> {
  try {
    resources.value = await getPipelineResources(runId) as typeof resources.value
  } catch {
    // 资源视图失败不影响运行详情
  }
}

/** 节点展示名。 */
function nodeName(nodeId: unknown): string {
  const value = String(nodeId || '')
  const node = nodeCatalog.value.find((item) => String(item.nodeId) === value)
  const group = gpuNodeGroups.value.find((item) => item.nodeId === value)
  return String(node?.hostname || group?.hostname || (value ? shortId(value) : '—'))
}

/** GPU 卡序号。 */
function deviceIndexes(value: unknown): string {
  return Array.isArray(value) ? value.join(',') : '—'
}

/** 字节格式化。 */
function bytes(value: unknown): string {
  const n = Number(value || 0)
  if (n <= 0) return '—'
  if (n >= 1024 ** 3) return `${(n / 1024 ** 3).toFixed(1)} GiB`
  if (n >= 1024 ** 2) return `${(n / 1024 ** 2).toFixed(0)} MiB`
  return `${n} B`
}

/** 停止日志流。 */
function stopLogStream(): void {
  logAbort?.abort()
  logAbort = null
}

/** 取消。 */
async function cancel(): Promise<void> {
  loading.value = true
  try {
    run.value = await cancelPipelineRun(runId)
    toast.info(tt('pipelineDetail.cancelRequested', '取消请求已提交'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 审批。 */
async function review(approved: boolean): Promise<void> {
  const note = window.prompt(tt('pipelineDetail.approvalNote', '审批备注（可选）'), '') || ''
  loading.value = true
  try {
    run.value = approved
      ? await approvePipelineRun(runId, note)
      : await rejectPipelineRun(runId, note)
    toast.success(approved ? tt('pipelineDetail.approved', '审批通过') : tt('pipelineDetail.rejected', '已驳回'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 启动已审批运行。 */
async function start(): Promise<void> {
  if (!run.value?.preflightSnapshotId) return
  loading.value = true
  try {
    run.value = await startPipelineRun(runId, run.value.preflightSnapshotId)
    toast.success(tt('pipelineDetail.started', '已启动'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 重试。 */
async function retry(): Promise<void> {
  if (!canRetry.value) {
    toast.info(tt('pipelineDetail.retryExhausted', '重试次数已用完，请使用“重新运行”'))
    return
  }
  if (!window.confirm(tt('pipelineDetail.retryConfirm', '将从失败阶段重试，剩余 {n} 次，是否继续？', { n: retryRemaining.value }))) return
  loading.value = true
  try {
    run.value = await retryPipelineRun(runId) as unknown as PipelineRunRecord
    toast.success(tt('pipelineDetail.retrying', '已提交重试'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 复制为新运行：重试次数耗尽时仍可继续。 */
async function rerun(): Promise<void> {
  loading.value = true
  try {
    const next = await rerunPipelineRun(runId)
    toast.success(tt('pipelineDetail.rerunCreated', '已创建新的运行'))
    await router.push(`/pipeline/runs/${next.runId}`)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  await load().catch((e) => toast.error((e as Error).message))
  await loadLogs()
  void loadResources()
  tickTimer = window.setInterval(() => { now.value = Date.now() }, 1000)
  pollTimer = window.setInterval(() => {
    if (!terminal.value) {
      void load().catch(() => {})
      void loadResources()
    }
  }, 3000)
})
onBeforeUnmount(() => {
  if (pollTimer) window.clearInterval(pollTimer)
  if (tickTimer) window.clearInterval(tickTimer)
  if (logFlush) window.cancelAnimationFrame(logFlush)
  stopLogStream()
})
</script>

<template>
  <div>
    <PageHeader :title="run?.name || runId" :subtitle="run?.pathType || ''">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/pipeline/runs')"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
        <button v-if="canApprove" class="btn btn--primary" type="button" :disabled="loading" @click="review(true)">{{ tt('pipelineDetail.approve', '审批通过') }}</button>
        <button v-if="canApprove" class="btn" type="button" :disabled="loading" @click="review(false)">{{ tt('pipelineDetail.reject', '驳回') }}</button>
        <button v-if="canStart" class="btn btn--primary" type="button" :disabled="loading" @click="start"><PhPlay :size="15" />{{ tt('pipelineDetail.start', '启动') }}</button>
        <button v-if="canCancel" class="btn" type="button" :disabled="loading" @click="cancel"><PhStopCircle :size="15" />{{ tt('pipelineDetail.cancel', '取消') }}</button>
        <button v-if="run?.status === 'FAILED'" class="btn btn--primary" type="button" :disabled="loading || !canRetry" :title="canRetry ? `剩余 ${retryRemaining} 次` : '重试次数已用完'" @click="retry"><PhArrowClockwise :size="15" />{{ canRetry ? `${tt('pipelineDetail.retry', '重试')}（剩余 ${retryRemaining} 次）` : '重试次数已用完' }}</button>
        <button v-if="canRerun" class="btn" type="button" :disabled="loading" @click="rerun">重新运行</button>
      </template>
    </PageHeader>

    <section v-if="run" class="overview">
      <div class="overview__status"><span class="badge" :class="'badge--' + tone(run.status)">{{ run.status }}</span><span class="muted">{{ run.currentStage || '—' }}</span><RouterLink v-if="currentNodeId" :to="`/nodes/${currentNodeId}`" class="node-link">当前节点: {{ nodeName(currentNodeId) }}</RouterLink><span v-else-if="run.status === 'RUNNING'" class="muted">节点调度中</span><span v-if="run.approvalStatus && run.approvalStatus !== 'NOT_REQUIRED'" class="badge">{{ tt('pipelineDetail.approval', '审批') }}: {{ run.approvalStatus }} {{ run.approvalLevel ? `${run.approvalLevel}/${run.approvalTotalLevels}` : '' }}</span></div>
      <div class="overview__meta"><span>{{ tt('pipelineDetail.created', '创建') }}: {{ dateTime(run.createdAt) }}</span><span>{{ tt('pipelineDetail.started', '开始') }}: {{ dateTime(run.startedAt) }}</span><span>{{ tt('pipelineDetail.finished', '结束') }}: {{ dateTime(run.finishedAt) }}</span></div>
      <p v-if="run.errorMessage" class="error">{{ run.errorMessage }}</p>
      <div v-if="errorHint" class="error-hint">
        <b>{{ errorHint.title }}</b>
        <span>{{ errorHint.detail }}</span>
        <button class="link" type="button" @click="router.push('/base-models')">更换基座</button>
      </div>
      <p v-if="run.status === 'FAILED'" class="muted retry-note">剩余重试 {{ retryRemaining }} 次；次数用完后可使用“重新运行”创建新运行，不影响原记录。</p>
      <div v-if="costActual" class="overview__meta">
        <span>{{ costLabel }}: {{ costActual.totalCny ?? 0 }} CNY</span>
        <span>总跨度: {{ formatDuration(Number(costActual.wallClockMs ?? costActual.durationMs ?? 0) / 1000) }}</span>
        <span>计费时长: {{ formatDuration(billableMs / 1000) }}</span>
        <span>训练: {{ costActual.trainingCny ?? 0 }}</span>
        <span>推理: {{ costActual.inferenceCny ?? 0 }}</span>
        <span>存储: {{ costActual.storageAllocatedCny ?? 0 }}</span>
      </div>
      <p v-if="costActual" class="cost-note">费用按实际 GPU 执行时间估算；排队与重试等待不计费。</p>
    </section>

    <section v-if="run" class="panel stages">
      <div class="section-head"><b>{{ tt('pipelineDetail.stages', '阶段') }}</b><span class="muted">{{ tt('pipelineDetail.preflight', '预检') }}: {{ run.preflightStatus || '—' }}</span></div>
      <div class="stage-track">
        <div v-for="s in stages" :key="s.stageKey" class="stage" :class="'stage--' + tone(s.status)">
          <span class="stage__dot">{{ s.status === 'SUCCEEDED' ? '✓' : s.status === 'FAILED' ? '!' : s.stageOrder }}</span>
          <div><b>{{ s.stageName }}</b><small>{{ s.reused ? tt('pipelineDetail.reused', '复用') : s.status }} · {{ stageDuration(s) }}<template v-if="s.attempt && s.attempt > 1"> · 第 {{ s.attempt }} 次</template></small><RouterLink v-if="s.nodeId" :to="`/nodes/${s.nodeId}`" class="stage-node" @click.stop>{{ nodeName(s.nodeId) }}</RouterLink></div>
        </div>
      </div>
      <div v-if="evalMetrics" class="eval-summary">
        <b>{{ tt('pipelineDetail.eval', '评测摘要') }}</b>
        <span>Score: {{ evalMetrics.score ?? '—' }}</span>
        <span>Gate: {{ evalMetrics.gatePassed ? 'PASS' : 'FAIL' }}</span>
        <span>Task: {{ evalMetrics.evalTaskId }}</span>
      </div>
      <div v-if="resourceRefs.length" class="resources">
        <template v-for="r in resourceRefs" :key="r.kind + ':' + r.id">
          <RouterLink v-if="r.available !== false && r.link" :to="r.link" class="resource-chip" :title="`${kindLabel(r.kind)} ${r.id}`">
            <span>{{ kindLabel(r.kind) }}</span>
            <b>{{ r.name }}</b>
            <small>{{ shortId(r.id) }}</small>
            <em v-if="r.status">{{ statusLabel(r.status) }}</em>
          </RouterLink>
          <span v-else class="resource-chip resource-chip--missing">
            <span>{{ kindLabel(r.kind) }}</span>
            <b>{{ r.name }}</b>
            <small>{{ shortId(r.id) }}</small>
          </span>
        </template>
      </div>
    </section>

    <section v-if="resources?.usage" class="panel resources-view">
      <div class="section-head"><b>{{ tt('pipelineDetail.resources', '实时资源') }}</b><span class="muted">{{ gpuDevices.length }} GPU · {{ bytes(resources.usage.actualUsedBytes) }} / {{ bytes(resources.usage.totalBytes) }}</span></div>
      <div v-if="runAllocations.length" class="allocation-list">
        <b>{{ tt('pipelineDetail.runGpu', '本次运行 GPU 归属') }}</b><small class="muted">{{ resources?.allocationMode === 'STRICT_TASK_ID' ? '按训练任务/推理端点 taskId 精确匹配' : '未找到直接 GPU 归属，可能已释放或尚未调度' }}</small>
        <div v-for="(a, i) in runAllocations" :key="i" class="allocation-row">
          <span>{{ nodeName(a.nodeId) }} / GPU {{ deviceIndexes(a.deviceIndexes) }}</span>
          <span>{{ a.runtimeType || '' }} · {{ a.taskId || '' }}</span>
          <span>{{ bytes(a.vramUsedBytes) }}</span>
        </div>
      </div>
      <div class="gpu-grid">
        <RouterLink v-for="node in visibleGpuNodes" :key="node.nodeId" :to="`/nodes/${node.nodeId}`" class="gpu-node-card" :title="node.nodeId">
          <div class="gpu-node-card__head">
            <b>{{ node.hostname || shortId(node.nodeId) }}</b>
            <span :class="'node-state node-state--' + node.state">{{ statusLabel(node.state) }}</span>
          </div>
          <div v-for="d in node.devices" :key="String(d.deviceIndex)" class="gpu-row">
            <span>GPU {{ d.deviceIndex }} · {{ statusLabel(String(d.state || '')) }}</span>
            <small>{{ bytes(d.actualUsedBytes) }} / {{ bytes(d.totalBytes) }} · {{ d.activeLeaseCount ?? 0 }} leases</small>
          </div>
        </RouterLink>
      </div>
      <button v-if="gpuNodeGroups.length > 6" class="link gpu-more" type="button" @click="expandedGpu = !expandedGpu">
        {{ expandedGpu ? '收起' : `显示全部节点 (${gpuNodeGroups.length})` }}
      </button>
      <p v-if="!gpuDevices.length" class="muted">{{ tt('pipelineDetail.noGpu', '当前无 GPU 设备数据') }}</p>
    </section>

    <section class="panel logs">
      <div class="section-head logs__head">
        <b>{{ tt('pipelineDetail.logs', '日志') }}</b>
        <span class="muted">{{ logMode === 'search' ? '搜索结果' : '实时' }} · {{ logs.length }} {{ tt('pipelineDetail.lines', '行') }}</span>
        <input v-model="logQuery" class="log-search" :placeholder="tt('pipelineDetail.searchLogs', '检索日志（不区分大小写）')" @keyup.enter="searchLogs" />
        <button class="btn btn--ghost" type="button" :disabled="searching" @click="searchLogs">{{ tt('common.search', '搜索') }}</button>
        <button v-if="logMode === 'search'" class="btn btn--ghost" type="button" @click="returnLive">返回实时</button>
        <button class="btn btn--ghost" type="button" @click="restoreLogs">{{ tt('pipelineDetail.restore', '恢复归档') }}</button>
      </div>
      <div ref="logBox" class="log-box" role="log" aria-live="polite" @scroll="onLogScroll">
        <div v-for="entry in logs" :key="entry.seq" class="log-row">
          <time>{{ logTime(entry.createdAt) }}</time>
          <span class="log-stage" :title="entry.stageKey || '运行'">{{ entry.stageKey ? stageLabel(entry.stageKey) : '运行' }}</span>
          <code><span v-for="(part, i) in highlight(entry.line)" :key="i" :class="{ 'log-hit': part.match }">{{ part.text }}</span></code>
        </div>
        <p v-if="!logs.length" class="log-empty">{{ tt('pipelineDetail.noLogs', '暂无日志') }}</p>
      </div>
    </section>
  </div>
</template>

<style scoped>
.overview { display: flex; flex-wrap: wrap; gap: var(--space-3); align-items: center; justify-content: space-between; padding: var(--space-3) var(--space-4); margin-bottom: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); }
.overview__status { display: flex; align-items: center; gap: var(--space-2); }
.overview__meta { display: flex; flex-wrap: wrap; gap: var(--space-3); color: var(--text-secondary); font-size: var(--fs-small); }
.error { width: 100%; margin: 0; color: var(--color-danger); font-size: var(--fs-small); }
.retry-note { width: 100%; margin: 0; font-size: var(--fs-caption); }
.error-hint { display: flex; flex-wrap: wrap; gap: var(--space-2); align-items: center; width: 100%; padding: var(--space-2); border-radius: var(--radius-md); background: var(--color-warning-soft, var(--bg-muted)); font-size: var(--fs-small); }
.error-hint b { color: var(--color-warning); }
.stages, .logs { margin-bottom: var(--space-3); }
.section-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: var(--space-3); }
.stage-track { display: flex; gap: var(--space-2); overflow-x: auto; padding-bottom: var(--space-2); }
.stage { display: flex; align-items: center; gap: var(--space-2); min-width: 150px; padding: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); }
.stage__dot { display: grid; place-items: center; width: 26px; height: 26px; border-radius: 50%; background: var(--bg-muted); font-size: var(--fs-caption); }
.stage--ok .stage__dot { background: var(--color-success); color: #fff; }
.stage--warn .stage__dot { background: var(--color-warning); color: #fff; }
.stage--danger .stage__dot { background: var(--color-danger); color: #fff; }
.stage b { display: block; font-size: var(--fs-small); }
.stage small { color: var(--text-secondary); font-size: var(--fs-caption); }
.stage-node { display: block; margin-top: 2px; color: var(--color-primary); font-size: var(--fs-caption); text-decoration: none; }
.node-link { color: var(--color-primary); font-size: var(--fs-small); text-decoration: none; }
.resources { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-top: var(--space-3); }
.resource-chip { display: inline-flex; align-items: center; gap: var(--space-2); max-width: 100%; padding: 5px var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); color: var(--text-primary); text-decoration: none; font-size: var(--fs-small); }
.resource-chip > span { color: var(--text-secondary); font-size: var(--fs-caption); }
.resource-chip b { max-width: 260px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.resource-chip small { color: var(--text-secondary); font-family: var(--font-mono); font-size: var(--fs-caption); }
.resource-chip em { color: var(--text-secondary); font-size: var(--fs-caption); font-style: normal; }
a.resource-chip:hover { border-color: var(--color-primary); }
.resource-chip--missing { opacity: .6; }
.eval-summary { display: flex; flex-wrap: wrap; gap: var(--space-3); align-items: center; margin-top: var(--space-3); padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: var(--bg-muted); font-size: var(--fs-small); }
.allocation-list { display: flex; flex-direction: column; gap: var(--space-1); margin-bottom: var(--space-3); padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: var(--bg-muted); font-size: var(--fs-small); }
.allocation-row { display: grid; grid-template-columns: 2fr 2fr 1fr; gap: var(--space-2); }
.gpu-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(190px, 1fr)); gap: var(--space-2); }
.gpu-card { display: flex; flex-direction: column; gap: 3px; padding: var(--space-2) var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); }
.gpu-card span, .gpu-card small { color: var(--text-secondary); font-size: var(--fs-caption); }
.gpu-node-card { display: flex; flex-direction: column; gap: var(--space-1); padding: var(--space-2) var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); color: var(--text-primary); text-decoration: none; }
.gpu-node-card:hover { border-color: var(--color-primary); }
.gpu-node-card__head { display: flex; justify-content: space-between; gap: var(--space-2); align-items: center; }
.gpu-node-card__head b { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.gpu-row { display: flex; flex-direction: column; gap: 1px; color: var(--text-secondary); font-size: var(--fs-caption); }
.gpu-row small { color: var(--text-tertiary); }
.node-state { color: var(--text-secondary); font-size: var(--fs-caption); }
.node-state--active { color: var(--color-success); }
.node-state--offline { color: var(--text-tertiary); }
.gpu-more { margin-top: var(--space-2); }
.cost-note { width: 100%; margin: 0; color: var(--text-tertiary); font-size: var(--fs-caption); }
.log-search { height: 28px; padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); font-size: var(--fs-small); }
.logs__head { flex-wrap: wrap; gap: var(--space-2); }
.log-box { max-height: 480px; overflow: auto; padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: #111827; color: #d1d5db; font-family: var(--font-mono); font-size: var(--fs-caption); }
.log-row { display: grid; grid-template-columns: 190px 64px minmax(0, 1fr); gap: var(--space-2); align-items: start; padding: 1px 0; }
.log-row time { color: #93c5fd; white-space: nowrap; }
.log-stage { color: #fbbf24; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.log-row code { white-space: pre-wrap; overflow-wrap: anywhere; font-family: inherit; }
.log-hit { background: #facc15; color: #111827; border-radius: 2px; }
.log-empty { margin: 0; color: #9ca3af; }
.badge { padding: 2px 8px; border-radius: var(--radius-full); background: var(--bg-muted); font-size: var(--fs-caption); }
.badge--ok { color: var(--color-success); }
.badge--warn { color: var(--color-warning); }
.badge--danger { color: var(--color-danger); }
@media (max-width: 640px) {
  .overview { align-items: flex-start; }
  .overview__meta { flex-direction: column; gap: var(--space-1); }
  .stage-track { padding-bottom: var(--space-3); }
  .eval-summary { display: flex; flex-wrap: wrap; gap: var(--space-3); align-items: center; margin-top: var(--space-3); padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: var(--bg-muted); font-size: var(--fs-small); }
.allocation-list { display: flex; flex-direction: column; gap: var(--space-1); margin-bottom: var(--space-3); padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: var(--bg-muted); font-size: var(--fs-small); }
.allocation-row { display: grid; grid-template-columns: 2fr 2fr 1fr; gap: var(--space-2); }
.gpu-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(190px, 1fr)); gap: var(--space-2); }
.gpu-card { display: flex; flex-direction: column; gap: 3px; padding: var(--space-2) var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); }
.gpu-card span, .gpu-card small { color: var(--text-secondary); font-size: var(--fs-caption); }
.gpu-node-card { display: flex; flex-direction: column; gap: var(--space-1); padding: var(--space-2) var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); color: var(--text-primary); text-decoration: none; }
.gpu-node-card:hover { border-color: var(--color-primary); }
.gpu-node-card__head { display: flex; justify-content: space-between; gap: var(--space-2); align-items: center; }
.gpu-node-card__head b { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.gpu-row { display: flex; flex-direction: column; gap: 1px; color: var(--text-secondary); font-size: var(--fs-caption); }
.gpu-row small { color: var(--text-tertiary); }
.node-state { color: var(--text-secondary); font-size: var(--fs-caption); }
.node-state--active { color: var(--color-success); }
.node-state--offline { color: var(--text-tertiary); }
.gpu-more { margin-top: var(--space-2); }
.cost-note { width: 100%; margin: 0; color: var(--text-tertiary); font-size: var(--fs-caption); }
.log-box { max-height: 320px; }
.log-row { grid-template-columns: 1fr; gap: 2px; }
  .resources { flex-direction: column; align-items: flex-start; gap: var(--space-2); }
}
</style>
