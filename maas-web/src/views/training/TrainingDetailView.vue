<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * TrainingDetailView 训练任务详情 —— 对照训练规划 第 3 步
 *
 * 状态卡 + 任务信息 + 训练指标（解析 metricsJson）+ 训练产物（artifact-service）+ 日志（缺口→空态）。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch, type Component } from 'vue'
import { useBackToList } from '@/composables/useBackToList'
import { listImageArtifacts, resolveImageArtifact as resolveImageArtifactApi } from '@/api/images'
import { getNode } from '@/api/nodes'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowClockwise, PhArrowCounterClockwise, PhArrowLeft, PhArrowSquareOut, PhArrowsClockwise, PhBookmarkSimple, PhBroadcast, PhCaretLeft, PhCaretRight, PhChartLine, PhClockCounterClockwise, PhCopy, PhEye, PhFile, PhFloppyDisk, PhFolder, PhFolderOpen, PhGauge, PhMagnifyingGlass, PhPackage, PhPause, PhPencil, PhPlay, PhPlusCircle, PhProhibit, PhPulse, PhStopCircle, PhTerminalWindow, PhTrash, PhWarning, PhX, PhXCircle } from '@phosphor-icons/vue'
import { ConfirmDialog, EmptyState, ErrorState, FilePreviewDialog, InfoHint, Modal, PageHeader, PaginationBar, ProgressBar, StatusTag, TrainingChart } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { usePolling } from '@/composables/usePolling'
import { useEventStream } from '@/composables/useEventStream'
import {
  getTrainingCheckpoints,
  cleanupStaleTrainingCheckpoints,
  resumeTrainingFromCheckpoint,
  syncTrainingCheckpoints,
  resumeTrainingJob,
  pauseTrainingJob,
  getTrainingJob,
  getTrainingMetrics,
  getTrainingRuntime,
  getTrainingLogs,
  getTrainingStateEvents,
  getTrainerRecipes,
  listTrainingJobs,
  saveTrainingCheckpoint,
  type TrainingCheckpoint,
  type TrainingMetricPoint,
  type TrainingMetrics,
  type TrainingRuntime,
  type TrainingRuntimeLog,
  type TrainingRuntimePoint,
  type TrainingJobLog,
  type TrainingStateEvent,
  type TrainerRecipe,
  type TrainerControlCapability
} from '@/api/training'
import { lifecycleActions, runLifecycle } from '@/composables/useTrainingLifecycle'
import { getBaseModel } from '@/api/baseModels'
import { getDataset } from '@/api/datasets'
import { getArtifact, listArtifactFiles, type Artifact, type ArtifactFileEntry } from '@/api/artifacts'
import { artifactArchiveLoader, artifactFileLoader, artifactFileUrlLoader, artifactParquetLoader } from '@/api/filePreview'
import type { TrainingJob, TrainingMethod, TrainingStatus } from '@/api/types'
import { tt } from '@/utils/i18nText'
import { readableRuntimeError } from '@/utils/runtimeError'
import { copyText as copyToClipboard } from '@/utils/clipboard'
import { useAssistantContext } from '@/composables/useAssistantContext'
import { pageFacts } from '@/components/assistant/contextSchema'

const route = useRoute()
const router = useRouter()
const goBack = useBackToList('/training')
const toast = useToast()
const { formatBytes, formatDate } = useLocale()

const id = computed(() => String(route.params.id))
const job = ref<TrainingJob | null>(null)

// SSE：任务状态、运行时增量进度/指标点、实时日志（轮询仅作低频对账/兜底）
const stream = useEventStream(['training-job', 'training-runtime', 'training-log'], (e) => {
  const d = e.data as Record<string, unknown>
  if (e.topic === 'training-runtime') {
    applyRuntimeEvent(d)
    return
  }
  if (e.topic === 'training-log') {
    applyLogEvent(d)
    return
  }
  if (!job.value || String(d.id) !== String(job.value.id)) return
  if (typeof d.status === 'string') job.value.status = d.status as typeof job.value.status
  if (typeof d.progress === 'number') job.value.progress = d.progress
  if (d.retryCount != null) job.value.retryCount = Number(d.retryCount)
  if (typeof d.errorMessage === 'string') job.value.errorMessage = d.errorMessage || undefined
  if (job.value.status !== 'failed' && job.value.status !== 'abandoned') job.value.errorMessage = undefined
  if (['succeeded', 'failed', 'cancelled', 'abandoned'].includes(job.value.status)) {
    void refreshAux()
    polling.sync()
  }
})
const baseModelName = ref('')
const datasetName = ref('')
const artifact = ref<Artifact | null>(null)
const artifactFiles = ref<ArtifactFileEntry[]>([])
const artifactPrefix = ref('')
const artifactPreviewVisible = ref(false)
const artifactPreviewIndex = ref(0)

/** 产物文件树节点（由扁平文件路径在前端聚合）。 */
interface ArtifactTreeEntry {
  name: string
  path: string
  dir: boolean
  size: number
  count?: number
  lastModified?: string
}

/** 当前目录下的子目录与文件（按名称排序）。 */
const artifactEntries = computed<ArtifactTreeEntry[]>(() => {
  const prefix = artifactPrefix.value
  const dirs = new Map<string, { size: number; count: number; lastModified?: string }>()
  const files: ArtifactTreeEntry[] = []
  for (const f of artifactFiles.value) {
    const full = f.name.replace(/^\/+/, '')
    if (!full.startsWith(prefix)) continue
    const rest = full.slice(prefix.length)
    if (!rest) continue
    const slash = rest.indexOf('/')
    if (slash >= 0) {
      const name = rest.slice(0, slash)
      const agg = dirs.get(name) ?? { size: 0, count: 0, lastModified: undefined }
      agg.size += f.size
      agg.count += 1
      if (f.lastModified && (!agg.lastModified || f.lastModified > agg.lastModified)) {
        agg.lastModified = f.lastModified
      }
      dirs.set(name, agg)
    } else {
      files.push({ name: rest, path: full, dir: false, size: f.size, lastModified: f.lastModified })
    }
  }
  const dirEntries = [...dirs.entries()]
    .map(([name, agg]) => ({
      name,
      path: `${prefix}${name}/`,
      dir: true,
      size: agg.size,
      count: agg.count,
      lastModified: agg.lastModified
    }))
    .sort((a, b) => a.name.localeCompare(b.name))
  files.sort((a, b) => a.name.localeCompare(b.name))
  return [...dirEntries, ...files]
})

/** 产物目录面包屑。 */
const artifactCrumbs = computed(() => {
  const items = [{ label: tt('artifactDetail.rootDir', '根目录'), path: '' }]
  let acc = ''
  for (const seg of artifactPrefix.value.split('/').filter(Boolean)) {
    acc += `${seg}/`
    items.push({ label: seg, path: acc })
  }
  return items
})

/** 文件预览列表（保留完整相对路径，供分片加载使用）。 */
const artifactPreviewFiles = computed(() => artifactFiles.value.map((f) => ({ name: f.name, size: f.size })))
const artifactLoader = computed(() => artifactFileLoader(String(artifact.value?.id ?? '')))
const artifactUrlLoader = computed(() => artifactFileUrlLoader(String(artifact.value?.id ?? '')))
const artifactArchiveLoaderRef = computed(() => artifactArchiveLoader(String(artifact.value?.id ?? '')))
const artifactParquetLoaderRef = computed(() => artifactParquetLoader(String(artifact.value?.id ?? '')))

/** 进入产物子目录。 */
function openArtifactDir(path: string): void {
  artifactPrefix.value = path
}

/** 点击产物文件：打开通用文件预览。 */
function openArtifactFile(entry: ArtifactTreeEntry): void {
  const idx = artifactFiles.value.findIndex((f) => f.name === entry.path)
  artifactPreviewIndex.value = idx >= 0 ? idx : 0
  artifactPreviewVisible.value = true
}

/** 文件修改时间：优先对象时间，缺失时回退制品更新时间/创建时间。 */
function artifactEntryTime(entry: ArtifactTreeEntry): string | undefined {
  return entry.lastModified || artifact.value?.updatedAt || artifact.value?.createdAt
}

watch(() => artifact.value?.id, () => { artifactPrefix.value = '' })

const checkpoints = ref<TrainingCheckpoint[]>([])
const syncingCheckpoints = ref(false)
const cleaningCheckpoints = ref(false)
const cleanupVisible = ref(false)
const showStaleCheckpoints = ref(false)
const ckptFileDetail = ref<{ name: string; uri: string; sha256?: string } | null>(null)
const ckptDetail = ref<TrainingCheckpoint | null>(null)
const resuming = ref(false)
const loading = ref(true)
const failed = ref(false)
const lifecycle = ref<{ visible: boolean; key: string }>({ visible: false, key: '' })
const events = ref<TrainingStateEvent[]>([])
const eventsLoading = ref(false)
const eventsTotal = ref(0)
const eventsPage = ref(1)
const eventsSize = ref(20)
const logsMode = ref(false)
const logsHistory = ref<TrainingJobLog[]>([])
const logsTotal = ref(0)
const logsPage = ref(1)
const autoRetryDraft = ref(true)
const heartbeatDraft = ref<number | null>(null)
const highlightStep = ref<number | null>(null)

// 完整指标弹窗
// 配方控制能力（按 trainerId 拉取，决定按钮显隐/禁用）
const recipes = ref<TrainerRecipe[]>([])
const pauseVisible = ref(false)
const pauseChoice = ref<'freeze' | 'checkpoint'>('freeze')

const metricsVisible = ref(false)
const metricsLoading = ref(false)
const metricsFailed = ref(false)
const metricsData = ref<TrainingMetrics | null>(null)

/* ---------- 实时运行时（阶段/指标点/日志） ---------- */
const runtime = ref<TrainingRuntime | null>(null)
const MAX_RUNTIME_POINTS = 6000
const MAX_RUNTIME_LOGS = 1000
let runtimeFlushTimer: ReturnType<typeof setTimeout> | null = null
const pendingRuntimePoints: TrainingRuntimePoint[] = []
const pendingRuntimeLogs: TrainingRuntimeLog[] = []

/** 数字字段解析：非法/缺失返回 undefined。 */
function runtimeNumber(v: unknown): number | undefined {
  if (v == null || v === '') return undefined
  const n = Number(v)
  return Number.isFinite(n) ? n : undefined
}

/** SSE 指标点 → 前端运行时点。 */
function toRuntimePoint(v: unknown): TrainingRuntimePoint | null {
  if (!v || typeof v !== 'object') return null
  const o = v as Record<string, unknown>
  const step = runtimeNumber(o.step)
  if (step == null) return null
  return {
    step,
    epoch: runtimeNumber(o.epoch),
    loss: runtimeNumber(o.loss),
    learningRate: runtimeNumber(o.learningRate),
    gradNorm: runtimeNumber(o.gradNorm)
  }
}

/** 按 step 合并指标点：同 step 覆盖，乱序回放插入，保留尾部上限。 */
function mergeRuntimePoints(base: TrainingRuntimePoint[], incoming: TrainingRuntimePoint[]): TrainingRuntimePoint[] {
  const out = base.slice()
  for (const p of incoming) {
    const last = out[out.length - 1]
    if (!last || p.step > last.step) {
      out.push(p)
      continue
    }
    if (p.step === last.step) {
      out[out.length - 1] = { ...last, ...p }
      continue
    }
    const idx = out.findIndex((row) => row.step >= p.step)
    if (idx < 0) out.push(p)
    else if (out[idx].step === p.step) out[idx] = { ...out[idx], ...p }
    else out.splice(idx, 0, p)
  }
  return out.length > MAX_RUNTIME_POINTS ? out.slice(-MAX_RUNTIME_POINTS) : out
}

/** 合并待处理点/日志，避免高频事件逐条触发表格与图表重算。 */
function flushRuntimeEvents(): void {
  runtimeFlushTimer = null
  if (!runtime.value) return
  if (pendingRuntimePoints.length) {
    runtime.value.points = mergeRuntimePoints(runtime.value.points, pendingRuntimePoints.splice(0))
  }
  if (pendingRuntimeLogs.length) {
    runtime.value.logs = [...runtime.value.logs, ...pendingRuntimeLogs.splice(0)].slice(-MAX_RUNTIME_LOGS)
  }
}

function scheduleRuntimeFlush(): void {
  if (runtimeFlushTimer) return
  runtimeFlushTimer = setTimeout(flushRuntimeEvents, 250)
}

