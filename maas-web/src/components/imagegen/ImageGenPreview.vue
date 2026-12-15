<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 图像生成任务预览：滚轮缩放、当前页前后翻页、任务/参数详情。
 *
 * 提示词走任务详情接口按需加载；列表响应保持轻量。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  PhArrowCounterClockwise,
  PhCheckCircle,
  PhArrowsIn,
  PhArrowsOut,
  PhCaretLeft,
  PhCaretRight,
  PhCamera,
  PhClock,
  PhHourglass,
  PhCopy,
  PhDownloadSimple,
  PhMagnifyingGlassMinus,
  PhMagnifyingGlassPlus,
  PhArrowsClockwise,
  PhImage,
  PhRepeat,
  PhMinus,
  PhSpinnerGap,
  PhStar,
  PhTimer,
  PhWarningCircle,
  PhX,
  PhXCircle
} from '@phosphor-icons/vue'
import { StatusTag } from '@/components/common'
import {
  fetchImageGenComparison,
  fetchImageGenCondition,
  fetchImageGenSnapshotImage,
  uploadImageGenComparison,
  getImageGenTask,
  listImageGenSnapshots,
  setImageGenFavorite,
  type ImageGenSnapshot,
  type ImageGenTask
} from '@/api/imagegen'
import { useLocale } from '@/composables/useLocale'
import { useToast } from '@/composables/useToast'
import { copyText as copyToClipboard } from '@/utils/clipboard'
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{
  visible: boolean
  tasks: ImageGenTask[]
  imageUrls: Record<string, string>
  modelNames?: Record<string, string>
  variantNames?: Record<string, string>
  adapterNames?: Record<string, string>
  startId?: string
  anchorVersion?: number
}>(), { modelNames: () => ({}), variantNames: () => ({}), adapterNames: () => ({}), startId: '', anchorVersion: 0 })

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'request-image', id: string): void
  (e: 'reuse', task: ImageGenTask): void
  (e: 'regenerate', task: ImageGenTask): void
  (e: 'favorite', task: ImageGenTask): void
}>()

const { formatDate } = useLocale()
const toast = useToast()

type WindowState = 'normal' | 'maximized' | 'minimized'
type PreviewMode = 'final' | 'snapshot' | 'compare' | 'source'

const index = ref(0)
const windowState = ref<WindowState>('normal')
const previousWindowState = ref<Exclude<WindowState, 'minimized'>>('normal')
const normalRect = ref({ left: 16, top: 16, width: 980, height: 700 })
const dialogRoot = ref<HTMLElement | null>(null)
const viewport = ref<HTMLElement | null>(null)
const natural = ref({ width: 0, height: 0 })
const fitScale = ref(1)
const scale = ref(0)
const pan = ref({ x: 0, y: 0 })
const draggingWindow = ref(false)
const panning = ref(false)
const detailCache = ref<Record<string, ImageGenTask>>({})
const detailLoading = ref(false)
const mode = ref<PreviewMode>('final')
const modeTouched = ref(false)
const followLatest = ref(true)
const preserveViewOnLoad = ref(false)
const snapshots = ref<ImageGenSnapshot[]>([])
const snapshotIndex = ref(0)
const snapshotUrls = ref<Record<string, string>>({})
const snapshotsLoading = ref(false)
const snapshotError = ref('')
const comparisonUrls = ref<Record<string, string>>({})
const comparisonLoading = ref(false)
const comparisonError = ref('')
const generationReferenceUrls = ref<Record<string, string>>({})
const generationReferenceLoading = ref(false)
const generationReferenceError = ref('')
const comparePos = ref(50)
const comparisonUploadInput = ref<HTMLInputElement | null>(null)
const nowTick = ref(Date.now())
let nowTimer: ReturnType<typeof setInterval> | undefined
let liveTimer: ReturnType<typeof setTimeout> | undefined
let resizeObserver: ResizeObserver | undefined
let lastActive: HTMLElement | null = null
let dragStart = { x: 0, y: 0, left: 0, top: 0 }
let panStart = { x: 0, y: 0, panX: 0, panY: 0 }
let lastTaskId = ''

const allTasks = computed(() => props.tasks)
const current = computed(() => {
  const base = allTasks.value[index.value] ?? null
  if (!base) return null
  const live = detailCache.value[base.id]
  return live ? { ...base, ...live } : base
})
const detail = computed(() => current.value)

const currentSnapshot = computed(() => snapshots.value[snapshotIndex.value] ?? null)
const selectedSnapshotUrl = computed(() => {
  const snapshot = currentSnapshot.value
  return snapshot ? snapshotUrls.value[snapshot.id] : ''
})
const displayUrl = computed(() => {
  const task = current.value
  if (!task) return ''
  if (mode.value === 'snapshot') return selectedSnapshotUrl.value
  if (mode.value === 'final') return props.imageUrls[task.id]
  return ''
})
const canShowSnapshot = computed(() => snapshots.value.length > 0)
const currentComparisonUrl = computed(() => {
  const task = current.value
  return task ? comparisonUrls.value[task.id] || '' : ''
})
const canShowSource = computed(() => Boolean(current.value?.hasComparisonImage
  || currentComparisonUrl.value))
const canShowCompare = computed(() => Boolean(current.value?.hasComparisonImage
  && props.imageUrls[current.value.id]))
const currentGenerationReferenceUrl = computed(() => {
  const task = current.value
  return task ? generationReferenceUrls.value[task.id] || '' : ''
})
const isCurrentActive = computed(() => Boolean(current.value
  && ['loading', 'running', 'postprocessing'].includes(current.value.status)))
const currentProgressLabel = computed(() => {
  const task = current.value
  if (!task) return ''
  if (task.status === 'loading') {
    return tt('imagegen.progressLoading', '加载模型 · {n}%', { n: task.progress })
  }
  if (task.status === 'postprocessing') {
    return tt('imagegen.progressPost', '后处理 · {n}%', { n: task.progress })
  }
  return tt('imagegen.progressStep', '{n}% · {step}/{total} 步', {
    n: task.progress,
    step: task.currentStep ?? 0,
    total: task.totalSteps ?? task.steps
  })
})
const currentEtaLabel = computed(() => {
  const task = current.value
  if (!task || task.etaSeconds == null || task.etaSeconds <= 0) return ''
  return tt('imagegen.progressEta', '预计剩余 {n} 秒', { n: task.etaSeconds })
})
const zoomPercent = computed(() => Math.round(scale.value * 100))
const canPan = computed(() => {
  const width = viewport.value?.clientWidth ?? 0
  const height = viewport.value?.clientHeight ?? 0
  return natural.value.width > 0
    && (natural.value.width * scale.value > width
      || natural.value.height * scale.value > height)
})
const imageStyle = computed(() => ({
  width: `${natural.value.width * scale.value}px`,
  height: `${natural.value.height * scale.value}px`,
  transform: `translate(calc(-50% + ${pan.value.x}px), calc(-50% + ${pan.value.y}px))`
}))
const dialogStyle = computed(() => windowState.value === 'normal'
  ? {
      left: `${normalRect.value.left}px`,
      top: `${normalRect.value.top}px`,
      width: `${normalRect.value.width}px`,
      height: `${normalRect.value.height}px`
    }
  : {})

function go(delta: number): void {
  const next = index.value + delta
  if (next < 0 || next >= allTasks.value.length) return
  index.value = next
}

function clampPan(): void {
  const width = natural.value.width * scale.value
  const height = natural.value.height * scale.value
  const maxX = Math.max(0, (width - (viewport.value?.clientWidth || 0)) / 2 + 12)
  const maxY = Math.max(0, (height - (viewport.value?.clientHeight || 0)) / 2 + 12)
  pan.value = {
    x: Math.min(maxX, Math.max(-maxX, pan.value.x)),
    y: Math.min(maxY, Math.max(-maxY, pan.value.y))
  }
}

function applyScale(next: number): void {
  scale.value = Math.min(4, Math.max(0.05, next))
  if (!canPan.value) pan.value = { x: 0, y: 0 }
  clampPan()
}

function zoomBy(factor: number): void {
  applyScale(scale.value * factor)
}

function recomputeFit(): void {
  const image = viewport.value
  if (!image || !natural.value.width || !natural.value.height) return
  fitScale.value = Math.min(
    2,
    Math.max(0.05, (image.clientWidth - 24) / natural.value.width),
    Math.max(0.05, (image.clientHeight - 24) / natural.value.height)
  )
}

function fitImage(): void {
  recomputeFit()
  scale.value = fitScale.value
  pan.value = { x: 0, y: 0 }
}