/** 确保当前任务的运行时对象存在。 */
function ensureRuntime(taskId: string): TrainingRuntime {
  if (!runtime.value || String(runtime.value.taskId) !== taskId) {
    runtime.value = { taskId, available: false, progress: job.value?.progress ?? 0, points: [], logs: [] }
  }
  return runtime.value
}

/** 处理 training-runtime 增量事件。 */
function applyRuntimeEvent(d: Record<string, unknown>): void {
  const taskId = String(d.taskId ?? d.id ?? '')
  if (!taskId || taskId !== id.value) return
  const rt = ensureRuntime(taskId)
  rt.available = true
  if (typeof d.phase === 'string') rt.phase = d.phase
  if (typeof d.progress === 'number') {
    rt.progress = d.progress
    if (job.value) job.value.progress = d.progress
  }
  if (d.step != null) rt.step = runtimeNumber(d.step)
  if (d.totalSteps != null) rt.totalSteps = runtimeNumber(d.totalSteps)
  if (d.metrics && typeof d.metrics === 'object') rt.metrics = d.metrics as Record<string, unknown>
  const point = toRuntimePoint(d.point)
  if (point) pendingRuntimePoints.push(point)
  if (point || pendingRuntimeLogs.length) scheduleRuntimeFlush()
}

/** 处理 training-log 增量事件。 */
function applyLogEvent(d: Record<string, unknown>): void {
  const taskId = String(d.taskId ?? d.id ?? '')
  if (!taskId || taskId !== id.value) return
  ensureRuntime(taskId)
  const message = typeof d.message === 'string' ? d.message : ''
  if (!message) return
  pendingRuntimeLogs.push({
    time: typeof d.time === 'string' ? d.time : new Date().toISOString(),
    level: typeof d.level === 'string' ? d.level : 'INFO',
    message
  })
  scheduleRuntimeFlush()
}

/* ---------- 节点名称（可读；一般与主机名同名） ---------- */
const nodeLabel = ref<string | null>(null)
async function resolveNodeLabel(): Promise<void> {
  const nid = job.value?.targetNodeId
  nodeLabel.value = null
  if (!nid) return
  try {
    const n = await getNode(nid)
    nodeLabel.value = n.hostname || n.ipAddress || nid
  } catch {
    nodeLabel.value = nid
  }
}
watch(() => job.value?.targetNodeId, () => { void resolveNodeLabel() })

/* ---------- 运行时镜像 → 镜像产物详情（热点链接） ---------- */
const imageArtifactId = ref<string | null>(null)
async function resolveImageArtifact(): Promise<void> {
  const ref_ = job.value?.runtimeImage || job.value?.imageOverride || ''
  imageArtifactId.value = null
  if (!ref_) return
  try {
    const hit = await resolveImageArtifactApi(ref_)       // 精确按 仓库[:tag] 定位
    imageArtifactId.value = hit?.id != null ? String(hit.id) : null
  } catch {
    try {
      const res = await listImageArtifacts({ keyword: ref_, size: 1 })
      const first = res.items?.[0]
      imageArtifactId.value = first ? String(first.id) : null
    } catch {
      imageArtifactId.value = null
    }
  }
}
watch(() => job.value?.runtimeImage ?? job.value?.imageOverride, () => { void resolveImageArtifact() })