/** 窗口尺寸变化：保持用户缩放；原本适应窗口时重新适应。 */
function refreshFit(): void {
  if (!scale.value || !natural.value.width) return
  const wasFit = Math.abs(scale.value - fitScale.value) < 0.001
  recomputeFit()
  if (wasFit) {
    scale.value = fitScale.value
    pan.value = { x: 0, y: 0 }
  } else {
    clampPan()
  }
}

function onImageLoad(event: Event): void {
  const img = event.target as HTMLImageElement
  if (preserveViewOnLoad.value) {
    preserveViewOnLoad.value = false
    natural.value = { width: img.naturalWidth, height: img.naturalHeight }
    return
  }
  natural.value = { width: img.naturalWidth, height: img.naturalHeight }
  void nextTick(fitImage)
}

function onWheel(event: WheelEvent): void {
  if (!event.deltaY) return
  zoomBy(event.deltaY > 0 ? 0.9 : 1.1)
}

function startPan(event: PointerEvent): void {
  if (!canPan.value) return
  panning.value = true
  viewport.value?.setPointerCapture(event.pointerId)
  panStart = { x: event.clientX, y: event.clientY, panX: pan.value.x, panY: pan.value.y }
  event.preventDefault()
}

function movePan(event: PointerEvent): void {
  if (!panning.value) return
  pan.value = {
    x: panStart.panX + event.clientX - panStart.x,
    y: panStart.panY + event.clientY - panStart.y
  }
  clampPan()
  event.preventDefault()
}

function endPan(event: PointerEvent): void {
  if (!panning.value) return
  panning.value = false
  viewport.value?.releasePointerCapture(event.pointerId)
}

function resetZoom(): void {
  applyScale(fitScale.value)
  pan.value = { x: 0, y: 0 }
}

function closePreview(): void {
  emit('update:visible', false)
}

function computeNormalRect(): void {
  const width = Math.max(280, Math.min(1180, window.innerWidth - 32))
  const height = Math.max(300, Math.min(760, window.innerHeight - 32))
  normalRect.value = {
    left: Math.max(8, (window.innerWidth - width) / 2),
    top: Math.max(8, (window.innerHeight - height) / 2),
    width,
    height
  }
}

function toggleMinimize(): void {
  if (windowState.value === 'minimized') {
    windowState.value = previousWindowState.value
  } else {
    previousWindowState.value = windowState.value
    windowState.value = 'minimized'
  }
  void nextTick(() => {
    observeViewport()
    refreshFit()
  })
}

function toggleMaximize(): void {
  if (windowState.value === 'minimized') {
    previousWindowState.value = 'maximized'
    windowState.value = 'maximized'
  } else {
    windowState.value = windowState.value === 'maximized' ? 'normal' : 'maximized'
  }
  void nextTick(() => {
    observeViewport()
    refreshFit()
  })
}

function startWindowDrag(event: PointerEvent): void {
  if (windowState.value !== 'normal' || (event.target as Element).closest('button')) return
  draggingWindow.value = true
  dragStart = {
    x: event.clientX,
    y: event.clientY,
    left: normalRect.value.left,
    top: normalRect.value.top
  }
  ;(event.currentTarget as HTMLElement).setPointerCapture(event.pointerId)
  event.preventDefault()
}

function moveWindowDrag(event: PointerEvent): void {
  if (!draggingWindow.value) return
  const maxLeft = Math.max(0, window.innerWidth - normalRect.value.width)
  const maxTop = Math.max(0, window.innerHeight - normalRect.value.height)
  normalRect.value = {
    ...normalRect.value,
    left: Math.min(maxLeft, Math.max(0, dragStart.left + event.clientX - dragStart.x)),
    top: Math.min(maxTop, Math.max(0, dragStart.top + event.clientY - dragStart.y))
  }
}

function endWindowDrag(event: PointerEvent): void {
  if (!draggingWindow.value) return
  draggingWindow.value = false
  ;(event.currentTarget as HTMLElement).releasePointerCapture(event.pointerId)
}

function observeViewport(): void {
  resizeObserver?.disconnect()
  if (!viewport.value) return
  resizeObserver = new ResizeObserver(() => refreshFit())
  resizeObserver.observe(viewport.value)
}

function onWindowResize(): void {
  if (windowState.value === 'normal') {
    const width = Math.min(normalRect.value.width, window.innerWidth)
    const height = Math.min(normalRect.value.height, window.innerHeight)
    normalRect.value = {
      width,
      height,
      left: Math.min(normalRect.value.left, Math.max(0, window.innerWidth - width)),
      top: Math.min(normalRect.value.top, Math.max(0, window.innerHeight - height))
    }
  }
}

function onKey(event: KeyboardEvent): void {
  if (!props.visible) return
  if (event.key === 'Escape') {
    event.preventDefault()
    closePreview()
    return
  }
  if (windowState.value !== 'minimized') {
    if (event.key === 'ArrowLeft') {
      event.preventDefault()
      go(-1)
    } else if (event.key === 'ArrowRight') {
      event.preventDefault()
      go(1)
    } else if (event.key === '+' || event.key === '=') {
      event.preventDefault()
      zoomBy(1.1)
    } else if (event.key === '-') {
      event.preventDefault()
      zoomBy(0.9)
    } else if (event.key === '0') {
      event.preventDefault()
      resetZoom()
    }
  }
  if (event.key === 'Tab' && dialogRoot.value) {
    const focusables = dialogRoot.value.querySelectorAll<HTMLElement>(
      'button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'
    )
    if (!focusables.length) return
    const first = focusables[0]
    const last = focusables[focusables.length - 1]
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault()
      last.focus()
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault()
      first.focus()
    }
  }
}

async function loadDetail(): Promise<void> {
  const task = current.value
  if (!task || detailCache.value[task.id]) return
  detailLoading.value = true
  try {
    await refreshDetail(task.id)
  } catch (error) {
    if (import.meta.env.DEV) console.warn('[imagegen] load detail failed', error)
    toast.error(tt('imagegen.detailFailed', '任务详情加载失败'))
  } finally {
    detailLoading.value = false
  }
}

/** 拉取当前任务详情；运行中用于刷新状态/进度/快照。 */
async function refreshDetail(taskId?: string): Promise<void> {
  const id = taskId ?? current.value?.id
  if (!id) return
  const loaded = await getImageGenTask(id)
  detailCache.value = { ...detailCache.value, [id]: loaded }
  if (loaded.status === 'succeeded') requestCurrentImage()
}

/** 预览打开时的实时轮询：运行中 2s，终态 8s。 */
function scheduleLiveRefresh(): void {
  if (liveTimer) clearTimeout(liveTimer)
  liveTimer = undefined
  if (!props.visible) return
  const active = Boolean(current.value
    && ['queued', 'leased', 'loading', 'running', 'postprocessing'].includes(current.value.status))
  liveTimer = setTimeout(async () => {
    try {
      await refreshDetail()
    } catch (error) {
      if (import.meta.env.DEV) console.warn('[imagegen] refresh detail failed', error)
    } finally {
      scheduleLiveRefresh()
    }
  }, active ? 2000 : 8000)
}

/** 按 startId 重新锚定，避免全量任务替换后停在第一页第 n 张。 */
function anchorToStart(): void {
  const position = allTasks.value.findIndex((task) => task.id === props.startId)
  if (position < 0) return
  const nextId = allTasks.value[position]?.id
  const sameTask = nextId === lastTaskId
  if (position !== index.value) index.value = position
  if (!sameTask) resetImageView()
  requestCurrentImage()
  void loadDetail()
  void loadSnapshots()
}

/** 加载当前任务的过程快照，并预取缩略图。 */
async function loadSnapshots(): Promise<void> {
  const task = current.value
  const previousStep = currentSnapshot.value?.step ?? null
  const previousId = currentSnapshot.value?.id ?? null
  const wasSnapshotMode = mode.value === 'snapshot'
  snapshots.value = []
  snapshotIndex.value = 0
  snapshotError.value = ''
  if (!task) return
  snapshotsLoading.value = true
  try {
    const list = await listImageGenSnapshots(task.id)
    snapshots.value = list
    if (list.length) {
      const last = list.length - 1
      const newestId = list[last].id
      if (wasSnapshotMode && followLatest.value) {
        snapshotIndex.value = last
        if (previousId && newestId !== previousId) preserveViewOnLoad.value = true
      } else {
        const keep = previousStep == null
          ? last
          : list.findIndex((item) => item.step === previousStep)
        snapshotIndex.value = keep >= 0 ? keep : last
      }
      for (const snapshot of list) void ensureSnapshotImage(snapshot)
    }
  } catch (error) {
    snapshotError.value = (error as Error).message
  } finally {
    snapshotsLoading.value = false
    if (!modeTouched.value && !props.imageUrls[task.id] && snapshots.value.length) {
      mode.value = 'snapshot'
    }
    if (!modeTouched.value && props.imageUrls[task.id] && !snapshots.value.length) {
      mode.value = 'final'
    }
    if (!modeTouched.value && !props.imageUrls[task.id] && canShowSource.value) {
      mode.value = 'source'
    }
  }
}