/** 滚动到本页「训练检查点」卡（页内锚点）。 */
function scrollToCheckpoints(): void {
  document.getElementById('training-checkpoints')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

async function loadRuntime(): Promise<void> {
  try {
    runtime.value = await getTrainingRuntime(id.value)
  } catch {
    // 运行时接口不可用时不阻断详情页
  }
}

let liveRefreshing = false
let auxRefreshing = false
let lastAuxAt = 0

/** 日志合并：按时间/级别/内容去重，保留尾部上限。 */
function mergeRuntimeLogs(base: TrainingRuntimeLog[], extra: TrainingRuntimeLog[]): TrainingRuntimeLog[] {
  const seen = new Set(base.map((l) => `${l.time}|${l.level}|${l.message}`))
  const out = base.slice()
  for (const log of extra) {
    const key = `${log.time}|${log.level}|${log.message}`
    if (seen.has(key)) continue
    seen.add(key)
    out.push(log)
  }
  return out.slice(-MAX_RUNTIME_LOGS)
}

/** 轻量实时刷新：只拉任务状态与运行时快照，用于 SSE 对账/断线兜底。 */
async function refreshLive(): Promise<void> {
  if (liveRefreshing) return
  liveRefreshing = true
  try {
    const [j, snapshot] = await Promise.all([
      getTrainingJob(id.value),
      getTrainingRuntime(id.value).catch(() => null)
    ])
    job.value = j
    flushRuntimeEvents()
    if (snapshot) {
      const current = runtime.value
      snapshot.points = current && String(current.taskId) === String(snapshot.taskId)
        ? mergeRuntimePoints(snapshot.points, current.points)
        : snapshot.points
      snapshot.logs = current && String(current.taskId) === String(snapshot.taskId)
        ? mergeRuntimeLogs(snapshot.logs, current.logs)
        : snapshot.logs
      runtime.value = snapshot
    }
  } catch {
    // 实时接口失败由轮询/SSE 重连继续兜底
  } finally {
    liveRefreshing = false
  }
}

/** 辅助数据刷新：产物、检查点、状态事件（低频，不参与实时 tick）。 */
async function refreshAux(): Promise<void> {
  if (auxRefreshing) return
  auxRefreshing = true
  try {
    const j = job.value
    if (!j) return
    if (j.outputArtifactId) {
      artifact.value = await getArtifact(j.outputArtifactId).catch(() => artifact.value)
      if (artifact.value) {
        artifactFiles.value = await listArtifactFiles(artifact.value.id).catch(() => artifactFiles.value)
      }
    }
    checkpoints.value = await getTrainingCheckpoints(id.value).catch(() => checkpoints.value)
    await loadEvents()
    lastAuxAt = Date.now()
  } finally {
    auxRefreshing = false
  }
}

/** 阶段 → 展示文案。 */
const phaseLabel = computed(() => {
  const p = runtime.value?.phase
  if (!p) return ''
  const map: Record<string, string> = {
    'prepare-data': tt('training.phasePrepareData', '数据加载'),
    tokenize: tt('training.phaseTokenize', 'Tokenize'),
    model: tt('training.phaseModel', '模型加载'),
    lora: tt('training.phaseLora', 'LoRA 注入'),
    train: tt('training.phaseTrain', '训练中'),
    save: tt('training.phaseSave', '保存 Checkpoint'),
    upload: tt('training.phaseUpload', '上传产物'),
    cleanup: tt('training.phaseCleanup', '清理缓存')
  }
  return map[p] ?? p
})

/** 有效进度：优先实时进度。 */
const effectiveProgress = computed(() =>
  runtime.value?.available ? runtime.value.progress : job.value?.progress ?? 0
)

/** 最新指标值（取最后一个含该指标的点；实时点优先，回退产物指标）。 */
function latestMetric(key: string): number | undefined {
  const pts = chartSourcePoints.value
  for (let i = pts.length - 1; i >= 0; i--) {
    const value = (pts[i] as unknown as Record<string, unknown>)[key]
    if (typeof value === 'number') return value
  }
  return undefined
}

/** 最新步数与轮次，用于指标标题旁的辅助信息。 */
const latestStep = computed(() => latestMetric('step'))
const latestEpoch = computed(() => latestMetric('epoch'))

/** 趋势：比较最近两个有效值。 */
function metricTrend(key: string): 'up' | 'down' | 'flat' | '' {
  const pts = chartSourcePoints.value
  const values = pts
    .map((p) => (p as unknown as Record<string, unknown>)[key])
    .filter((v): v is number => typeof v === 'number')
  if (values.length < 2) return ''
  const a = values[values.length - 2]
  const b = values[values.length - 1]
  return b > a ? 'up' : b < a ? 'down' : 'flat'
}

/** 指标卡（loss/lr/gradNorm + 趋势）。 */
const metricCards = computed(() => {
  const fmt = (v?: number): string =>
    v == null ? '—' : Number.isInteger(v) ? String(v) : v.toFixed(4)
  return [
    { key: 'loss', label: tt('trainingDetail.metricLoss', 'Loss'), value: fmt(latestMetric('loss')), trend: metricTrend('loss') },
    { key: 'learningRate', label: tt('trainingDetail.metricLr', 'Learning Rate'), value: latestMetric('learningRate')?.toFixed(7) ?? '—', trend: metricTrend('learningRate') },
    { key: 'gradNorm', label: tt('trainingDetail.metricGradNorm', 'Grad Norm'), value: fmt(latestMetric('gradNorm')), trend: metricTrend('gradNorm') }
  ]
})

/** 阶段说明。 */
function phaseHint(phase?: string): string {
  const map: Record<string, string> = {
    'prepare-data': tt('trainingDetail.hintPhaseData', '读取数据集并进行格式校验'),
    tokenize: tt('trainingDetail.hintPhaseTokenize', '将文本转为模型可理解的数字编号'),
    model: tt('trainingDetail.hintPhaseModel', '载入基座模型'),
    lora: tt('trainingDetail.hintPhaseLora', '载入基座模型并注入 LoRA 适配层'),
    train: tt('trainingDetail.hintPhaseTrain', '迭代更新 LoRA 参数，基座模型冻结不变'),
    save: tt('trainingDetail.hintPhaseSave', '保存 LoRA 适配器与训练状态'),
    upload: tt('trainingDetail.hintPhaseUpload', '把产物上传到对象存储并注册制品'),
    cleanup: tt('trainingDetail.hintPhaseCleanup', '清理本地缓存')
  }
  return (phase && map[phase]) || tt('trainingDetail.hintPhaseGeneric', '训练全流程阶段')
}

/** 指标卡说明。 */
function metricHint(key: string): string {
  if (key === 'step') return tt('trainingDetail.hintStep', '已累计完成的训练步数')
  if (key === 'epoch') return tt('trainingDetail.hintEpoch', '已完成训练轮次，按整数显示')
  if (key === 'loss') return tt('trainingDetail.hintLoss', '越低越好，表示预测与真实值的差距')
  if (key === 'gradNorm') return tt('trainingDetail.hintGradNorm', '稳定在 1 左右正常，过高需警惕梯度爆炸')
  return tt('trainingDetail.hintLr', '训练过程中按余弦策略衰减')
}

/** ETA 展示（秒 → 时分秒）。 */
const etaText = computed(() => {
  const eta = runtime.value?.metrics?.etaSeconds
  if (typeof eta !== 'number' || eta <= 0) return '—'
  const h = Math.floor(eta / 3600)
  const m = Math.floor((eta % 3600) / 60)
  const s = Math.round(eta % 60)
  return h > 0 ? `${h}h ${m}m` : `${m}m ${s}s`
})

/* ---------- 日志窗口 ---------- */
const logPaused = ref(false)
const logFilter = ref('')
const logBox = ref<HTMLElement | null>(null)
const warnDismissed = ref(false)
const firstWarn = computed(() =>
  (runtime.value?.logs ?? []).find((l) => ['warn', 'warning'].includes((l.level ?? '').toLowerCase()))
)
/** 已知告警解释（关键词 → 说明）。 */
function warnExplanation(message: string): string {
  const m = message.toLowerCase()
  if (m.includes('hash') || m.includes('fingerprint')) {
    return tt('trainingDetail.warnHash', '哈希/缓存警告：不影响训练，仅提示数据集缓存未生效')
  }
  return tt('trainingDetail.warnGeneric', '出现警告：请检查数据或依赖，通常不影响训练继续')
}

/** 产物文件用途说明（按文件名匹配，兼容子目录路径）。 */
function fileHint(name: string): string {
  const base = name.split('/').pop() || name
  const map: Record<string, string> = {
    'adapter_model.safetensors': tt('trainingDetail.fileAdapterModel', 'LoRA 权重文件，用于推理时加载'),
    'adapter_config.json': tt('trainingDetail.fileAdapterConfig', 'LoRA 配置文件，记录 rank/alpha 等参数'),
    'tokenizer.json': tt('trainingDetail.fileTokenizer', '分词器文件，与基座模型配套使用'),
    'trainer_state.json': tt('trainingDetail.fileTrainerState', '训练状态与日志历史'),
    'training_metrics.jsonl': tt('trainingDetail.fileMetrics', '逐 step 训练指标（loss/lr 等）'),
    'README.md': tt('trainingDetail.fileReadme', '制品说明（模型卡）')
  }
  return map[base] || tt('trainingDetail.fileGeneric', '训练产物文件')
}

const filteredLogs = computed(() => {
  const logs = logsMode.value
    ? logsHistory.value.map((l) => ({ time: l.time, level: l.level, message: l.message }))
    : (runtime.value?.logs ?? [])
  const q = logFilter.value.trim().toLowerCase()
  const list = q ? logs.filter((l) => (l.message ?? '').toLowerCase().includes(q)) : logs
  return list.slice(-500)
})
watch(filteredLogs, () => {
  if (logPaused.value) return
  void nextTick(() => {
    if (logBox.value) logBox.value.scrollTop = logBox.value.scrollHeight
  })
})

/* ---------- 曲线图数据源 ---------- */

/** 图表数据源：优先实时点，其次产物指标。 */
const chartSourcePoints = computed<TrainingMetricPoint[]>(() => {
  const live = runtime.value?.points ?? []
  if (live.length) return live
  return (metricsData.value?.points ?? []).map((p) => ({
    step: p.step,
    epoch: p.epoch,
    loss: p.loss,
    learningRate: p.learningRate
  }))
})

async function openMetrics(): Promise<void> {
  metricsVisible.value = true
  metricsLoading.value = true
  metricsFailed.value = false
  try {
    metricsData.value = await getTrainingMetrics(id.value)
  } catch (e) {
    metricsFailed.value = true
    toast.error((e as Error).message)
  } finally {
    metricsLoading.value = false
  }
}

/** 解析 configJson → 超参对象。 */
const params = computed<Record<string, unknown>>(() => parseJson(job.value?.configJson))

/** 解析 metricsJson → 指标对象。 */
const METRIC_ORDER = ['loss', 'evalLoss', 'eval_loss', 'learningRate', 'learning_rate', 'lr', 'gradNorm', 'grad_norm', 'accuracy', 'f1', 'f1Macro', 'evalAccuracy', 'evalF1', 'epoch', 'step', 'runtime', 'trainLoss', 'trainCe', 'perplexity', 'mse', 'mae', 'rmse', 'psnr', 'recall@1', 'recall@5', 'mrr']

const metrics = computed<Array<{ key: string; label: string; value: string }>>(() => {
  const raw = parseJson(job.value?.metricsJson)
  return Object.entries(raw)
    .filter(([k]) => k !== 'evaluation')
    .map(([k, v]) => ({ key: k, label: tt(`trainingMetric.${camel(k)}`, k), value: formatMetric(v, k) }))
    .sort((a, b) => {
      const ia = METRIC_ORDER.indexOf(a.key); const ib = METRIC_ORDER.indexOf(b.key)
      return (ia === -1 ? 999 : ia) - (ib === -1 ? 999 : ib)
    })
})

/** 验证/测试评估指标（metricsJson.evaluation）。 */
const evaluation = computed<Array<{ split: string; items: Array<{ key: string; label: string; value: string }> }>>(() => {
  const raw = parseJson(job.value?.metricsJson).evaluation
  if (!raw || typeof raw !== 'object') return []
  return Object.entries(raw as Record<string, unknown>)
    .map(([split, data]) => {
      const obj = data && typeof data === 'object' ? data as Record<string, unknown> : {}
      return {
        split,
        items: Object.entries(obj)
          .filter(([, v]) => typeof v === 'number')
          .map(([k, v]) => ({ key: k, label: tt(`trainingMetric.${camel(k)}`, k), value: formatMetric(v, k) }))
      }
    })
    .filter((x) => x.items.length > 0)
})

const elapsedSeconds = computed(() => {
  const j = job.value
  if (!j?.startedAt) return undefined
  const end = j.finishedAt ? new Date(j.finishedAt).getTime() : Date.now()
  return Math.max(0, Math.round((end - new Date(j.startedAt).getTime()) / 1000))
})

const statusText = computed(() => {
  const j = job.value
  if (!j) return ''
  switch (j.status) {
    case 'pending':
      return tt('trainingStatus.pending', '等待中')
    case 'queued':
      return tt('trainingDetail.queueText', '排队中')
    case 'running':
      return `${tt('trainingStatus.running', '运行中')} ${j.progress}%`
    case 'paused':
      return tt('trainingStatus.paused', '已暂停')
    case 'succeeded':
      return `${tt('trainingStatus.succeeded', '已完成')} · 100% ✓`
    case 'failed':
      return tt('trainingStatus.failed', '失败')
    case 'cancelled':
      return tt('trainingStatus.cancelled', '已取消')
    case 'abandoned':
      return tt('trainingStatus.abandoned', '已放弃')
    default:
      return j.status
  }
})

async function load(silent = false): Promise<void> {
  if (!silent) {
    loading.value = true
    failed.value = false
  }
  try {
    const j = await getTrainingJob(id.value)
    job.value = j
    if (!silent) {
      baseModelName.value = await getBaseModel(j.baseModelId).then((m) => m.name).catch(() => '')
      datasetName.value = await getDataset(j.datasetId).then((d) => d.name).catch(() => '')
    }
    await loadRuntime()
    await refreshAux()
    autoRetryDraft.value = j.autoRetry !== false
    heartbeatDraft.value = j.heartbeatSeconds ?? null
  } catch (e) {
    if (!silent) {
      failed.value = true
      toast.error((e as Error).message)
    }
  } finally {
    if (!silent) loading.value = false
    polling.sync()
  }
}

const polling = usePolling(
  async () => {
    await refreshLive()
    if (Date.now() - lastAuxAt > 30000) await refreshAux()
  },
  () => job.value?.status === 'running' || job.value?.status === 'queued' || job.value?.status === 'pending',
  () => (stream.connected.value ? 30000 : (job.value?.status === 'running' ? 3000 : 5000))
)
watch(() => stream.connected.value, (connected, wasConnected) => {
  if (connected && !wasConnected) {
    void refreshLive().then(() => polling.sync())
  }
})

function parseJson(text?: string): Record<string, unknown> {
  if (!text) return {}
  try {
    const v = JSON.parse(text)
    return v && typeof v === 'object' ? (v as Record<string, unknown>) : {}
  } catch {
    return {}
  }
}

/** 下划线/连字符 → 驼峰（用于 i18n key）。 */
function camel(key: string): string {
  return key.replace(/[_-](\w)/g, (_, c: string) => c.toUpperCase())
}

/** 指标格式化：数字保留 4 位小数（整数原样）。 */
function formatMetric(v: unknown, key?: string): string {
  if (typeof v === 'number') {
    if (key && ['learningRate', 'learning_rate', 'lr'].includes(key)) return v.toFixed(7)
    return Number.isInteger(v) ? String(v) : v.toFixed(4)
  }
  return String(v)
}

/* ---------- 配方控制能力（trainers.yaml → capabilities.control） ---------- */
const recipe = computed(() => recipes.value.find((r) => r.id === job.value?.trainerId) || null)
const declaredControl = computed<TrainerControlCapability | null>(
  () => recipe.value?.capabilities?.control ?? null
)
/** 旧任务/接口缺失时按全能力兜底，避免隐藏既有入口。 */
const caps = computed<TrainerControlCapability>(() => declaredControl.value ?? {
  level: 'custom', cancel: true, pause: true, saveCheckpoint: true,
  periodicCheckpoint: true, resume: true, dynamicLr: true
})
const canPause = computed(() => !!caps.value.pause || !!caps.value.resume)
const controlBadges = computed(() => {
  const c = caps.value
  const out: string[] = []
  if (c.pause) out.push(tt('trainingDetail.controlPause', '暂停/恢复'))
  if (c.saveCheckpoint) out.push(tt('trainingDetail.controlSave', '手动保存'))
  if (c.periodicCheckpoint) out.push(tt('trainingDetail.controlPeriodic', '周期检查点'))
  if (c.resume) out.push(tt('trainingDetail.controlResume', '断点续训'))
  if (c.dynamicLr) out.push(tt('trainingDetail.controlDynamicLr', '动态学习率'))
  return out
})
const controlTitle = computed(() => controlBadges.value.length
  ? controlBadges.value.join(' · ')
  : tt('trainingDetail.controlNone', '未接入训练控制'))

async function loadRecipes(): Promise<void> {
  try {
    recipes.value = await getTrainerRecipes()
  } catch {
    recipes.value = []
  }
}

/** 打开暂停方式选择（短停保留资源 / 长停保存并释放）。 */
function openPause(): void {
  if (!canPause.value) return
  pauseChoice.value = caps.value.pause ? 'freeze' : 'checkpoint'
  pauseVisible.value = true
}

const canConfirmPause = computed(() => pauseChoice.value === 'freeze'
  ? !!caps.value.pause
  : !!caps.value.resume)

async function confirmPause(): Promise<void> {
  if (!canConfirmPause.value) return
  pauseVisible.value = false
  await onPause(pauseChoice.value)
}

/** 当前可用生命周期动作（与列表同矩阵）。 */
const isTerminal = computed(() => ['succeeded', 'cancelled', 'abandoned'].includes(job.value?.status || ''))
const actions = computed(() => (job.value ? lifecycleActions(job.value) : []))
/** 已由页头专用按钮承载的动作不再重复展示。 */
const visibleActions = computed(() => actions.value.filter((a) => {
  if (a.key === 'pause') return false
  if (job.value?.status === 'running' && a.key === 'cancel') return false
  if (job.value?.status === 'paused' && a.key === 'resume') return false
  return true
}))
const lifecycleMeta = computed(() => actions.value.find((a) => a.key === lifecycle.value.key))

/** 生命周期动作图标（与按钮语义一致）。 */
const lifecycleIcons: Record<string, Component> = {
  pause: PhPause,
  resume: PhPlay,
  cancel: PhXCircle,
  retry: PhArrowCounterClockwise,
  abandon: PhProhibit,
  revive: PhArrowClockwise
}

function askAction(key: string): void {
  lifecycle.value = { visible: true, key }
}

async function doAction(): Promise<void> {
  const meta = lifecycleMeta.value
  if (!meta) return
  try {
    await runLifecycle(meta.key, id.value)
    toast.success(meta.toast)
    lifecycle.value.visible = false
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 点击指标点：按 step 定位/高亮日志（必要时查询历史日志）。 */
async function onSelectStep(point: { step: number }): Promise<void> {
  const step = point.step
  highlightStep.value = step
  const kw = `step ${step}`
  const inLive = (runtime.value?.logs ?? []).some((l) => (l.message || '').includes(kw))
  if (!inLive) {
    logFilter.value = kw
    await loadHistory(1)
  } else {
    logFilter.value = ''
  }
  await nextTick()
  document.querySelector('.log-line.is-hit')?.scrollIntoView({ block: 'center', behavior: 'smooth' })
}

/** 列表页 Tab → 状态集合（与列表一致）。 */
const TAB_STATUSES: Record<string, TrainingStatus[]> = {
  all: [],
  active: ['pending', 'queued', 'running', 'paused'],
  failed: ['failed'],
  finished: ['succeeded', 'cancelled', 'abandoned']
}
const siblingIds = ref<string[]>([])
const sibPage = ref(1)
const sibSize = ref(20)
const sibTotal = ref(0)
const sibLoading = ref(false)

/** 按进入时的列表范围加载兄弟任务。 */
async function loadSiblings(page?: number): Promise<void> {
  const q = route.query
  const tab = String(q.tab || 'all')
  const size = Number(q.size) || 20
  const statuses = TAB_STATUSES[tab] && TAB_STATUSES[tab].length ? TAB_STATUSES[tab] : undefined
  sibSize.value = size
  sibLoading.value = true
  try {
    const res = await listTrainingJobs({
      page: page ?? (Number(q.page) || 1),
      size,
      keyword: q.keyword ? String(q.keyword) : undefined,
      method: (q.method ? String(q.method) : undefined) as TrainingMethod | undefined,
      statuses
    })
    siblingIds.value = res.items.map((i) => i.id)
    sibPage.value = res.page
    sibTotal.value = res.total
  } catch {
    siblingIds.value = []
    sibTotal.value = 0
  } finally {
    sibLoading.value = false
  }
}

const siblingIndex = computed(() => siblingIds.value.indexOf(id.value))
const hasPrev = computed(() => siblingIndex.value > 0 || sibPage.value > 1)
const hasNext = computed(() =>
  (siblingIndex.value >= 0 && siblingIndex.value < siblingIds.value.length - 1)
  || sibPage.value * sibSize.value < sibTotal.value
)

/** 上一个/下一个（跨页继续）。 */
async function navigate(dir: -1 | 1): Promise<void> {
  const idx = siblingIndex.value
  let target = ''
  if (dir < 0) {
    if (idx > 0) target = siblingIds.value[idx - 1]
    else if (sibPage.value > 1) {
      await loadSiblings(sibPage.value - 1)
      target = siblingIds.value[siblingIds.value.length - 1]
    }
  } else {
    if (idx >= 0 && idx < siblingIds.value.length - 1) target = siblingIds.value[idx + 1]
    else if (sibPage.value * sibSize.value < sibTotal.value) {
      await loadSiblings(sibPage.value + 1)
      target = siblingIds.value[0]
    }
  }
  if (target) {
    void router.push({ path: `/training/${target}`, query: route.query })
  }
}

/** 键盘 [ / ] 翻页（输入控件聚焦时不触发）。 */
function onNavKey(e: KeyboardEvent): void {
  const el = e.target as HTMLElement | null
  if (el && (['INPUT', 'TEXTAREA', 'SELECT'].includes(el.tagName) || el.isContentEditable)) return
  if (e.key === '[') { e.preventDefault(); void navigate(-1) }
  else if (e.key === ']') { e.preventDefault(); void navigate(1) }
  else if (e.key === 'r' || e.key === 'R') { e.preventDefault(); void load(true) }
  else if ((e.key === 's' || e.key === 'S') && job.value?.status === 'running') {
    e.preventDefault()
    void onManualSave()
  }
}

async function loadEvents(page = 1): Promise<void> {
  eventsLoading.value = true
  try {
    const res = await getTrainingStateEvents(id.value, { page, size: eventsSize.value })
    events.value = res.items
    eventsTotal.value = res.total
    eventsPage.value = res.page
  } catch {
    events.value = []
  } finally {
    eventsLoading.value = false
  }
}

/** 切换/查询持久化历史日志。 */
async function loadHistory(page = 1): Promise<void> {
  logsMode.value = true
  try {
    const res = await getTrainingLogs(id.value, { page, size: 200, keyword: logFilter.value || undefined })
    logsHistory.value = res.items
    logsTotal.value = res.total
    logsPage.value = res.page
  } catch {
    logsHistory.value = []
  }
}

function openEdit(): void {
  if (!job.value) return
  void router.push({ name: 'trainingCreate', query: { edit: job.value.id } })
}

/** 终态：只读查看配置。 */
function openView(): void {
  if (!job.value) return
  void router.push({ name: 'trainingCreate', query: { view: job.value.id } })
}

/** 复制为新任务：进入创建向导并预填（不含产物/状态）。 */
function openClone(): void {
  if (!job.value) return
  void router.push({ name: 'trainingCreate', query: { clone: job.value.id } })
}

function eventReasonLabel(reason?: string): string {
  return reason ? tt(`trainingEventReason.${reason}`, reason) : '—'
}

async function onManualSave(): Promise<void> {
  if (!caps.value.saveCheckpoint) {
    toast.info(tt('trainingDetail.saveUnsupported', '该配方不支持手动保存检查点'))
    return
  }
  try {
    await saveTrainingCheckpoint(id.value)
    toast.success(tt('trainingDetail.saveRequested', '已请求保存检查点，将在当前 step 后生成'))
    setTimeout(() => { void load(true) }, 4000)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function viewArtifact(): void {
  if (!artifact.value) return
  void router.push(`/artifacts/${artifact.value.id}`)
}

/** 有效检查点（stale=false）；失效项仅用于审计/清理。 */
const validCheckpoints = computed(() => checkpoints.value.filter((cp) => !cp.stale))
const staleCheckpoints = computed(() => checkpoints.value.filter((cp) => cp.stale))
/** 最近一次有效保存点。 */
const lastCheckpoint = computed(() => validCheckpoints.value[0])
/** 检查点存储告警阈值（前端展示用，后端保留策略仍以 keep 为准）。 */
const CKPT_WARN_TOTAL_BYTES = 5 * 1024 ** 3
const CKPT_WARN_SINGLE_BYTES = 2 * 1024 ** 3
const checkpointTotalBytes = computed(() =>
  validCheckpoints.value.reduce((sum, cp) => sum + (Number(cp.sizeBytes) || 0), 0))
const checkpointStorageWarning = computed(() =>
  validCheckpoints.value.length > 0 && (
    checkpointTotalBytes.value > CKPT_WARN_TOTAL_BYTES
    || (Number(lastCheckpoint.value?.sizeBytes) || 0) > CKPT_WARN_SINGLE_BYTES))
const checkpointStorageWarningText = computed(() => {
  const total = formatBytes(checkpointTotalBytes.value)
  const limit = formatBytes(CKPT_WARN_TOTAL_BYTES)
  return tt('trainingDetail.ckptStorageWarn', '检查点总大小 {size}，已超过建议上限 {limit}，建议降低保留份数', { size: total, limit })
})

/** 检查点训练状态标签。 */
function checkpointStateLabel(cp: TrainingCheckpoint): string {
  return cp.resumeMode === 'full'
    ? tt('trainingDetail.ckptStateFull', '完整状态')
    : tt('trainingDetail.ckptStateWeights', '仅权重')
}

function checkpointStateTitle(cp: TrainingCheckpoint): string {
  const parts = [cp.checkpointKind || '—']
  if (cp.optimizerBytes) {
    parts.push(tt('trainingDetail.ckptOptimizerState', '优化器状态') + ': ' + formatBytes(cp.optimizerBytes))
  }
  if (cp.resumeMode !== 'full') {
    parts.push(tt('trainingDetail.ckptWeightsOnlyHint', '未保存优化器状态，续训 Loss 可能跳变'))
  }
  return parts.join(' · ')
}

/** 从指定检查点创建新任务继续训练（自动填充原配置 + resumeFrom）。 */
/** 暂停：freeze=保留资源；checkpoint=保存并释放。 */
async function onPause(mode: 'freeze' | 'checkpoint'): Promise<void> {
  const j = job.value
  if (!j || resuming.value) return
  if (mode === 'freeze' && !caps.value.pause) {
    toast.info(tt('trainingDetail.pauseUnsupported', '该配方不支持就地暂停'))
    return
  }
  if (mode === 'checkpoint' && !caps.value.resume) {
    toast.info(tt('trainingDetail.resumeUnsupported', '该配方不支持断点续训'))
    return
  }
  resuming.value = true
  try {
    await pauseTrainingJob(String(j.id), mode)
    toast.success(mode === 'freeze'
      ? tt('trainingDetail.pauseKeep', '已暂停（保留资源，超时将自动释放）')
      : tt('trainingDetail.stopRelease', '已请求停止并释放资源'))
    await load(true)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    resuming.value = false
  }
}

/** 打开检查点详情（路径/文件清单/SHA256）。 */
function openCheckpointDetail(cp: TrainingCheckpoint): void {
  ckptDetail.value = cp
}

/** 复制文本到剪贴板（含非安全上下文回退）。 */
async function copyText(text: string): Promise<void> {
  if (await copyToClipboard(text)) {
    toast.success(tt('common.copied', '已复制'))
  } else {
    toast.error(tt('common.copyFailed', '复制失败'))
  }
}

/** 锚点滚动（单页，不触发查库）。 */
function scrollToSection(sectionId: string): void {
  document.getElementById(sectionId)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

/** 原任务续训（仅 paused：解除冻结/重派，同一任务）。 */
async function onResumeOriginal(): Promise<void> {
  const j = job.value
  if (!j || resuming.value) return
  if (!caps.value.pause && !caps.value.resume) {
    toast.info(tt('trainingDetail.resumeUnsupported', '该配方不支持断点续训'))
    return
  }
  resuming.value = true
  try {
    await resumeTrainingJob(String(j.id))
    toast.success(tt('trainingDetail.resumeRequested', '已请求续训原任务'))
    await load(true)
  } finally {
    resuming.value = false
  }
}

/** 清理存储已缺失的检查点记录。 */
async function cleanupStaleCheckpoints(): Promise<void> {
  const j = job.value
  if (!j || cleaningCheckpoints.value) return
  cleaningCheckpoints.value = true
  try {
    const n = await cleanupStaleTrainingCheckpoints(String(j.id))
    toast.success(tt('trainingDetail.ckptCleanupDone', '已清理 {count} 个失效检查点', { count: n }))
    cleanupVisible.value = false
    await load(true)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    cleaningCheckpoints.value = false
  }
}

/** 从产物扫描回填（旧产物兼容）。 */
async function syncCheckpoints(): Promise<void> {
  const j = job.value
  if (!j || syncingCheckpoints.value) return
  syncingCheckpoints.value = true
  try {
    const r = await syncTrainingCheckpoints(String(j.id))
    toast.success(tt('trainingDetail.syncDone', '回填完成：新增 {inserted}，更新 {updated}', { inserted: r.inserted, updated: r.updated }))
    checkpoints.value = await getTrainingCheckpoints(String(j.id)).catch(() => checkpoints.value)
  } finally {
    syncingCheckpoints.value = false
  }
}

/** 检查点续训按钮提示。 */
function checkpointResumeTitle(cp: TrainingCheckpoint): string {
  if (cp.stale) return tt('trainingDetail.stale', '存储已缺失')
  if (!caps.value.resume) return tt('trainingDetail.resumeUnsupported', '该配方不支持断点续训')
  return tt('trainingDetail.resumeFromStep', '从 step {step} 恢复', { step: cp.step })
}

async function resumeFromCheckpoint(cp: TrainingCheckpoint): Promise<void> {
  const j = job.value
  if (!j || resuming.value) return
  if (!caps.value.resume) {
    toast.info(tt('trainingDetail.resumeUnsupported', '该配方不支持断点续训'))
    return
  }
  if (cp.stale) {
    toast.error(tt('trainingDetail.stale', '存储已缺失'))
    return
  }
  resuming.value = true
  try {
    const created = await resumeTrainingFromCheckpoint(String(j.id), cp.step)
    toast.success(tt('trainingDetail.resumeCreated', '已创建续跑任务'))
    void router.push(`/training/${created.id}`)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    resuming.value = false
  }
}

/** 运行模式 → 展示文案。 */
function modeLabel(mode: string): string {
  const map: Record<string, string> = {
    'rocm-gpu': tt('training.modeGpu', 'GPU'),
    'cuda-gpu': tt('training.modeGpu', 'GPU'),
    cpu: 'CPU',
    'dry-run': 'Dry-run'
  }
  return map[mode] ?? mode
}

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onNavKey)
  if (runtimeFlushTimer) clearTimeout(runtimeFlushTimer)
})

onMounted(() => {
  void load()
  void loadSiblings()
  void loadRecipes()
  window.addEventListener('keydown', onNavKey)
})

watch(id, () => {
  void load()
  void loadSiblings()
})
useAssistantContext('training-detail', () => {
  const step = runtime.value?.step ?? 0
  const totalSteps = runtime.value?.totalSteps ?? 0
  const loss = runtime.value?.points?.length
    ? runtime.value.points[runtime.value.points.length - 1].loss
    : undefined
  return pageFacts(id.value ? `/training/${id.value}` : '/training', '训练详情', 'training', 'detail', [
    { key: 'status', value: job.value?.status ?? null, label: '状态' },
    { key: 'current_step', value: step, label: '当前步' },
    { key: 'total_steps', value: totalSteps, label: '总步数' },
    { key: 'loss', value: loss ?? null, label: 'Loss' }
  ], { status: job.value?.status, step, totalSteps, loss })
})
</script>

<template>
  <div>
    <ErrorState v-if="failed && !loading" @retry="() => load()" />

    <template v-else>
      <PageHeader
        :title="job?.name || '...'"
        :breadcrumb="[
          { label: tt('nav.training', '训练任务'), to: '/training' },
          { label: job?.name || '' }
        ]"
      >
        <template #actions>
          <StatusTag v-if="job" :status="job.status" type="training" />
          <span v-if="declaredControl" class="control-badge" :title="controlTitle">{{ declaredControl.level }}</span>
          <button v-if="job && job.status === 'running' && caps.saveCheckpoint" class="btn" type="button" @click="onManualSave">
            <PhFloppyDisk :size="15" />{{ tt('trainingDetail.saveCheckpoint', '手动保存检查点') }}
          </button>
          <button v-if="job && job.status === 'running' && canPause" class="btn" type="button"
            :disabled="resuming" :title="controlTitle" @click="openPause">
            <PhPause :size="15" />{{ tt('trainingDetail.pauseAction', '暂停') }}
          </button>
          <button v-if="job && job.status === 'running' && caps.cancel" class="btn btn--danger" type="button"
            :disabled="resuming" @click="askAction('cancel')">
            <PhStopCircle :size="15" />{{ tt('trainingDetail.stopRelease', '停止并释放资源') }}
          </button>
          <button v-if="job && job.status === 'paused' && canPause" class="btn btn--primary" type="button"
            :disabled="resuming" @click="onResumeOriginal">
            <PhPlay :size="15" weight="fill" />{{ tt('trainingDetail.resumeOriginal', '续训（原任务）') }}
          </button>
          <button
            v-for="a in visibleActions"
            :key="a.key"
            class="btn"
            :class="a.danger ? 'btn--danger' : 'btn--primary'"
            type="button"
            @click="askAction(a.key)"
          >
            <component :is="lifecycleIcons[a.key]" v-if="lifecycleIcons[a.key]" :size="15" />
            {{ a.label }}
          </button>
          <button v-if="job" class="btn" type="button" @click="isTerminal ? openView() : openEdit()">
            <component :is="isTerminal ? PhEye : PhPencil" :size="15" />
            {{ isTerminal ? tt('training.viewConfig', '查看配置') : tt('common.edit', '编辑') }}
          </button>
          <button v-if="job" class="btn" type="button" @click="openClone">
            <PhCopy :size="15" />
            {{ tt('training.clone', '复制为新任务') }}
          </button>
          <button
            class="btn btn--icon"
            type="button"
            :disabled="!hasPrev"
            :title="tt('trainingDetail.prevTask', '上一个任务（[）')"
            aria-label="prev"
            @click="navigate(-1)"
          >
            <PhCaretLeft :size="15" />
          </button>
          <button
            class="btn btn--icon"
            type="button"
            :disabled="!hasNext"
            :title="tt('trainingDetail.nextTask', '下一个任务（]）')"
            aria-label="next"
            @click="navigate(1)"
          >
            <PhCaretRight :size="15" />
          </button>
          <button class="btn" type="button" @click="goBack()">
            <PhArrowLeft :size="15" />
            {{ tt('trainingDetail.backPrevious', '返回上一页') }}
          </button>
        </template>
      </PageHeader>

      <div v-if="job" class="sticky-bar">
        <div class="sticky-bar__summary">
          <StatusTag :status="job.status" type="training" />
          <ProgressBar v-if="job.status === 'running'" :value="effectiveProgress" status="running" />
          <span class="muted">{{ effectiveProgress }}%</span>
          <span v-if="runtime?.step != null" class="muted">step {{ runtime.step }}</span>
        </div>
        <nav class="anchor-nav">
          <button type="button" @click="scrollToSection('training-progress')"><PhGauge :size="14" />{{ tt('trainingDetail.navOverview', '概览') }}</button>
          <button type="button" @click="scrollToSection('training-metrics')"><PhChartLine :size="14" />{{ tt('trainingDetail.metrics', '训练指标') }}</button>
          <button type="button" @click="scrollToSection('training-checkpoints')"><PhBookmarkSimple :size="14" />{{ tt('trainingDetail.checkpoints', '训练检查点') }}</button>
          <button type="button" @click="scrollToSection('training-artifact')"><PhPackage :size="14" />{{ tt('trainingDetail.artifact', '训练产物') }}</button>
          <button type="button" @click="scrollToSection('training-events')"><PhPulse :size="14" />{{ tt('trainingDetail.events', '状态事件') }}</button>
          <button type="button" @click="scrollToSection('training-logs')"><PhTerminalWindow :size="14" />{{ tt('trainingDetail.logs', '详细日志') }}</button>
        </nav>
      </div>

      <div v-if="loading" class="panel-grid">
        <div class="panel panel--full skeleton" style="height: 120px" />
        <div class="panel skeleton" style="height: 160px" />
        <div class="panel skeleton" style="height: 160px" />
      </div>
      <div v-else class="panel-grid">
        <!-- 进度卡（状态 + 进度 + 时间） -->
        <section id="training-progress" class="panel panel--full">
          <h3 class="panel__title">{{ tt('trainingDetail.progressCard', '进度卡') }}</h3>
          <template v-if="job">
            <div class="status-card__line">
              <StatusTag :status="job.status" type="training" />
              <span class="status-card__text">{{ statusText }}</span>
            </div>
            <ProgressBar v-if="job.status === 'running'" :value="effectiveProgress" status="running" />
            <div v-if="job.status === 'running'" class="status-card__phase">
              <span v-if="phaseLabel" class="status-card__phase-name">
                {{ phaseLabel }}
                <InfoHint :text="phaseHint(runtime?.phase)" />
              </span>
              <span class="muted">{{ effectiveProgress }}%</span>
              <span v-if="runtime?.step != null && runtime?.totalSteps" class="muted">
                step {{ runtime.step }}/{{ runtime.totalSteps }}
              </span>
              <span v-if="runtime?.metrics?.etaSeconds" class="muted">
                {{ tt('trainingDetail.eta', '预计剩余') }} {{ etaText }}
              </span>
            </div>
            <p v-if="job.errorMessage" class="status-card__error">{{ readableRuntimeError(job.errorMessage) }}</p>
            <div class="status-card__meta">
              <span>{{ tt('training.createdAt', '创建时间') }}: {{ formatDate(job.createdAt) }}</span>
              <span v-if="job.finishedAt">{{ tt('trainingDetail.finishedAt', '完成时间') }}: {{ formatDate(job.finishedAt) }}</span>
              <span v-if="elapsedSeconds != null">{{ tt('training.duration', '用时') }}: {{ elapsedSeconds }}s</span>
            </div>
          </template>
        </section>

        <!-- 任务信息 -->
        <section v-if="job" class="panel">
          <h3 class="panel__title">{{ tt('trainingDetail.taskInfo', '任务信息') }}</h3>
          <dl class="kv">
            <div><dt>{{ tt('training.method', '训练方法') }}</dt><dd>{{ job ? tt(`trainingMethod.${job.method}`, job.method) : '-' }}</dd></div>
            <div><dt>{{ tt('training.baseModel', '基座模型') }}</dt>
              <dd><router-link v-if="job?.baseModelId" class="link" :to="`/base-models/${job.baseModelId}`">{{ baseModelName || job.baseModelId }}</router-link><span v-else>—</span></dd>
            </div>
            <div><dt>{{ tt('training.dataset', '数据集') }}</dt>
              <dd><router-link v-if="job?.datasetId" class="link" :to="`/datasets/${job.datasetId}`">{{ datasetName || job.datasetId }}</router-link><span v-else>—</span></dd>
            </div>
            <div><dt>{{ tt('trainingDetail.metaTrainer', '配方') }}</dt>
              <dd><router-link v-if="job?.trainerId" class="link" :to="`/training/trainers/${job.trainerId}`">{{ job.trainerId }}</router-link><span v-else>—</span></dd>
            </div>
            <div><dt>{{ tt('training.learningRate', '学习率') }}</dt><dd>{{ params.lr ?? params.learning_rate ?? '—' }}</dd></div>
            <div><dt>{{ tt('training.batchSize', '批次大小') }}</dt><dd>{{ params.batch_size ?? params.batchSize ?? '—' }}</dd></div>
            <div><dt>{{ tt('training.epochs', '训练轮数') }}</dt><dd>{{ params.epochs ?? '—' }}</dd></div>
            <div><dt>{{ tt('training.maxSeqLen', '最大序列长度') }}</dt><dd>{{ params.max_seq_len ?? params.maxSeqLength ?? '—' }}</dd></div>
            <div><dt>{{ tt('training.gradientAccumulation', '梯度累积') }}</dt><dd>{{ params.gradient_accumulation ?? params.gradientAccumulation ?? '—' }}</dd></div>
            <div><dt>{{ tt('training.mode', '运行模式') }}</dt><dd>{{ job?.mode ? modeLabel(job.mode) : '—' }}</dd></div>
            <div><dt>{{ tt('training.precision', '精度') }}</dt><dd>{{ job?.precision || '—' }}</dd></div>
            <div class="kv__row--full"><dt>{{ tt('trainingDetail.metaCheckpoint', '检查点') }}</dt>
              <dd class="wrap">
                <button v-if="job?.checkpointPath" class="link link--icon" type="button" @click="scrollToCheckpoints">
                  <PhBookmarkSimple :size="14" />{{ job.checkpointPath }}
                </button>
                <span v-else>—</span>
              </dd>
            </div>
            <div v-if="declaredControl" class="kv__row--full">
              <dt>{{ tt('trainingDetail.controlCapability', '控制能力') }}</dt>
              <dd class="control-chips">
                <span v-for="b in controlBadges" :key="b" class="control-chip">{{ b }}</span>
                <span v-if="!controlBadges.length" class="muted">{{ tt('trainingDetail.controlNone', '未接入训练控制') }}</span>
                <span v-if="declaredControl.notes" class="muted control-note">{{ declaredControl.notes }}</span>
              </dd>
            </div>
          </dl>
        </section>

        <!-- 运行设置（kv 表格风格：每行两属性；语义/重要度排序） -->
        <section v-if="job" class="panel">
          <h3 class="panel__title">{{ tt('trainingDetail.settings', '运行设置') }}</h3>
          <dl class="kv">
            <div><dt>{{ tt('trainingDetail.metaNodes', '节点') }}</dt>
              <dd><router-link v-if="job.targetNodeId" class="link" :to="`/nodes/${job.targetNodeId}`">{{ nodeLabel || job.targetNodeId }}</router-link><span v-else>—</span></dd>
            </div>
            <div><dt>{{ tt('trainingDetail.metaImage', '运行时镜像') }}</dt>
              <dd class="wrap">
                <router-link v-if="imageArtifactId" class="link" :to="`/images/artifacts/${imageArtifactId}`">{{ job.runtimeImage || job.imageOverride }}</router-link>
                <router-link v-else-if="job.runtimeImage || job.imageOverride" class="link" :to="{ path: '/images', query: { tab: 'artifacts', lk: job.runtimeImage || job.imageOverride } }">{{ job.runtimeImage || job.imageOverride }}</router-link>
                <span v-else>—</span>
              </dd>
            </div>
            <div><dt>{{ tt('training.backend', '运行后端') }}</dt><dd>{{ (job as any).backend || '—' }}</dd></div>
            <div><dt>{{ tt('training.gpuCount', 'GPU 卡数') }}</dt><dd>{{ job.gpuCount ?? '—' }}</dd></div>
            <div><dt>{{ tt('trainingDetail.metaContainerized', '容器化') }}</dt><dd>{{ job.containerized ? tt('training.yes', '是') : tt('training.no', '否') }}</dd></div>
            <div><dt>{{ tt('trainingDetail.metaEngineJobId', '引擎作业 ID') }}</dt>
              <dd class="wrap"><router-link v-if="job.engineJobId" class="link" :to="`/engines/jobs/${encodeURIComponent(job.engineJobId)}`">{{ job.engineJobId }}</router-link><span v-else>—</span></dd>
            </div>
            <div><dt>{{ tt('trainingDetail.autoRetryLabel', '自动重试') }}</dt><dd>{{ job.autoRetry === false ? tt('training.no', '否') : tt('training.yes', '是') }}</dd></div>
            <div><dt>{{ tt('trainingDetail.metaAttempt', '尝试') }}</dt><dd>{{ job.retryCount ?? 0 }}/{{ job.maxRetries ?? 3 }}</dd></div>
            <div><dt>{{ tt('trainingDetail.heartbeatLabel', '静默超时') }}</dt><dd>{{ job.heartbeatSeconds ? job.heartbeatSeconds + 's' : tt('trainingDetail.heartbeatPlaceholder', '按相位策略') }}</dd></div>
          </dl>
        </section>

        <!-- 训练指标 -->
        <section class="panel panel--full">
          <h3 class="panel__title">
            {{ tt('trainingDetail.metrics', '训练指标') }}
            <span v-if="chartSourcePoints.length" class="panel__meta">
              {{ tt('trainingDetail.metricStep', '步数') }}
              <strong>{{ latestStep == null ? '—' : latestStep.toFixed(0) }}</strong>
              <span class="panel__meta-sep" aria-hidden="true">·</span>
              {{ tt('trainingDetail.metricEpoch', '轮次') }}
              <strong>{{ latestEpoch == null ? '—' : latestEpoch.toFixed(0) }}</strong>
            </span>
          </h3>
          <div v-if="chartSourcePoints.length" class="metric-cards">
            <div v-for="card in metricCards" :key="card.key" class="metric-card">
              <span class="metric-card__label">{{ card.label }}</span>
              <span class="metric-card__value">
                {{ card.value }}
                <span v-if="card.trend" class="metric-card__trend" :class="`is-${card.trend}`">
                  {{ card.trend === 'up' ? '↑' : card.trend === 'down' ? '↓' : '→' }}
                </span>
              </span>
              <span class="metric-card__hint">{{ metricHint(card.key) }}</span>
            </div>
          </div>
          <div v-if="evaluation.length" class="eval-splits">
            <div v-for="ev in evaluation" :key="ev.split" class="eval-split">
              <h4>{{ tt(`trainingDetail.eval.${ev.split}`, ev.split) }}</h4>
              <dl>
                <div v-for="item in ev.items" :key="item.key">
                  <dt>{{ item.label }}</dt><dd>{{ item.value }}</dd>
                </div>
              </dl>
            </div>
          </div>
          <ul v-if="metrics.length" class="metrics">
            <li v-for="m in metrics" :key="m.key">
              <span class="metrics__key">{{ m.label }}</span>
              <span class="metrics__value">{{ m.value }}</span>
            </li>
          </ul>
          <EmptyState v-else :title="tt('trainingDetail.noMetrics', '暂无训练指标')" :description="tt('trainingDetail.noMetricsDesc', '任务开始后将实时采集指标')">
            <template #actions>
              <button class="link link--icon" type="button" @click="loadHistory(1)"><PhClockCounterClockwise :size="14" />{{ tt('trainingDetail.viewHistoryLogs', '查看历史日志') }}</button>
            </template>
          </EmptyState>
          <div v-if="metrics.length" class="panel__actions">
            <button class="link link--icon" type="button" @click="openMetrics">
              <PhChartLine :size="14" />{{ tt('trainingDetail.fullMetrics', '查看完整指标') }}
            </button>
          </div>
        </section>

        <!-- 训练检查点 -->
        <section id="training-checkpoints" class="panel">
          <h3 class="panel__title">
            {{ tt('trainingDetail.checkpoints', '训练检查点') }}
            <button class="btn btn--sm" type="button" :disabled="syncingCheckpoints" @click="syncCheckpoints">
              <PhArrowsClockwise :size="14" />{{ syncingCheckpoints ? tt('trainingDetail.syncing', '同步中…') : tt('trainingDetail.scanCheckpoints', '从产物扫描回填') }}
            </button>
            <button class="btn btn--sm" type="button"
              :disabled="cleaningCheckpoints || staleCheckpoints.length === 0"
              @click="cleanupVisible = true">
              <PhTrash :size="14" />{{ tt('trainingDetail.ckptCleanup', '清理失效') }} ({{ staleCheckpoints.length }})
            </button>
          </h3>
          <p v-if="lastCheckpoint" class="muted">
            {{ tt('trainingDetail.lastCheckpoint', '上次保存点') }}：step {{ lastCheckpoint.step }}，
            {{ lastCheckpoint.lastModified ? formatDate(lastCheckpoint.lastModified) : '—' }}
          </p>
          <p v-if="validCheckpoints.length" class="ckpt-summary">
            {{ tt('trainingDetail.ckptStorageSummary', '保留 {count} 个 · 合计 {size}', { count: validCheckpoints.length, size: formatBytes(checkpointTotalBytes) }) }}
          </p>
          <p v-if="checkpointStorageWarning" class="ckpt-warning">
            <PhWarning :size="14" />{{ checkpointStorageWarningText }}
          </p>
          <p v-if="declaredControl && !caps.resume" class="ckpt-warning">
            <PhWarning :size="14" />{{ tt('trainingDetail.resumeUnsupported', '该配方不支持断点续训') }}
          </p>
          <ul v-if="validCheckpoints.length" class="ckpt-list">
            <li v-for="cp in validCheckpoints" :key="cp.step" class="ckpt-item">
              <span class="ckpt-item__step">step {{ cp.step }}</span>
              <span v-if="cp.epoch != null" class="muted">{{ tt('trainingDetail.epochLabel', 'Epoch') }} {{ cp.epoch }}</span>
              <span v-if="cp.source" class="muted">{{ tt('trainingDetail.source', '来源') }}: {{ cp.source }}</span>
              <span v-if="cp.stale" class="badge badge--danger">{{ tt('trainingDetail.stale', '存储已缺失') }}</span>
              <span class="muted">{{ formatBytes(cp.sizeBytes) }} · {{ cp.fileCount }} {{ tt('trainingDetail.filesUnit', '个文件') }}</span>
              <span v-if="cp.lastModified" class="muted">{{ formatDate(cp.lastModified) }}</span>
              <span class="ckpt-state" :class="cp.resumeMode === 'full' ? 'is-full' : 'is-weights'"
                :title="checkpointStateTitle(cp)">
                {{ checkpointStateLabel(cp) }}
              </span>
              <button class="link link--icon" type="button" @click="openCheckpointDetail(cp)">
                <PhFolderOpen :size="14" />{{ tt('trainingDetail.viewCheckpointFiles', '查看文件') }}
              </button>
              <button class="link link--icon" type="button"
                :disabled="resuming || !caps.resume || cp.stale"
                :title="checkpointResumeTitle(cp)"
                @click="resumeFromCheckpoint(cp)">
                <PhPlusCircle :size="14" />{{ tt('trainingDetail.resumeNewTask', '新任务续训') }}
              </button>
            </li>
          </ul>
          <EmptyState v-else :title="tt('trainingDetail.noCheckpoints', '暂无有效检查点')" :description="tt('trainingDetail.noCheckpointsDesc', '训练按配置间隔自动保存，或由运行时手动保存')" />
          <div v-if="staleCheckpoints.length" class="ckpt-stale">
            <button class="link" type="button" @click="showStaleCheckpoints = !showStaleCheckpoints">
              {{ tt('trainingDetail.ckptStaleSummary', '已失效 {count} 个（存储已缺失，不可恢复）', { count: staleCheckpoints.length }) }}
            </button>
            <ul v-if="showStaleCheckpoints" class="ckpt-list">
              <li v-for="cp in staleCheckpoints" :key="`stale-${cp.step}`" class="ckpt-item">
                <span class="ckpt-item__step">step {{ cp.step }}</span>
                <span v-if="cp.epoch != null" class="muted">{{ tt('trainingDetail.epochLabel', 'Epoch') }} {{ cp.epoch }}</span>
                <span class="badge badge--danger">{{ tt('trainingDetail.stale', '存储已缺失') }}</span>
                <span v-if="cp.lastModified" class="muted">{{ formatDate(cp.lastModified) }}</span>
              </li>
            </ul>
          </div>
        </section>

        <!-- 训练产物 -->
        <section class="panel">
          <h3 class="panel__title">{{ tt('trainingDetail.artifact', '训练产物') }}</h3>
          <div v-if="!artifact" class="muted">
            {{ validCheckpoints.length
              ? tt('trainingDetail.artifactPendingCheckpoints', '暂无最终产物；已有 {count} 个检查点（最新 step {step}）', { count: validCheckpoints.length, step: validCheckpoints[0]?.step })
              : tt('trainingDetail.artifactPending', '尚未生成训练产物') }}
            <button v-if="validCheckpoints.length" class="link link--icon" type="button" @click="scrollToCheckpoints">
              <PhBookmarkSimple :size="14" />{{ tt('trainingDetail.viewCheckpoints', '查看检查点') }}
            </button>
            <div v-if="validCheckpoints.length" class="artifact__files">
              <span class="muted">{{ tt('trainingDetail.checkpointFiles', '检查点文件') }}（{{ tt('trainingDetail.checkpointIntermediate', '中间产物，不可晋级') }}）</span>
              <ul>
                <li v-for="f in (validCheckpoints[0]?.files || [])" :key="f" class="ckpt-file"
                  @click="ckptFileDetail = { name: f, uri: validCheckpoints[0]?.path || '', sha256: validCheckpoints[0]?.sha256 }">
                  <code>{{ f }}</code>
                </li>
              </ul>
              <code class="muted">{{ validCheckpoints[0]?.path }}</code>
            </div>
          </div>
          <div v-else class="artifact">
            <div class="artifact__row"><span>{{ tt('trainingDetail.artifactName', '制品名称') }}:</span><router-link class="link" :to="`/artifacts/${artifact.id}`"><strong>{{ artifact.name }}</strong></router-link></div>
            <div class="artifact__row"><span>{{ tt('common.status', '状态') }}:</span><StatusTag :status="artifact.status" type="base-model" /></div>
            <div class="artifact__row"><span>{{ tt('baseModel.weightFormat', '格式') }}:</span><span>{{ artifact.format || '—' }}</span></div>
            <div class="artifact__row"><span>{{ tt('baseModel.size', '大小') }}:</span><span>{{ formatBytes(artifact.sizeBytes) }}</span></div>
            <div class="artifact__files">
              <div class="artifact-files__bar">
                <span class="muted">{{ tt('trainingDetail.artifactFiles', '产物文件') }}</span>
                <span class="muted">{{ artifactEntries.length }} {{ tt('common.items', '项') }}</span>
              </div>
              <nav class="artifact-path">
                <template v-for="(c, i) in artifactCrumbs" :key="c.path">
                  <span v-if="i > 0" class="artifact-path__sep">/</span>
                  <button class="link" type="button" :disabled="c.path === artifactPrefix" @click="openArtifactDir(c.path)">
                    {{ c.label }}
                  </button>
                </template>
              </nav>
              <table v-if="artifactEntries.length" class="artifact-table">
                <thead>
                  <tr>
                    <th>{{ tt('artifactDetail.fileName', '名称') }}</th>
                    <th>{{ tt('artifactDetail.modifiedAt', '修改时间') }}</th>
                    <th>{{ tt('artifactDetail.fileSize', '大小') }}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="e in artifactEntries" :key="e.path">
                    <td class="artifact-table__name">
                      <button class="artifact-entry" type="button" :title="e.path"
                        @click="e.dir ? openArtifactDir(e.path) : openArtifactFile(e)">
                        <PhFolder v-if="e.dir" :size="16" weight="fill" class="artifact-entry__icon" />
                        <PhFile v-else :size="15" class="artifact-entry__icon" />
                        <span class="artifact-entry__name">{{ e.name }}</span>
                      </button>
                      <InfoHint v-if="!e.dir" :text="fileHint(e.name)" />
                    </td>
                    <td class="artifact-table__meta">
                      {{ artifactEntryTime(e) ? formatDate(artifactEntryTime(e), { withSeconds: true }) : '—' }}
                    </td>
                    <td class="artifact-table__meta">
                      <template v-if="e.dir">{{ e.count }} {{ tt('trainingDetail.filesUnit', '个文件') }}</template>
                      <template v-else>{{ formatBytes(e.size) }}</template>
                    </td>
                  </tr>
                </tbody>
              </table>
              <p v-else class="muted">{{ tt('artifactDetail.noFiles', '暂无文件') }}</p>
            </div>
            <div class="panel__actions">
              <button class="link link--icon" type="button" @click="viewArtifact">
                <PhArrowSquareOut :size="14" />{{ tt('trainingDetail.viewArtifact', '查看制品详情') }}
              </button>
            </div>
          </div>
        </section>

        <!-- 状态事件时间线 -->
        <section v-if="job" id="training-events" class="panel panel--full">
          <h3 class="panel__title">{{ tt('trainingDetail.events', '状态事件') }}</h3>
          <p v-if="isTerminal && job?.errorMessage" class="event-reason">
            {{ tt('trainingDetail.terminationReason', '终止原因') }}: {{ readableRuntimeError(job.errorMessage) }}
          </p>
          <ul v-if="events.length" class="event-list">
            <li v-for="e in events" :key="e.id" class="event-item">
              <span class="event-item__time">{{ formatDate(e.createdAt) }}</span>
              <span class="event-item__transition">{{ e.fromState || '—' }} → {{ e.toState }}</span>
              <span class="event-item__reason">{{ eventReasonLabel(e.reason) }}</span>
              <span class="muted">{{ e.actor || 'system' }}<template v-if="e.attempt"> · #{{ e.attempt }}</template></span>
            </li>
          </ul>
          <PaginationBar
            v-if="eventsTotal > events.length"
            :total="eventsTotal"
            :page="eventsPage"
            :size="eventsSize"
            @update:page="(p) => loadEvents(p)"
          />
          <EmptyState
            v-else-if="!events.length"
            :title="tt('trainingDetail.eventsEmpty', '暂无事件')"
            :description="tt('trainingDetail.eventsEmptyDesc', '状态变化后将显示')"
          />
        </section>

        <!-- 详细日志 -->
        <section id="training-logs" class="panel panel--full">
          <h3 class="panel__title">{{ tt('trainingDetail.logs', '详细日志') }}</h3>
          <div class="log-toolbar">
            <div class="log-tabs" role="tablist">
              <button
                class="log-tab"
                :class="{ 'is-active': !logsMode }"
                type="button"
                role="tab"
                :aria-selected="!logsMode"
                @click="logsMode = false"
              >
                <PhBroadcast :size="14" />
                {{ tt('trainingDetail.logLive', '实时日志') }}
              </button>
              <button
                class="log-tab"
                :class="{ 'is-active': logsMode }"
                type="button"
                role="tab"
                :aria-selected="logsMode"
                @click="loadHistory(1)"
              >
                <PhClockCounterClockwise :size="14" />
                {{ tt('trainingDetail.logHistory', '历史日志') }}
              </button>
            </div>
            <input
              v-model="logFilter"
              class="log-toolbar__search"
              :placeholder="tt('trainingDetail.logSearch', '搜索日志…')"
            />
            <button v-if="!logsMode" class="link link--icon" type="button" @click="logPaused = !logPaused">
              <component :is="logPaused ? PhPlay : PhPause" :size="14" />
              {{ logPaused ? tt('trainingDetail.logResume', '继续滚动') : tt('trainingDetail.logPause', '暂停滚动') }}
            </button>
            <button v-else class="link link--icon" type="button" @click="loadHistory(1)">
              <PhMagnifyingGlass :size="14" />{{ tt('common.search', '搜索') }}
            </button>
          </div>
          <p class="log-source muted">
            <template v-if="logsMode">
              {{ tt('trainingDetail.logHistoryHint', '历史日志（已持久化，可翻页/搜索）') }}
              <span v-if="logsTotal">· {{ logsTotal }}</span>
            </template>
            <template v-else>
              {{ tt('trainingDetail.logLiveHint', '实时日志（运行时推送，滚动）') }}
              <span v-if="runtime?.logs?.length">· {{ runtime.logs.length }}</span>
            </template>
          </p>
          <div v-if="firstWarn && !warnDismissed" class="warn-bubble">
            <span>{{ warnExplanation(firstWarn.message || '') }}</span>
            <button class="link link--icon" type="button" @click="warnDismissed = true"><PhX :size="14" />{{ tt('common.close', '关闭') }}</button>
          </div>
          <div v-if="filteredLogs.length" ref="logBox" class="log-window" :class="{ 'is-paused': logPaused }">
            <p v-for="(l, i) in filteredLogs" :key="i" class="log-line" :class="[`is-${(l.level || 'INFO').toLowerCase()}`, { 'is-hit': highlightStep != null && (l.message || '').includes(`step ${highlightStep}`) }]">
              <span class="log-line__time">{{ l.time ? new Date(l.time).toLocaleTimeString() : '' }}</span>
              <span class="log-line__level">{{ l.level }}</span>
              <span class="log-line__msg">{{ l.message }}</span>
            </p>
          </div>
          <PaginationBar
            v-if="logsMode && logsTotal > logsHistory.length"
            :total="logsTotal"
            :page="logsPage"
            :size="200"
            @update:page="(p) => loadHistory(p)"
          />
        </section>
      </div>

    <TrainingChart v-model:visible="metricsVisible" :points="chartSourcePoints" :live="job?.status === 'running'" :export-name="job?.name" @select-point="onSelectStep" />

    <ConfirmDialog
      v-model:visible="lifecycle.visible"
      :title="lifecycleMeta?.title || ''"
      :message="lifecycleMeta?.message || ''"
      :danger="lifecycleMeta?.danger"
      @confirm="doAction"
    />

    <ConfirmDialog
      v-model:visible="cleanupVisible"
      :title="tt('trainingDetail.ckptCleanupTitle', '清理失效检查点')"
      :message="tt('trainingDetail.ckptCleanupConfirm', '将删除 {count} 个存储已缺失的检查点记录，不可用于恢复。确定继续？', { count: staleCheckpoints.length })"
      danger
      @confirm="cleanupStaleCheckpoints"
    />

    <Modal
      :visible="pauseVisible"
      :title="tt('trainingDetail.pauseDialogTitle', '暂停训练')"
      @close="pauseVisible = false"
    >
      <div class="pause-options">
        <label class="pause-option" :class="{ 'is-disabled': !caps.pause }">
          <input v-model="pauseChoice" type="radio" value="freeze" :disabled="!caps.pause" />
          <span>
            <strong>{{ tt('trainingDetail.pauseModeFreeze', '保留资源（短停）') }}</strong>
            <small>{{ tt('trainingDetail.pauseModeFreezeHint', '进程与显存保持，恢复更快；超时后自动保存并释放') }}</small>
          </span>
        </label>
        <label class="pause-option" :class="{ 'is-disabled': !caps.resume }">
          <input v-model="pauseChoice" type="radio" value="checkpoint" :disabled="!caps.resume" />
          <span>
            <strong>{{ tt('trainingDetail.pauseModeCheckpoint', '保存检查点并释放资源') }}</strong>
            <small>{{ tt('trainingDetail.pauseModeCheckpointHint', '释放 GPU；稍后可从最近检查点续训') }}</small>
          </span>
        </label>
      </div>
      <template #footer>
        <button class="btn" type="button" @click="pauseVisible = false">{{ tt('common.cancel', '取消') }}</button>
        <button class="btn btn--primary" type="button" :disabled="!canConfirmPause" @click="confirmPause">
          {{ tt('trainingDetail.pauseConfirm', '确认暂停') }}
        </button>
      </template>
    </Modal>

    <Modal
      :visible="!!ckptDetail"
      size="lg"
      :title="`${tt('trainingDetail.checkpointDetail', '检查点详情')} · step ${ckptDetail?.step ?? ''}`"
      @close="ckptDetail = null"
    >
      <template v-if="ckptDetail">
        <dl class="kv">
          <div v-if="ckptDetail.epoch != null"><dt>{{ tt('trainingDetail.epochLabel', 'Epoch') }}</dt><dd>{{ ckptDetail.epoch }}</dd></div>
          <div v-if="ckptDetail.source"><dt>{{ tt('trainingDetail.source', '来源') }}</dt><dd>{{ ckptDetail.source }}</dd></div>
          <div><dt>URI</dt><dd class="wrap"><code>{{ ckptDetail.path }}</code></dd></div>
          <div><dt>{{ tt('baseModel.size', '大小') }}</dt><dd>{{ formatBytes(ckptDetail.sizeBytes) }} · {{ ckptDetail.fileCount }} {{ tt('trainingDetail.filesUnit', '个文件') }}</dd></div>
          <div v-if="ckptDetail.lastModified"><dt>{{ tt('trainingDetail.lastCheckpoint', '上次保存点') }}</dt><dd>{{ formatDate(ckptDetail.lastModified) }}</dd></div>
          <div v-if="ckptDetail.sha256"><dt>SHA256</dt><dd class="wrap"><code>{{ ckptDetail.sha256 }}</code></dd></div>
          <div><dt>{{ tt('trainingDetail.ckptStateLabel', '训练状态') }}</dt><dd>{{ checkpointStateLabel(ckptDetail) }} · {{ ckptDetail.checkpointKind || '—' }}</dd></div>
          <div><dt>{{ tt('trainingDetail.ckptOptimizerState', '优化器状态') }}</dt><dd>{{ ckptDetail.optimizerBytes ? formatBytes(ckptDetail.optimizerBytes) : '—' }}</dd></div>
          <div><dt>{{ tt('trainingDetail.ckptStateScheduler', '调度器') }}</dt><dd>{{ ckptDetail.hasScheduler ? tt('training.yes', '是') : tt('training.no', '否') }}</dd></div>
          <div><dt>{{ tt('trainingDetail.ckptStateScaler', 'AMP Scaler') }}</dt><dd>{{ ckptDetail.hasScaler ? tt('training.yes', '是') : tt('training.no', '否') }}</dd></div>
        </dl>
        <div class="ckpt-files">
          <span class="muted">{{ tt('trainingDetail.checkpointFiles', '检查点文件') }}</span>
          <ul v-if="ckptDetail.files?.length">
            <li v-for="f in ckptDetail.files" :key="f" class="ckpt-file"
              @click="ckptFileDetail = { name: f, uri: ckptDetail.path, sha256: ckptDetail.sha256 }">
              <code>{{ f }}</code>
            </li>
          </ul>
          <p v-else class="muted">{{ tt('trainingDetail.checkpointNoFiles', '该检查点未上报文件清单') }}</p>
        </div>
      </template>
      <template #footer>
        <button class="btn" type="button" @click="ckptDetail && copyText(ckptDetail.path)"><PhCopy :size="15" />{{ tt('common.copy', '复制') }} URI</button>
        <button class="btn" type="button" @click="ckptDetail = null"><PhX :size="15" />{{ tt('common.close', '关闭') }}</button>
      </template>
    </Modal>

    <Modal
      :visible="!!ckptFileDetail"
      :title="ckptFileDetail?.name || ''"
      @close="ckptFileDetail = null"
    >
      <dl v-if="ckptFileDetail" class="kv">
        <div><dt>URI</dt><dd class="wrap"><code>{{ ckptFileDetail.uri }}</code></dd></div>
        <div v-if="ckptFileDetail.sha256"><dt>SHA256</dt><dd class="wrap"><code>{{ ckptFileDetail.sha256 }}</code></dd></div>
      </dl>
      <template #footer>
        <button class="btn" type="button" @click="ckptFileDetail && copyText(ckptFileDetail.uri)"><PhCopy :size="15" />{{ tt('common.copy', '复制') }}</button>
        <button class="btn" type="button" @click="ckptFileDetail = null"><PhX :size="15" />{{ tt('common.close', '关闭') }}</button>
      </template>
    </Modal>

    <FilePreviewDialog
      v-model:visible="artifactPreviewVisible"
      :files="artifactPreviewFiles"
      :loader="artifactLoader"
      :url-loader="artifactUrlLoader"
      :archive-loader="artifactArchiveLoaderRef"
      :parquet-loader="artifactParquetLoaderRef"
      :start-index="artifactPreviewIndex"
    />
    </template>
  </div>
</template>

<style scoped>
.panel-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-4); }
@media (max-width: 992px) { .panel-grid { grid-template-columns: 1fr; } }
.panel-grid .panel { margin-bottom: 0; }
.panel--full { grid-column: 1 / -1; }
.kv dd.wrap { word-break: break-all; }

.settings-row { display: flex; flex-wrap: wrap; align-items: flex-end; gap: var(--space-3); }
.settings-field { display: flex; flex-direction: column; gap: 4px; font-size: var(--fs-small); color: var(--text-secondary); }
.settings-input { height: var(--control-height); padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); width: 160px; }
.meta-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-2) var(--space-4); font-size: var(--fs-small); }
.meta-cell { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.meta-cell__k { color: var(--text-secondary); }
.meta-cell__v { color: var(--text-primary); word-break: break-all; }
.meta-grid__wide { grid-column: 1 / -1; word-break: break-all; }

.log-tabs { display: inline-flex; gap: 4px; border: 1px solid var(--border); border-radius: var(--radius-md); padding: 2px; }
.log-tab { display: inline-flex; align-items: center; gap: 4px; border: none; background: none; cursor: pointer; padding: 4px 10px; border-radius: var(--radius-sm); font-size: var(--fs-small); color: var(--text-secondary); }
.log-tab.is-active { background: var(--color-primary-weak, rgba(64,128,255,0.14)); color: var(--text-primary); font-weight: 600; }
.log-source { margin: 0 0 var(--space-2); font-size: var(--fs-small); }

.log-line.is-hit { background: var(--color-primary-weak, rgba(64,128,255,0.12)); }
.event-reason { color: var(--color-danger); font-size: var(--fs-small); margin: 0 0 var(--space-2); word-break: break-all; }
.event-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 6px; max-height: 320px; overflow-y: auto; }
.event-item { display: flex; flex-wrap: wrap; gap: var(--space-2); align-items: center; font-size: var(--fs-small); border-bottom: 1px dashed var(--border); padding-bottom: 4px; }
.event-item__time { color: var(--text-secondary); min-width: 160px; }
.event-item__transition { font-weight: 600; }
.event-item__reason { color: var(--color-primary); }