/** 按需读取单张快照图片。 */
async function ensureSnapshotImage(snapshot: ImageGenSnapshot): Promise<void> {
  if (snapshotUrls.value[snapshot.id]) return
  try {
    const blob = await fetchImageGenSnapshotImage(snapshot.taskId, snapshot.id)
    snapshotUrls.value = {
      ...snapshotUrls.value,
      [snapshot.id]: URL.createObjectURL(blob)
    }
  } catch {
    // 单张快照不可读时保留占位，不影响其他快照
  }
}

/** 按需读取来源对照图副本（带 JWT）；force=true 时用服务端副本替换本地预览。 */
async function ensureComparison(taskId?: string, force = false): Promise<void> {
  const id = taskId ?? current.value?.id
  if (!id || (!force && comparisonUrls.value[id])) return
  comparisonLoading.value = true
  comparisonError.value = ''
  try {
    const blob = await fetchImageGenComparison(id)
    const url = URL.createObjectURL(blob)
    const previous = comparisonUrls.value[id]
    if (previous && previous !== url) URL.revokeObjectURL(previous)
    comparisonUrls.value = { ...comparisonUrls.value, [id]: url }
  } catch (error) {
    comparisonError.value = (error as Error).message || tt('imagegen.referenceFailed', '来源对照图加载失败')
  } finally {
    comparisonLoading.value = false
  }
}

/** 上传来源对照图文件；先用本地 object URL 立即可见，成功后替换为服务端副本。 */
async function uploadComparisonFile(file: File): Promise<void> {
  if (!current.value) return
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
    toast.error(tt('imagegen.sourceTypeInvalid', '仅支持 JPEG/PNG/WebP 来源对照图'))
    return
  }
  if (file.size > 20 * 1024 * 1024) {
    toast.error(tt('imagegen.sourceTooLarge', '来源对照图不能超过 20 MiB'))
    return
  }
  const taskId = current.value.id
  const previous = comparisonUrls.value[taskId]
  const localUrl = URL.createObjectURL(file)
  comparisonUrls.value = { ...comparisonUrls.value, [taskId]: localUrl }
  comparisonError.value = ''
  try {
    await uploadImageGenComparison(taskId, file)
    await refreshDetail(taskId)
    if (current.value?.hasComparisonImage) await ensureComparison(taskId, true)
    modeTouched.value = true
    mode.value = 'source'
    toast.success(tt('imagegen.sourceUploaded', '来源对照图已保存'))
  } catch (error) {
    if (comparisonUrls.value[taskId] === localUrl) {
      URL.revokeObjectURL(localUrl)
      if (previous) comparisonUrls.value = { ...comparisonUrls.value, [taskId]: previous }
      else {
        const next = { ...comparisonUrls.value }
        delete next[taskId]
        comparisonUrls.value = next
      }
    }
    toast.error((error as Error).message)
  }
}

/** 文件选择兜底。 */
function onComparisonUpload(event: Event): void {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (file) void uploadComparisonFile(file)
}

/** 从剪贴板补传来源对照图。 */
function onComparisonPaste(event: ClipboardEvent): void {
  const items = Array.from(event.clipboardData?.items ?? [])
  const imageItem = items.find((item) => item.type.startsWith('image/'))
  if (!imageItem) return
  const file = imageItem.getAsFile()
  if (!file) return
  event.preventDefault()
  const normalized = file.type ? file : new File([file], 'clipboard.png', { type: 'image/png' })
  void uploadComparisonFile(normalized)
}

/** 按需读取生成参考图。 */
async function ensureGenerationReference(taskId?: string): Promise<void> {
  const id = taskId ?? current.value?.id
  if (!id || generationReferenceUrls.value[id]) return
  generationReferenceLoading.value = true
  generationReferenceError.value = ''
  try {
    const blob = await fetchImageGenCondition(id)
    const url = URL.createObjectURL(blob)
    if (generationReferenceUrls.value[id]) URL.revokeObjectURL(url)
    else generationReferenceUrls.value = { ...generationReferenceUrls.value, [id]: url }
  } catch (error) {
    generationReferenceError.value = (error as Error).message || tt('imagegen.generationReferenceFailed', '生成参考图加载失败')
  } finally {
    generationReferenceLoading.value = false
  }
}

/** 切换最终图/过程快照/对比。 */
async function switchMode(next: PreviewMode): Promise<void> {
  if (next === 'compare') {
    if (!canShowCompare.value) return
    await ensureComparison()
    modeTouched.value = true
    mode.value = 'compare'
    return
  }
  if (next === 'source') {
    if (!canShowSource.value) return
    await ensureComparison()
    modeTouched.value = true
    mode.value = 'source'
    return
  }
  if (next === 'snapshot' && !snapshots.value.length) return
  modeTouched.value = true
  mode.value = next
  if (next === 'snapshot') {
    followLatest.value = true
    if (snapshots.value.length) snapshotIndex.value = snapshots.value.length - 1
    const snapshot = currentSnapshot.value
    if (snapshot) await ensureSnapshotImage(snapshot)
    resetImageView()
    void nextTick(fitLoadedImage)
  } else {
    requestCurrentImage()
    resetImageView()
    void nextTick(fitLoadedImage)
  }
}

/** 选择快照并显示。 */
async function selectSnapshot(next: number): Promise<void> {
  if (next < 0 || next >= snapshots.value.length) return
  modeTouched.value = true
  snapshotIndex.value = next
  followLatest.value = next === snapshots.value.length - 1
  mode.value = 'snapshot'
  await ensureSnapshotImage(snapshots.value[next])
  resetImageView()
  void nextTick(fitLoadedImage)
}

/** 手动回到最新快照，并恢复跟随。 */
async function followNewest(): Promise<void> {
  if (!snapshots.value.length) return
  followLatest.value = true
  snapshotIndex.value = snapshots.value.length - 1
  preserveViewOnLoad.value = true
  await ensureSnapshotImage(snapshots.value[snapshotIndex.value])
}

/** 快照进度文案。 */
function snapshotStepLabel(snapshot: ImageGenSnapshot | null): string {
  if (!snapshot) return '—'
  return tt('imagegen.snapshotStep', '第 {step}/{total} 步', {
    step: snapshot.step, total: snapshot.totalSteps
  })
}

/** 已运行秒数；排队中为 null。 */
function elapsedSeconds(task: ImageGenTask | null): number | null {
  if (!task?.startedAt) return null
  const start = new Date(task.startedAt).getTime()
  const end = task.finishedAt ? new Date(task.finishedAt).getTime() : nowTick.value
  if (!Number.isFinite(start) || !Number.isFinite(end)) return null
  return Math.max(0, Math.round((end - start) / 1000))
}

function elapsedLabel(task: ImageGenTask | null): string {
  const seconds = elapsedSeconds(task)
  return seconds == null ? '—' : tt('imagegen.elapsed', '用时 {n} 秒', { n: seconds })
}

function timeLabel(value?: string): string {
  return value ? formatDate(value, { withSeconds: true }) : '—'
}

function modelName(value?: string): string {
  if (!value) return '—'
  return value.split('/').pop() || value
}

/** 变体可读名；没有名称时显示占位，不显示数字 ID。 */
function variantLabel(value?: string): string {
  if (!value) return '—'
  return props.variantNames?.[String(value)] || tt('imagegen.variantShort', '变体')
}

/** LoRA 制品可读名。 */
function adapterLabel(value?: string): string {
  if (!value) return '—'
  return props.adapterNames?.[String(value)] || 'LoRA'
}

/** 任务展示模型名：modelId 为 imagegen 时用基模 ID 映射。 */
function taskModelName(task: ImageGenTask | null): string {
  if (!task) return '—'
  const direct = task.modelId && task.modelId !== 'imagegen' ? task.modelId : ''
  const mapped = task.baseModelId ? props.modelNames?.[String(task.baseModelId)] : ''
  return modelName(direct || mapped || task.modelId || (task.baseModelId ? `#${task.baseModelId}` : '—'))
}