.panel {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-5);
  margin-bottom: var(--space-4);
}
.panel__title {
  margin: 0 0 var(--space-3);
  font-size: var(--fs-h3);
}
.panel__meta {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  margin-left: var(--space-3);
  padding-left: var(--space-3);
  border-left: 1px solid var(--border);
  color: var(--text-tertiary);
  font-size: 12px;
  font-weight: var(--fw-normal);
  font-variant-numeric: tabular-nums;
  line-height: 14px;
  white-space: nowrap;
}
.panel__meta strong {
  color: var(--text-secondary);
  font-weight: var(--fw-semibold);
}
.panel__meta-sep {
  margin: 0 2px;
  opacity: 0.6;
}
.panel__actions {
  margin-top: var(--space-3);
}
.status-card__line {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-2);
}
.status-card__text {
  font-size: var(--fs-h3);
  color: var(--text-primary);
}
.status-card__error {
  color: var(--color-danger);
  margin: var(--space-2) 0 0;
}
.status-card__meta {
  display: flex;
  gap: var(--space-5);
  margin-top: var(--space-2);
  color: var(--text-secondary);
  font-size: var(--fs-small);
  flex-wrap: wrap;
}
.grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-4);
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
.kv__row--full {
  grid-column: 1 / -1;
  align-items: flex-start;
}
.kv__row--full dd {
  flex: 1;
  min-width: 0;
  text-align: left;
  word-break: break-all;
}
.control-badge {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border: 1px solid var(--border);
  border-radius: 999px;
  color: var(--text-tertiary);
  background: var(--bg-muted);
  font-size: var(--fs-caption);
  cursor: help;
}
.control-chips {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}
.control-chip {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border-radius: 999px;
  background: var(--color-primary-weak, rgba(64, 128, 255, 0.12));
  color: var(--color-primary);
  font-size: var(--fs-caption);
  white-space: nowrap;
}
.control-note {
  flex-basis: 100%;
  font-size: var(--fs-caption);
}
.ckpt-stale {
  margin-top: var(--space-2);
  font-size: var(--fs-small);
}
.ckpt-summary {
  margin: 0 0 var(--space-2);
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.ckpt-state {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 7px;
  border-radius: 999px;
  font-size: var(--fs-caption);
  white-space: nowrap;
}
.ckpt-state.is-full {
  background: var(--color-success-weak, rgba(34, 197, 94, 0.12));
  color: var(--color-success);
}
.ckpt-state.is-weights {
  background: var(--color-warning-weak, rgba(245, 158, 11, 0.14));
  color: var(--color-warning);
}
.ckpt-warning {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0 0 var(--space-2);
  color: var(--color-warning);
  font-size: var(--fs-small);
}
.pause-options {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}
.pause-option {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  cursor: pointer;
}
.pause-option.is-disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.pause-option span {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.pause-option small {
  color: var(--text-tertiary);
  font-size: var(--fs-caption);
}
.eval-splits { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: var(--space-3); margin: var(--space-3) 0; }
.eval-split { border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-3); }
.eval-split h4 { margin: 0 0 var(--space-2); font-size: var(--fs-small); color: var(--accent, var(--color-primary)); }
.eval-split dl { margin: 0; display: grid; gap: 4px; }
.eval-split dl > div { display: flex; justify-content: space-between; gap: var(--space-2); font-size: var(--fs-small); }
.eval-split dt { color: var(--text-secondary); }
.eval-split dd { margin: 0; font-variant-numeric: tabular-nums; }
.metrics {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  column-gap: var(--space-5);
}
@media (max-width: 992px) { .eval-splits { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: var(--space-3); margin: var(--space-3) 0; }
.eval-split { border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-3); }
.eval-split h4 { margin: 0 0 var(--space-2); font-size: var(--fs-small); color: var(--accent, var(--color-primary)); }
.eval-split dl { margin: 0; display: grid; gap: 4px; }
.eval-split dl > div { display: flex; justify-content: space-between; gap: var(--space-2); font-size: var(--fs-small); }
.eval-split dt { color: var(--text-secondary); }
.eval-split dd { margin: 0; font-variant-numeric: tabular-nums; }
.metrics { grid-template-columns: 1fr; } }
.metrics li {
  display: flex;
  justify-content: space-between;
  padding: var(--space-2) 0;
  border-bottom: 1px dashed var(--border);
}
.metrics__key {
  color: var(--text-tertiary);
}
.metrics__value {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--text-primary);
}
.artifact {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.metric-card__hint {
  font-size: var(--fs-caption);
  color: var(--text-tertiary);
}
.artifact__row {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
}
.artifact__files {
  margin-top: var(--space-2);
  font-size: var(--fs-small);
}
.artifact__files ul {
  list-style: none;
  margin: var(--space-1) 0 0;
  padding: 0;
}
.artifact__files li {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 2px 0;
}
.artifact__files code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.artifact-files__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  flex-wrap: wrap;
  margin-bottom: var(--space-2);
}
.artifact-path {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px;
  margin: 0 0 var(--space-2);
  font-size: var(--fs-small);
  text-align: left;
}
.artifact-path .link {
  padding: 0;
}
.artifact-path .link:disabled {
  color: var(--text-primary);
  cursor: default;
  font-weight: var(--fw-medium);
  text-decoration: none;
}
.artifact-path__sep {
  color: var(--text-tertiary);
}
.artifact-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--fs-small);
}
.artifact-table th,
.artifact-table td {
  padding: 6px 8px;
  border-bottom: 1px solid var(--border);
  text-align: right;
  white-space: nowrap;
}
.artifact-table th:first-child,
.artifact-table td:first-child {
  text-align: left;
  width: 100%;
}
.artifact-table th {
  color: var(--text-tertiary);
  font-weight: var(--fw-medium);
}
.artifact-table__meta {
  color: var(--text-secondary);
  font-variant-numeric: tabular-nums;
}
.artifact-entry {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 100%;
  border: none;
  background: transparent;
  padding: 0;
  color: var(--color-primary);
  cursor: pointer;
  text-align: left;
  font: inherit;
}
.artifact-entry:hover .artifact-entry__name {
  text-decoration: underline;
}
.artifact-entry__icon {
  flex: 0 0 auto;
  color: var(--text-tertiary);
}
.artifact-entry__name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.warn-bubble {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-warning, #d9a400);
  border-radius: var(--radius-md);
  background: var(--bg-muted, var(--bg-surface));
  color: var(--text-primary);
  font-size: var(--fs-small);
}
.ckpt-list {
  list-style: none;
  margin: var(--space-2) 0 0;
  padding: 0;
}
.ckpt-item {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) 0;
  border-bottom: 1px solid var(--border);
  font-size: var(--fs-small);
}
.ckpt-item__step {
  font-weight: var(--fw-semibold);
  min-width: 80px;
}
.ckpt-item .link {
  margin-left: auto;
}
.status-card__phase {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-top: var(--space-2);
  font-size: var(--fs-small);
}
.status-card__phase-name {
  font-weight: var(--fw-semibold);
  color: var(--color-primary);
}
.metric-cards {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}
.metric-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
}
.metric-card__label {
  font-size: var(--fs-caption);
  color: var(--text-tertiary);
}
.metric-card__value {
  font-size: var(--fs-h3);
  font-weight: var(--fw-semibold);
  white-space: nowrap;
}
.metric-card__trend.is-up {
  color: var(--color-danger);
}
.metric-card__trend.is-down {
  color: var(--color-success);
}
.log-toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-2);
}
.log-toolbar__search {
  flex: 1;
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
}
.log-window {
  max-height: 320px;
  overflow: auto;
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-muted, var(--bg-surface));
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-small);
}
.log-line {
  display: flex;
  gap: var(--space-2);
  width: max-content;
  min-width: 100%;
  margin: 0 0 2px;
  color: var(--text-secondary);
}
.log-line__time {
  color: var(--text-tertiary);
  flex: 0 0 auto;
}
.log-line__level {
  flex: 0 0 48px;
}
.log-line.is-warn,
.log-line.is-warning {
  color: var(--color-warning);
}
.log-line.is-error {
  color: var(--color-danger);
}
.log-line__msg {
  white-space: pre;
  word-break: normal;
}
.chart-metric {
  display: flex;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}