async function copyText(value?: string | number): Promise<void> {
  if (value == null || value === '') return
  if (await copyToClipboard(String(value))) {
    toast.success(tt('imagegen.copied', '已复制'))
  } else {
    toast.error(tt('imagegen.copyFailed', '复制失败'))
  }
}

/** 下载当前最终图。 */
const downloadName = computed(() => `imagegen-${current.value?.id || 'image'}.png`)

/** 切换收藏；先更新详情缓存，父组件再刷新列表。 */
async function toggleFavorite(): Promise<void> {
  const task = current.value
  if (!task) return
  try {
    const updated = await setImageGenFavorite(task.id, !task.favorite)
    detailCache.value = { ...detailCache.value, [task.id]: updated }
    toast.success(updated.favorite
      ? tt('imagegen.favorited', '已收藏')
      : tt('imagegen.unfavorited', '已取消收藏'))
    emit('favorite', updated)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

/** 无图任务的状态图标。 */
function statusIcon(task: ImageGenTask | null) {
  if (!task) return PhImage
  if (task.status === 'succeeded') return PhCheckCircle
  if (task.status === 'failed') return PhWarningCircle
  if (task.status === 'cancelled') return PhXCircle
  if (['running', 'postprocessing', 'loading', 'leased'].includes(task.status)) return PhSpinnerGap
  return PhHourglass
}

/** 无图任务的提示。 */
function statusHint(task: ImageGenTask | null): string {
  if (!task) return tt('imagegen.noTask', '没有可展示的任务')
  if (task.status === 'succeeded' && !props.imageUrls[task.id]) {
    return tt('imagegen.imageLoading', '正在加载图片…')
  }
  const map: Record<string, string> = {
    queued: tt('imagegen.statusHintQueued', '排队中，等待 worker'),
    leased: tt('imagegen.statusHintLeased', '已分配 worker'),
    loading: tt('imagegen.statusHintLoading', '正在加载模型'),
    running: tt('imagegen.statusHintRunning', '正在生成图像'),
    postprocessing: tt('imagegen.statusHintPost', '正在后处理'),
    succeeded: tt('imagegen.statusHintSucceeded', '生成完成'),
    failed: tt('imagegen.statusHintFailed', '生成失败'),
    cancelled: tt('imagegen.statusHintCancelled', '任务已取消')
  }
  return map[task.status] || task.status
}

/** 排队等待时间；已开始后显示运行耗时。 */
function statusTimeLabel(task: ImageGenTask | null): string {
  if (!task) return '—'
  if (task.startedAt) return elapsedLabel(task)
  if (!task.createdAt) return '—'
  const start = new Date(task.createdAt).getTime()
  if (!Number.isFinite(start)) return '—'
  return tt('imagegen.waited', '已等待 {n} 秒', { n: Math.max(0, Math.round((nowTick.value - start) / 1000)) })
}

/** 当前成功任务图片尚未加载时，请求父组件按需读取。 */
function requestCurrentImage(): void {
  const task = current.value
  if (task?.status === 'succeeded' && !props.imageUrls[task.id]) {
    emit('request-image', task.id)
  }
}

function resetImageView(): void {
  natural.value = { width: 0, height: 0 }
  scale.value = 0
  fitScale.value = 1
  pan.value = { x: 0, y: 0 }
}

/** 切换视图后，已缓存图片可能不再触发 load；主动按已加载尺寸重新适应。 */
function fitLoadedImage(): void {
  const img = viewport.value?.querySelector('img') as HTMLImageElement | null
  if (!img?.complete || !img.naturalWidth || !img.naturalHeight) return
  natural.value = { width: img.naturalWidth, height: img.naturalHeight }
  void nextTick(fitImage)
}

watch(
  () => props.visible,
  (open) => {
    if (!open) {
      if (liveTimer) clearTimeout(liveTimer)
      liveTimer = undefined
      resizeObserver?.disconnect()
      lastActive?.focus?.()
      return
    }
    lastActive = document.activeElement as HTMLElement
    windowState.value = 'normal'
    previousWindowState.value = 'normal'
    modeTouched.value = false
    followLatest.value = true
    computeNormalRect()
    const start = allTasks.value.findIndex((task) => task.id === props.startId)
    index.value = Math.max(0, start)
    lastTaskId = allTasks.value[index.value]?.id ?? ''
    resetImageView()
    requestCurrentImage()
    void loadDetail()
    void loadSnapshots()
    scheduleLiveRefresh()
    void nextTick(() => {
      dialogRoot.value?.focus()
      observeViewport()
    })
  },
  { immediate: true }
)

watch(index, () => {
  const nextId = allTasks.value[index.value]?.id ?? ''
  const sameTask = nextId === lastTaskId
  if (!sameTask) {
    resetImageView()
    modeTouched.value = false
    followLatest.value = true
    mode.value = 'final'
  }
  lastTaskId = nextId
  requestCurrentImage()
  void loadDetail()
  void loadSnapshots()
  scheduleLiveRefresh()
})

watch(() => current.value?.latestSnapshotId, () => {
  if (props.visible) void loadSnapshots()
})

watch(() => [current.value?.id, current.value?.hasComparisonImage], () => {
  const task = current.value
  if (props.visible && task?.hasComparisonImage) void ensureComparison(task.id)
}, { immediate: true })

watch(() => [current.value?.id, current.value?.hasGenerationReference], () => {
  const task = current.value
  if (props.visible && task?.hasGenerationReference) void ensureGenerationReference(task.id)
}, { immediate: true })

/** 从最小化唤醒；点击卡片/重新预览时恢复上次窗口状态。 */
function wakeFromMinimized(): void {
  if (windowState.value === 'minimized') {
    windowState.value = previousWindowState.value === 'maximized' ? 'maximized' : 'normal'
    void nextTick(() => {
      observeViewport()
      refreshFit()
    })
  }
}

watch(() => props.anchorVersion, () => {
  if (props.visible) {
    wakeFromMinimized()
    anchorToStart()
  }
})

watch(() => props.startId, () => {
  if (props.visible) {
    wakeFromMinimized()
    anchorToStart()
  }
})

watch(() => (current.value ? props.imageUrls[current.value.id] : ''), (url) => {
  if (url && !modeTouched.value) mode.value = 'final'
})

watch(allTasks, (list) => {
  if (index.value >= list.length) index.value = Math.max(0, list.length - 1)
})

onMounted(() => {
  nowTimer = setInterval(() => { nowTick.value = Date.now() }, 1000)
  window.addEventListener('keydown', onKey)
  window.addEventListener('resize', onWindowResize)
})
onBeforeUnmount(() => {
  if (nowTimer) clearInterval(nowTimer)
  if (liveTimer) clearTimeout(liveTimer)
  resizeObserver?.disconnect()
  window.removeEventListener('keydown', onKey)
  window.removeEventListener('resize', onWindowResize)
  for (const url of Object.values(snapshotUrls.value)) URL.revokeObjectURL(url)
  for (const url of Object.values(comparisonUrls.value)) URL.revokeObjectURL(url)
  for (const url of Object.values(generationReferenceUrls.value)) URL.revokeObjectURL(url)
})
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="preview-root">
      <div v-if="windowState !== 'minimized'" class="preview-overlay" @mousedown.self="closePreview" />
      <section ref="dialogRoot" class="preview-dialog"
        :class="[`preview-dialog--${windowState}`, { 'is-dragging': draggingWindow }]"
        :style="dialogStyle" role="dialog" :aria-modal="windowState !== 'minimized'"
        :aria-label="tt('imagegen.previewTitle', '任务预览')" tabindex="-1">
        <header class="preview-dialog__header"
          @pointerdown="startWindowDrag" @pointermove="moveWindowDrag"
          @pointerup="endWindowDrag" @pointercancel="endWindowDrag"
          @dblclick.stop="toggleMaximize">
          <div class="preview-dialog__title">
            <span>{{ tt('imagegen.previewTitle', '任务预览') }}</span>
            <span v-if="current" class="preview-dialog__meta">
              {{ taskModelName(current) }} · {{ index + 1 }}/{{ allTasks.length }}
            </span>
          </div>
          <div class="preview-dialog__controls" @pointerdown.stop @click.stop>
            <button type="button" :title="windowState === 'minimized'
                ? tt('imagegen.restoreWindow', '还原窗口') : tt('imagegen.minimizeWindow', '最小化')"
              :aria-label="windowState === 'minimized'
                ? tt('imagegen.restoreWindow', '还原窗口') : tt('imagegen.minimizeWindow', '最小化')"
              @click="toggleMinimize">
              <PhArrowsOut v-if="windowState === 'minimized'" :size="15" />
              <PhMinus v-else :size="15" />
            </button>
            <button v-if="windowState !== 'minimized'" type="button" :title="windowState === 'maximized'
                ? tt('imagegen.restoreWindow', '还原窗口') : tt('imagegen.maximizeWindow', '最大化')"
              :aria-label="windowState === 'maximized'
                ? tt('imagegen.restoreWindow', '还原窗口') : tt('imagegen.maximizeWindow', '最大化')"
              @click="toggleMaximize">
              <PhArrowsIn v-if="windowState === 'maximized'" :size="15" />
              <PhArrowsOut v-else :size="15" />
            </button>
            <button type="button" :title="tt('common.close', '关闭')"
              :aria-label="tt('common.close', '关闭')" @click="closePreview">
              <PhX :size="16" />
            </button>
          </div>
        </header>

        <div v-if="windowState !== 'minimized'" class="preview-dialog__body">
          <div v-if="current" class="preview">
            <div class="preview__stage">
              <div v-if="current" class="preview__mode-tabs" role="tablist"
                @pointerdown.stop @click.stop>
                <button type="button" role="tab" :aria-selected="mode === 'final'"
                  :class="{ 'is-on': mode === 'final' }" @click="switchMode('final')">
                  <PhCheckCircle :size="14" weight="duotone" />
                  {{ tt('imagegen.finalImage', '最终结果') }}
                </button>
                <button type="button" role="tab" :aria-selected="mode === 'snapshot'"
                  :class="{ 'is-on': mode === 'snapshot' }" :disabled="!canShowSnapshot"
                  @click="switchMode('snapshot')">
                  <PhCamera :size="14" weight="duotone" />
                  {{ tt('imagegen.snapshots', '过程快照') }}
                  <span v-if="snapshots.length" class="preview__tab-count">{{ snapshots.length }}</span>
                </button>
                <button v-if="canShowSource" type="button" role="tab"
                  :aria-selected="mode === 'source'" :class="{ 'is-on': mode === 'source' }"
                  @click="switchMode('source')">
                  <PhImage :size="14" weight="duotone" />
                  {{ tt('imagegen.sourceImageTab', '来源图') }}
                </button>
                <button v-if="canShowCompare" type="button" role="tab"
                  :aria-selected="mode === 'compare'" :class="{ 'is-on': mode === 'compare' }"
                  @click="switchMode('compare')">
                  <PhImage :size="14" weight="duotone" />
                  {{ tt('imagegen.compare', '对比') }}
                </button>
              </div>
              <div v-if="mode === 'source'" class="preview__source-stage">
                <p v-if="comparisonLoading" class="preview__status-hint">{{ tt('common.loading', '加载中...') }}</p>
                <p v-else-if="comparisonError" class="preview__status-hint">{{ comparisonError }}</p>
                <template v-else-if="currentComparisonUrl">
                  <div class="preview__compare-stage">
                    <img class="preview__compare-image" :src="currentComparisonUrl"
                      :alt="tt('imagegen.reference', '来源对照图')" />
                    <span class="preview__compare-label is-reference">
                      {{ tt('imagegen.sourceImageLabel', '来源对照图 · 非生成结果') }}
                    </span>
                  </div>
                  <p class="preview__source-note">
                    {{ tt('imagegen.sourceImageHint', '这是上传的来源对照图，不是生成结果；生成完成后可切换“对比”。') }}
                  </p>
                </template>
                <p v-else class="preview__status-hint">{{ tt('imagegen.sourceImageEmpty', '暂无来源对照图') }}</p>
              </div>
              <div v-else-if="mode === 'compare'" class="preview__compare">
                <p v-if="comparisonLoading" class="preview__status-hint">{{ tt('common.loading', '加载中...') }}</p>
                <p v-else-if="comparisonError" class="preview__status-hint">{{ comparisonError }}</p>
                <template v-else>
                  <div class="preview__compare-stage">
                    <img class="preview__compare-image" :src="currentComparisonUrl"
                      :alt="tt('imagegen.reference', '来源对照图')" />
                    <div class="preview__compare-generated" :style="{ clipPath: `inset(0 0 0 ${comparePos}%)` }">
                      <img class="preview__compare-image" :src="imageUrls[current.id]"
                        :alt="tt('imagegen.finalImage', '最终结果')" />
                    </div>
                    <span class="preview__compare-label is-reference">{{ tt('imagegen.reference', '来源对照图') }}</span>
                    <span class="preview__compare-label is-generated">{{ tt('imagegen.generated', '平台生成') }}</span>
                  </div>
                  <input v-model.number="comparePos" class="preview__compare-range" type="range"
                    min="0" max="100" step="1" :aria-label="tt('imagegen.comparePosition', '对比分割线')" />
                </template>
              </div>
              <div v-else-if="displayUrl" ref="viewport" class="preview__viewport"
                :class="{ 'is-pannable': canPan, 'is-panning': panning }"
                @wheel.prevent="onWheel" @pointerdown="startPan" @pointermove="movePan"
                @pointerup="endPan" @pointercancel="endPan">
                <img class="preview__image" :src="displayUrl" :alt="current.id"
                  :style="imageStyle" draggable="false" @load="onImageLoad" />
              </div>
              <div v-else class="preview__status">
                <component :is="statusIcon(current)" :size="52" class="preview__status-icon" />
                <StatusTag :status="current.cancelRequestedAt ? 'cancelling' : current.status" type="imagegen" />
                <h4>{{ statusHint(current) }}</h4>
                <p>{{ statusTimeLabel(current) }}</p>
                <div v-if="['loading', 'running', 'postprocessing'].includes(current.status)"
                  class="preview__status-progress">
                  <i :style="{ width: `${current.progress}%` }" />
                </div>
                <p v-if="isCurrentActive" class="preview__status-progress-text">
                  {{ currentProgressLabel }}
                  <template v-if="currentEtaLabel"> · {{ currentEtaLabel }}</template>
                </p>
                <p v-else class="preview__status-hint">{{ tt('imagegen.previewPendingHint', '图像生成完成后会自动显示，可先查看右侧任务参数与错误信息。') }}</p>
                <p v-if="snapshotsLoading" class="preview__status-hint">{{ tt('imagegen.snapshotLoading', '正在加载过程快照…') }}</p>
                <p v-else-if="snapshotError" class="preview__status-hint">{{ snapshotError }}</p>
              </div>

              <div v-if="mode === 'snapshot' && snapshots.length" class="preview__snapshots">
                <button v-for="(snapshot, snapshotPosition) in snapshots" :key="snapshot.id"
                  type="button" :class="{ 'is-on': snapshotPosition === snapshotIndex }"
                  :title="snapshotStepLabel(snapshot)" @click="selectSnapshot(snapshotPosition)">
                  <img v-if="snapshotUrls[snapshot.id]" :src="snapshotUrls[snapshot.id]"
                    :alt="snapshotStepLabel(snapshot)" loading="lazy" />
                  <span>{{ snapshot.step }}</span>
                </button>
              </div>

              <button class="preview__nav preview__nav--prev" type="button"
                :disabled="index <= 0" :aria-label="tt('imagegen.prevImage', '上一张')"
                :title="tt('imagegen.prevImage', '上一张')" @click="go(-1)">
                <PhCaretLeft :size="22" weight="bold" />
              </button>
              <button class="preview__nav preview__nav--next" type="button"
                :disabled="index >= allTasks.length - 1" :aria-label="tt('imagegen.nextImage', '下一张')"
                :title="tt('imagegen.nextImage', '下一张')" @click="go(1)">
                <PhCaretRight :size="22" weight="bold" />
              </button>

              <div class="preview__counter">{{ index + 1 }} / {{ allTasks.length }}</div>
              <div v-if="displayUrl" class="preview__zoom">
                <button type="button" :aria-label="tt('imagegen.zoomOut', '缩小')"
                  :title="tt('imagegen.zoomOut', '缩小')" @click="zoomBy(0.8)">
                  <PhMagnifyingGlassMinus :size="16" />
                </button>
                <span class="preview__zoom-value">{{ zoomPercent }}%</span>
                <button type="button" :aria-label="tt('imagegen.zoomIn', '放大')"
                  :title="tt('imagegen.zoomIn', '放大')" @click="zoomBy(1.25)">
                  <PhMagnifyingGlassPlus :size="16" />
                </button>
                <button type="button" :aria-label="tt('imagegen.resetZoom', '适应窗口')"
                  :title="tt('imagegen.resetZoom', '适应窗口')" @click="resetZoom">
                  <PhArrowCounterClockwise :size="15" />
                </button>
              </div>
            </div>

            <aside class="preview__details">
              <div class="preview__heading">
                <div>
                  <h4 class="preview__model" :title="current.modelId">{{ taskModelName(current) }}</h4>
                  <p class="preview__sub">{{ current.width }}×{{ current.height }} · {{ current.steps }} steps · CFG {{ current.cfg }}</p>
                </div>
                <div class="preview__heading-actions">
                  <button class="preview__icon-btn" :class="{ 'is-favorite': current.favorite }" type="button"
                    :aria-label="current.favorite ? tt('imagegen.unfavorite', '取消收藏') : tt('imagegen.favorite', '收藏')"
                    :title="current.favorite ? tt('imagegen.unfavorite', '取消收藏') : tt('imagegen.favorite', '收藏')"
                    @click="toggleFavorite">
                    <PhStar :size="16" :weight="current.favorite ? 'fill' : 'regular'" />
                  </button>
                  <a v-if="displayUrl && mode === 'final'" class="preview__icon-btn"
                    :href="displayUrl" :download="downloadName"
                    :aria-label="tt('imagegen.downloadOriginal', '下载原图')"
                    :title="tt('imagegen.downloadOriginal', '下载原图')">
                    <PhDownloadSimple :size="16" />
                  </a>
                  <button v-if="current.seed != null" class="preview__icon-btn" type="button"
                    :aria-label="tt('imagegen.regenerateSeed', '固定 seed 再次生成')"
                    :title="tt('imagegen.regenerateSeed', '固定 seed 再次生成')"
                    @click="emit('regenerate', current)">
                    <span class="preview__regenerate-icon">
                      <PhArrowsClockwise :size="16" />
                      <span>#</span>
                    </span>
                  </button>
                  <button class="preview__reuse" type="button"
                    :aria-label="tt('imagegen.reuse', '复用参数')"
                    :title="tt('imagegen.reuse', '复用参数')"
                    @click="emit('reuse', current)">
                    <PhRepeat :size="13" />
                    {{ tt('imagegen.reuse', '复用参数') }}
                  </button>
                  <StatusTag :status="current.cancelRequestedAt ? 'cancelling' : current.status" type="imagegen" />
                </div>
              </div>

              <div class="preview__times">
                <div><PhClock :size="14" /><span>{{ tt('imagegen.startedAt', '开始时间') }}</span><strong>{{ timeLabel(current.startedAt) }}</strong></div>
                <div><PhTimer :size="14" /><span>{{ current.startedAt ? tt('imagegen.elapsedLabel', '用时') : tt('imagegen.waited', '已等待') }}</span><strong>{{ statusTimeLabel(current) }}</strong></div>
              </div>
              <section v-if="isCurrentActive" class="preview__progress-panel">
                <div class="preview__progress-head">
                  <span>{{ tt('imagegen.currentProgress', '生成进度') }}</span>
                  <strong>{{ current.progress }}%</strong>
                </div>
                <div class="preview__progress-bar"><i :style="{ width: `${current.progress}%` }" /></div>
                <p>
                  {{ currentProgressLabel }}
                  <span v-if="currentEtaLabel"> · {{ currentEtaLabel }}</span>
                </p>
              </section>

              <div v-if="mode === 'snapshot' && currentSnapshot" class="preview__snapshot-meta">
                <strong>{{ tt('imagegen.snapshot', '过程快照') }}</strong>
                <span>{{ snapshotStepLabel(currentSnapshot) }}</span>
                <span>{{ tt('imagegen.snapshotNotFinal', '非最终结果') }}</span>
                <span v-if="imageUrls[current.id]" class="preview__snapshot-ready">
                  {{ tt('imagegen.finalReady', '最终结果已就绪') }}
                </span>
                <button v-if="!followLatest && snapshotIndex < snapshots.length - 1"
                  class="preview__follow-latest" type="button" @click="followNewest">
                  {{ tt('imagegen.backToLatest', '回到最新') }}
                </button>
              </div>

              <section v-if="current.hasGenerationReference || current.generationReferenceStatus"
                class="preview__block">
                <h5>{{ tt('imagegen.generationReference', '生成参考图（参与生成）') }}</h5>
                <img v-if="currentGenerationReferenceUrl" class="preview__generation-reference"
                  :src="currentGenerationReferenceUrl" :alt="tt('imagegen.generationReference', '生成参考图（参与生成）')" />
                <p v-else-if="generationReferenceLoading" class="preview__source-note">{{ tt('common.loading', '加载中...') }}</p>
                <p v-else class="preview__source-note">{{ generationReferenceError || tt('imagegen.generationReferenceFailed', '生成参考图加载失败') }}</p>
                <p class="preview__source-note">{{ tt('imagegen.generationReferenceHint', '仅支持 1 张主体参考；参与生成，不代表来源对照。') }}</p>
              </section>

              <section v-if="current.sourceUrl" class="preview__block" tabindex="0"
                @paste="onComparisonPaste">
                <h5>{{ tt('imagegen.source', '来源') }}</h5>
                <p class="preview__source">
                  <a :href="current.sourceUrl" target="_blank" rel="noopener noreferrer">
                    {{ current.sourceTitle || current.sourceDomain || current.sourceUrl }}
                  </a>
                </p>
                <img v-if="currentComparisonUrl" class="preview__generation-reference"
                  :src="currentComparisonUrl" :alt="tt('imagegen.reference', '来源对照图')" />
                <p v-if="comparisonLoading" class="preview__source-note">{{ tt('common.loading', '加载中...') }}</p>
                <p v-else-if="comparisonError" class="preview__source-note">{{ comparisonError }}</p>
                <p class="preview__source-note">
                  <template v-if="current.hasComparisonImage">{{ tt('imagegen.referenceSaved', '来源对照图已保存副本，仅用于对比') }}</template>
                  <template v-else-if="current.comparisonStatus === 'pending'">{{ tt('imagegen.sourceImporting', '对照图导入中') }}</template>
                  <template v-else-if="current.comparisonStatus === 'failed'">{{ tt('imagegen.sourceFailed', '对照图未导入，可手动上传') }}</template>
                  <template v-else>{{ tt('imagegen.sourceOnly', '仅保存来源链接') }}</template>
                </p>
                <p class="preview__source-note">{{ tt('imagegen.sourcePasteHint', '支持直接按 Ctrl+V / ⌘V 粘贴来源对照图截图或图片。') }}</p>
                <div v-if="!current.hasComparisonImage" class="preview__source-upload">
                  <input ref="comparisonUploadInput" type="file" accept="image/jpeg,image/png,image/webp"
                    hidden @change="onComparisonUpload" />
                  <button class="preview__reuse" type="button" @click="comparisonUploadInput?.click()">
                    <PhImage :size="14" /> {{ tt('imagegen.sourceUpload', '上传来源对照图') }}
                  </button>
                </div>
              </section>

              <section v-else class="preview__block" tabindex="0"
                @paste="onComparisonPaste">
                <h5>{{ tt('imagegen.reference', '来源对照图') }}</h5>
                <img v-if="currentComparisonUrl" class="preview__generation-reference"
                  :src="currentComparisonUrl" :alt="tt('imagegen.reference', '来源对照图')" />
                <p v-if="comparisonLoading" class="preview__source-note">{{ tt('common.loading', '加载中...') }}</p>
                <p v-else-if="comparisonError" class="preview__source-note">{{ comparisonError }}</p>
                <template v-if="!current.hasComparisonImage">
                  <p class="preview__source-note">
                    {{ tt('imagegen.referenceFallbackHint', '未提供来源，仍可补传来源对照图用于对比。') }}
                  </p>
                  <p class="preview__source-note">{{ tt('imagegen.sourcePasteHint', '支持直接按 Ctrl+V / ⌘V 粘贴来源对照图截图或图片。') }}</p>
                  <div class="preview__source-upload">
                    <input ref="comparisonUploadInput" type="file" accept="image/jpeg,image/png,image/webp"
                      hidden @change="onComparisonUpload" />
                    <button class="preview__reuse" type="button" @click="comparisonUploadInput?.click()">
                      <PhImage :size="14" /> {{ tt('imagegen.sourceUpload', '上传来源对照图') }}
                    </button>
                  </div>
                </template>
              </section>

              <section class="preview__block">
                <h5>{{ tt('imagegen.prompt', '提示词') }}</h5>
                <p class="preview__text">{{ detailLoading ? tt('common.loading', '加载中...') : (detail?.prompt || tt('imagegen.noPrompt', '（空）')) }}</p>
                <button class="preview__copy" type="button" :disabled="!detail?.prompt"
                  :title="tt('imagegen.copyFullPrompt', '复制完整提示词')"
                  @click="copyText(detail?.prompt)">
                  <PhCopy :size="13" /> {{ tt('imagegen.copy', '复制') }}
                </button>
              </section>

              <section v-if="detail?.negativePrompt" class="preview__block">
                <h5>{{ tt('imagegen.negativePrompt', '负向提示词') }}</h5>
                <p class="preview__text preview__text--muted">{{ detail.negativePrompt }}</p>
                <button class="preview__copy" type="button"
                  @click="copyText(detail.negativePrompt)">
                  <PhCopy :size="13" /> {{ tt('imagegen.copy', '复制') }}
                </button>
              </section>

              <dl class="preview__meta">
                <div class="preview__meta-wide"><dt>{{ tt('imagegen.modelId', '模型') }}</dt><dd class="mono">{{ current.modelId }}</dd></div>
                <div><dt>{{ tt('imagegen.seed', '种子') }}</dt><dd>{{ current.seed ?? tt('imagegen.seedAuto', '自动') }}</dd></div>
                <div><dt>{{ tt('imagegen.scheduler', '采样器') }}</dt><dd>{{ current.scheduler || '—' }}</dd></div>
                <div><dt>{{ tt('imagegen.baseModelId', '基模') }}</dt><dd>{{ taskModelName(current) }}</dd></div>
                <div><dt>{{ tt('imagegen.variantId', '变体') }}</dt><dd>{{ variantLabel(current.variantId) }}</dd></div>
                <div v-if="current.adapterArtifactId"><dt>LoRA</dt><dd>{{ adapterLabel(current.adapterArtifactId) }}</dd></div>
                <div><dt>{{ tt('imagegen.finishedAt', '完成时间') }}</dt><dd>{{ timeLabel(current.finishedAt) }}</dd></div>
                <div><dt>{{ tt('imagegen.taskId', '任务 ID') }}</dt>
                  <dd class="mono">{{ current.id }}
                    <button class="preview__copy preview__copy--inline" type="button"
                      :title="tt('imagegen.copy', '复制')" @click="copyText(current.id)">
                      <PhCopy :size="12" />
                    </button>
                  </dd>
                </div>
              </dl>

              <section v-if="current.errorCode || current.errorMessage" class="preview__error">
                <h5>{{ tt('imagegen.failureReason', '失败原因') }}</h5>
                <p class="mono">{{ current.errorCode || 'ERROR' }}</p>
                <p>{{ current.errorMessage || tt('imagegen.unknownError', '未提供详细原因') }}</p>
              </section>
            </aside>
          </div>
          <div v-else class="preview__empty">{{ tt('imagegen.noPreview', '暂无可预览图像') }}</div>
        </div>
      </section>
    </div>
  </Teleport>
</template>

<style scoped>
.preview-root { position: fixed; inset: 0; z-index: 1100; pointer-events: none; }
.preview-overlay { position: absolute; inset: 0; background: var(--overlay); pointer-events: auto; }
.preview-dialog { position: fixed; z-index: 1; display: flex; flex-direction: column; min-width: 0; min-height: 0; overflow: hidden; background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); box-shadow: var(--shadow-lg); outline: none; pointer-events: auto; }
.preview-dialog--maximized { inset: 12px; width: auto; height: auto; }
.preview-dialog--minimized { right: 24px; bottom: 24px; left: auto; top: auto; width: min(440px, calc(100vw - 32px)); height: 48px; }
.preview-dialog__header { flex: none; height: 48px; display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); padding: 0 8px 0 16px; border-bottom: 1px solid var(--border); background: var(--bg-elevated); cursor: move; user-select: none; touch-action: none; }
.preview-dialog--maximized .preview-dialog__header { cursor: default; }
.preview-dialog--minimized .preview-dialog__header { border-bottom: 0; cursor: default; }
.preview-dialog.is-dragging .preview-dialog__header { cursor: grabbing; }
.preview-dialog__title { min-width: 0; display: flex; align-items: center; gap: var(--space-2); color: var(--text-primary); font-size: var(--fs-h3); font-weight: var(--fw-semibold); }
.preview-dialog__title > span:first-child { flex: none; }
.preview-dialog__meta { min-width: 0; color: var(--text-tertiary); font-size: var(--fs-small); font-weight: var(--fw-normal); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.preview-dialog__controls { flex: none; display: flex; align-items: center; gap: 2px; }
.preview-dialog__controls button { width: 30px; height: 30px; display: inline-flex; align-items: center; justify-content: center; border: 0; border-radius: var(--radius-sm); background: transparent; color: var(--text-secondary); cursor: pointer; }
.preview-dialog__controls button:hover { background: var(--bg-hover); color: var(--text-primary); }
.preview-dialog__body { flex: 1; min-height: 0; padding: var(--space-3); overflow: hidden; }
.preview { height: 100%; display: grid; grid-template-columns: minmax(0, 1fr) 340px; gap: var(--space-4); min-height: 0; }
.preview__stage { position: relative; min-width: 0; min-height: 0; display: flex; border-radius: var(--radius-md); background: var(--bg-base); overflow: hidden; }
.preview__status { flex: 1; min-height: 0; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: var(--space-2); padding: var(--space-5); text-align: center; color: var(--text-secondary); }
.preview__status-icon { color: var(--color-primary); }
.preview__status h4 { margin: 0; color: var(--text-primary); font-size: var(--fs-h3); }
.preview__status p { margin: 0; font-size: var(--fs-small); }
.preview__status-hint { max-width: 360px; color: var(--text-tertiary); }
.preview__status-progress { width: min(280px, 80%); height: 6px; overflow: hidden; border-radius: 999px; background: var(--bg-muted); }
.preview__status-progress i { display: block; width: 0; height: 100%; border-radius: inherit; background: var(--color-primary); transition: width var(--transition-fast); }
.preview__status-progress-text { color: var(--text-secondary); font-variant-numeric: tabular-nums; }
.preview__mode-tabs { position: absolute; top: var(--space-3); left: 50%; transform: translateX(-50%); z-index: 4; display: inline-flex; align-items: center; gap: 2px; padding: 2px; border: 1px solid color-mix(in srgb, var(--border) 80%, transparent); border-radius: var(--radius-sm); background: color-mix(in srgb, var(--bg-elevated) 88%, transparent); backdrop-filter: blur(6px); }
.preview__mode-tabs button { display: inline-flex; align-items: center; gap: 4px; appearance: none; border: 0; border-radius: calc(var(--radius-sm) - 2px); background: transparent; color: var(--text-secondary); font: inherit; font-size: var(--fs-caption); padding: 4px 9px; cursor: pointer; white-space: nowrap; }
.preview__mode-tabs button.is-on { background: var(--bg-surface); color: var(--color-primary); box-shadow: var(--shadow-sm); }
.preview__mode-tabs button:disabled { color: var(--text-tertiary); cursor: not-allowed; }
.preview__tab-count { min-width: 16px; padding: 0 4px; border-radius: 999px; background: var(--color-primary-soft); color: var(--color-primary); font-size: 10px; line-height: 16px; text-align: center; }
.preview__progress-panel { display: flex; flex-direction: column; gap: 5px; padding: var(--space-2) var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-base); }
.preview__progress-head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.preview__progress-head strong { color: var(--color-primary); font-variant-numeric: tabular-nums; }
.preview__progress-bar { height: 6px; overflow: hidden; border-radius: 999px; background: var(--bg-muted); }
.preview__progress-bar i { display: block; height: 100%; border-radius: inherit; background: var(--color-primary); transition: width var(--transition-fast); }
.preview__progress-panel p { margin: 0; color: var(--text-tertiary); font-size: var(--fs-caption); font-variant-numeric: tabular-nums; }
.preview__snapshot-ready { margin-inline-start: auto; color: var(--color-success); }
.preview__follow-latest { margin-inline-start: auto; border: 0; background: transparent; color: var(--color-primary); font: inherit; font-size: var(--fs-caption); cursor: pointer; padding: 0; }
.preview__follow-latest:hover { text-decoration: underline; }
.preview__snapshots { position: absolute; left: var(--space-3); bottom: var(--space-3); z-index: 3; display: flex; gap: 4px; max-width: calc(100% - 160px); overflow-x: auto; padding: 4px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: color-mix(in srgb, var(--bg-elevated) 92%, transparent); }
.preview__snapshots button { position: relative; flex: 0 0 auto; width: 46px; height: 46px; padding: 0; border: 1px solid var(--border); border-radius: var(--radius-sm); overflow: hidden; background: var(--bg-base); cursor: pointer; }
.preview__snapshots button.is-on { border-color: var(--color-primary); box-shadow: 0 0 0 1px var(--color-primary); }
.preview__snapshots img { width: 100%; height: 100%; object-fit: cover; display: block; }
.preview__snapshots span { position: absolute; right: 2px; bottom: 2px; padding: 0 3px; border-radius: 999px; background: color-mix(in srgb, var(--bg-base) 82%, transparent); color: var(--text-primary); font-size: 9px; }
.preview__snapshot-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; padding: var(--space-2) var(--space-3); border-radius: var(--radius-sm); background: var(--color-primary-soft); color: var(--text-secondary); font-size: var(--fs-small); }
.preview__snapshot-meta strong { color: var(--color-primary); }
.preview__viewport { flex: 1; position: relative; min-width: 0; min-height: 0; overflow: hidden; cursor: default; touch-action: none; }
.preview__viewport.is-pannable { cursor: grab; }
.preview__viewport.is-panning { cursor: grabbing; }
.preview__image { position: absolute; left: 50%; top: 50%; max-width: none; object-fit: contain; user-select: none; pointer-events: none; }
.preview__nav { position: absolute; top: 50%; transform: translateY(-50%); z-index: 2; width: 38px; height: 38px; display: inline-flex; align-items: center; justify-content: center; border: 1px solid var(--border); border-radius: 50%; background: color-mix(in srgb, var(--bg-elevated) 88%, transparent); color: var(--text-primary); box-shadow: var(--shadow-md); cursor: pointer; }
.preview__nav:hover:not(:disabled) { border-color: var(--color-primary); color: var(--color-primary); }
.preview__nav:disabled { opacity: 0.35; cursor: not-allowed; }
.preview__nav--prev { left: var(--space-3); }
.preview__nav--next { right: var(--space-3); }
.preview__counter { position: absolute; top: var(--space-3); left: var(--space-3); z-index: 2; padding: 3px 8px; border-radius: 999px; background: color-mix(in srgb, var(--bg-base) 78%, transparent); color: var(--text-secondary); font-size: var(--fs-small); }
.preview__zoom { position: absolute; right: var(--space-3); bottom: var(--space-3); z-index: 2; display: inline-flex; align-items: center; gap: 2px; padding: 2px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: color-mix(in srgb, var(--bg-elevated) 90%, transparent); }
.preview__zoom button { width: 32px; height: 32px; display: inline-flex; align-items: center; justify-content: center; border: 0; border-radius: 2px; background: transparent; color: var(--text-secondary); cursor: pointer; }
.preview__zoom button:hover { background: var(--bg-hover); color: var(--text-primary); }
.preview__zoom-value { min-width: 42px; text-align: center; color: var(--text-secondary); font-size: var(--fs-small); font-variant-numeric: tabular-nums; }
.preview__compare { flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: var(--space-3); padding: var(--space-4); min-height: 0; }
.preview__source-stage { flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: var(--space-2); padding: var(--space-4); min-height: 0; }
.preview__source-stage .preview__compare-stage { flex: 1; }
.preview__compare-stage { position: relative; width: 100%; flex: 1; min-height: 0; overflow: hidden; border-radius: var(--radius-sm); background: var(--bg-base); }
.preview__compare-image { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: contain; user-select: none; pointer-events: none; }
.preview__compare-generated { position: absolute; inset: 0; }
.preview__compare-label { position: absolute; top: var(--space-2); z-index: 2; padding: 2px 7px; border-radius: 999px; background: color-mix(in srgb, var(--bg-base) 82%, transparent); color: var(--text-secondary); font-size: var(--fs-caption); }
.preview__compare-label.is-reference { left: var(--space-2); }
.preview__compare-label.is-generated { right: var(--space-2); }
.preview__compare-range { width: min(520px, 90%); accent-color: var(--color-primary); }
.preview__source { margin: 0; overflow-wrap: anywhere; }
.preview__source a { color: var(--color-primary); text-decoration: none; }
.preview__source a:hover { text-decoration: underline; }
.preview__source-note { margin: 4px 0 0; color: var(--text-tertiary); font-size: var(--fs-caption); }
.preview__source-upload { margin-top: var(--space-2); }
.preview__generation-reference { display: block; width: 100%; max-height: 220px; object-fit: contain; margin-bottom: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-base); }
.preview__details { min-height: 0; height: 100%; overflow-y: auto; padding-right: 2px; display: flex; flex-direction: column; gap: var(--space-3); }
.preview__heading { display: flex; align-items: flex-start; justify-content: space-between; gap: var(--space-2); }
.preview__heading-actions { flex: none; display: flex; align-items: center; gap: 6px; }
.preview__reuse { display: inline-flex; align-items: center; gap: 4px; min-height: 32px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-base); color: var(--text-secondary); font: inherit; font-size: var(--fs-caption); padding: 4px 7px; cursor: pointer; white-space: nowrap; }
.preview__icon-btn { width: 32px; height: 32px; display: inline-flex; align-items: center; justify-content: center; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-base); color: var(--text-secondary); text-decoration: none; cursor: pointer; }
.preview__icon-btn:hover { border-color: var(--color-primary); color: var(--color-primary); background: var(--color-primary-soft); }
.preview__icon-btn.is-favorite { border-color: var(--color-warning); color: var(--color-warning); background: var(--color-warning-soft); }
.preview__regenerate-icon { position: relative; display: inline-flex; align-items: center; justify-content: center; }
.preview__regenerate-icon > span { position: absolute; right: -5px; bottom: -4px; min-width: 10px; height: 10px; display: inline-flex; align-items: center; justify-content: center; border-radius: 999px; background: var(--color-primary); color: #fff; font-size: 8px; font-weight: var(--fw-bold); line-height: 1; }
.preview__reuse:hover { border-color: var(--color-primary); color: var(--color-primary); background: var(--color-primary-soft); }
.preview__model { margin: 0; color: var(--text-primary); font-size: var(--fs-h3); overflow-wrap: anywhere; }
.preview__sub { margin: 4px 0 0; color: var(--text-tertiary); font-size: var(--fs-small); }
.preview__times { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-2); padding: var(--space-2) var(--space-3); border-radius: var(--radius-sm); background: var(--bg-base); }
.preview__times div { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; min-width: 0; color: var(--text-tertiary); font-size: var(--fs-small); }
.preview__times strong { display: block; width: 100%; margin-top: 2px; color: var(--text-secondary); font-size: var(--fs-small); font-weight: var(--fw-medium); }
.preview__block { border-top: 1px solid var(--border); padding-top: var(--space-3); position: relative; }
.preview__block h5, .preview__error h5 { margin: 0 0 var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.preview__text { margin: 0; max-height: 180px; overflow-y: auto; padding: var(--space-2) var(--space-3); border-radius: var(--radius-sm); background: var(--bg-base); color: var(--text-primary); font-size: var(--fs-small); line-height: 1.6; white-space: pre-wrap; overflow-wrap: anywhere; }
.preview__text--muted { color: var(--text-secondary); }
.preview__copy { margin-top: var(--space-2); min-height: 32px; display: inline-flex; align-items: center; gap: 4px; border: 0; background: transparent; color: var(--color-primary); font: inherit; font-size: var(--fs-small); cursor: pointer; padding: 0; }
.preview__copy:disabled { color: var(--text-tertiary); cursor: not-allowed; }
.preview__copy--inline { margin: 0 0 0 4px; vertical-align: middle; }
.preview__meta { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-2) var(--space-3); margin: 0; padding-top: var(--space-3); border-top: 1px solid var(--border); }
.preview__meta div { min-width: 0; }
.preview__meta-wide { grid-column: 1 / -1; }
.preview__meta dt { color: var(--text-tertiary); font-size: 11px; }
.preview__meta dd { margin: 2px 0 0; color: var(--text-secondary); font-size: var(--fs-small); overflow-wrap: anywhere; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 11px !important; }
.preview__error { border-top: 1px solid var(--border); padding-top: var(--space-3); color: var(--color-danger); }
.preview__error p { margin: 0 0 4px; font-size: var(--fs-small); white-space: pre-wrap; overflow-wrap: anywhere; }
.preview__loading { margin: 0; color: var(--text-tertiary); font-size: var(--fs-small); }
.preview__empty { min-height: 240px; display: flex; align-items: center; justify-content: center; color: var(--text-tertiary); }
@media (max-width: 900px) {
  .preview-dialog__body { overflow-y: auto; }
  .preview { height: auto; grid-template-columns: 1fr; }
  .preview__stage { min-height: 46vh; }
  .preview__details { height: auto; overflow: visible; }
}
</style>