.chart-metric__btn {
  height: 28px;
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-secondary);
  cursor: pointer;
}
.chart-metric__btn.is-active {
  border-color: var(--color-primary);
  color: var(--color-primary);
}
.skeleton {
  height: 60px;
  border-radius: var(--radius-md);
  background: var(--bg-skeleton);
}
.link {
  border: none;
  background: none;
  color: var(--color-primary);
  cursor: pointer;
}
@media (max-width: 1280px) {
  .grid {
    grid-template-columns: 1fr;
  }
}
.dialog-overlay {
  position: fixed;
  inset: 0;
  z-index: 1000;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--overlay);
}
.dialog {
  width: 680px;
  max-width: calc(100vw - var(--space-8));
  max-height: calc(100vh - var(--space-8));
  overflow: auto;
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}
.dialog__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--border);
}
.dialog__title {
  margin: 0;
  font-size: var(--fs-h3);
  font-weight: var(--fw-semibold);
}
.dialog__close {
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-sm);
}
.dialog__body {
  padding: var(--space-5);
}
.dialog__footer {
  display: flex;
  justify-content: flex-end;
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border);
}
.chart {
  position: relative;
  margin-bottom: var(--space-4);
}
.chart__svg {
  width: 100%;
  height: 180px;
  background: var(--bg-muted);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
}
.chart__label {
  position: absolute;
  top: var(--space-2);
  left: var(--space-3);
  font-size: var(--fs-small);
  color: var(--text-tertiary);
}
.table-wrap {
  max-height: 320px;
  overflow: auto;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
}
.metrics-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--fs-body);
}
.metrics-table th,
.metrics-table td {
  padding: var(--space-2) var(--space-3);
  text-align: start;
  border-bottom: 1px solid var(--border);
}
.metrics-table th {
  position: sticky;
  top: 0;
  background: var(--bg-muted);
  color: var(--text-secondary);
  font-weight: var(--fw-medium);
}
.dialog-enter-active,
.dialog-leave-active {
  transition: opacity var(--transition-normal);
}
.dialog-enter-from,
.dialog-leave-to {
  opacity: 0;
}

@media (max-width: 768px) {
  .settings-row { flex-direction: column; align-items: stretch; }
  .settings-input { width: 100%; }
  .meta-grid { grid-template-columns: 1fr; }
  .event-item__time { min-width: auto; }
}

/* 吸顶摘要与锚点导航（单页滚动，不触发查库） */
.sticky-bar {
  position: sticky; top: 0; z-index: 20;
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  padding: 8px 12px; margin: 0 0 12px;
  background: var(--bg-panel, #fff); border: 1px solid var(--border-subtle, #e5e7eb);
  border-radius: 8px; backdrop-filter: blur(6px);
}
.sticky-bar__summary { display: flex; align-items: center; gap: 10px; min-width: 0; }
.anchor-nav { display: flex; gap: 4px; flex-wrap: wrap; }
.anchor-nav button {
  display: inline-flex; align-items: center; gap: 4px;
  border: 0; background: transparent; cursor: pointer; padding: 4px 8px;
  font-size: var(--fs-small); color: var(--text-secondary); border-radius: 6px;
}
.anchor-nav button:hover { background: var(--bg-hover, #f3f4f6); color: var(--text-primary); }
.ckpt-file { cursor: pointer; }
.ckpt-file:hover code { text-decoration: underline; }
.ckpt-files { margin-top: var(--space-3); font-size: var(--fs-small); }
.ckpt-files ul { list-style: none; margin: var(--space-2) 0 0; padding: 0; max-height: 240px; overflow: auto; }
.ckpt-files li { padding: 2px 0; }

</style>
