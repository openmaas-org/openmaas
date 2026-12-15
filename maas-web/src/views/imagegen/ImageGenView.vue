<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * ImageGenView 图像生成 —— 提交、队列轮询、预览与取消（ADR-0018/0019）。
 *
 * 页面不直接读 MinIO：成功后带 JWT 从 serving `/imagegen/tasks/{id}/image`
 * 拉取 PNG Blob，使用 object URL 预览；轮询在存在非终态任务时加速。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  PhArrowLeft,
  PhArrowLineDown,
  PhArrowCounterClockwise,
  PhArrowsClockwise,
  PhCheckCircle,
  PhClock,
  PhCopy,
  PhCube,
  PhEye,
  PhEyeSlash,
  PhHourglass,
  PhImage,
  PhInfo,
  PhListBullets,
  PhPaperPlaneTilt,
  PhPencilSimple,
  PhStar,
  PhRepeat,
  PhSlidersHorizontal,
  PhSparkle,
  PhSpinnerGap,
  PhSquaresFour,
  PhStack,
  PhTimer,
  PhTrash,
  PhWarningCircle,
  PhX,
  PhXCircle
} from '@phosphor-icons/vue'
import {
  ConfirmDialog,
  DataTable,
  ErrorState,
  PageHeader,
  PaginationBar,
  StatusTag
} from '@/components/common'
import ImageGenPreview from '@/components/imagegen/ImageGenPreview.vue'
import { listModelServices, type ModelService } from '@/api/modelServices'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { usePageSize } from '@/composables/usePageSize'
import { useResourceList } from '@/composables/useResourceList'
import { useToast } from '@/composables/useToast'
import { listArtifacts, type Artifact } from '@/api/artifacts'
import { getBaseModel, listBaseModels, listModelVariants } from '@/api/baseModels'
import type { BaseModel, ModelAssetVariant } from '@/api/types'
import {
  cancelImageGenTask,
  createImageGenTask,
  createImageGenTaskWithReference,
  deleteImageGenTask,
  deleteImageGenTasks,
  fetchImageGenImage,
  fetchImageGenSnapshotImage,
  getImageGenQueueStatus,
  getImageGenTask,
  hideImageGenTask,
  hideImageGenTasks,
  listImageGenTasks,
  listImageGenWorkers,
  retryImageGenTask,
  unhideImageGenTask,
  unloadImageGenWorker,
  uploadImageGenComparison,
  type CreateImageGenBody,
  type ImageGenQueueStatus,
  type ImageGenStatus,
  type ImageGenTask,
  type ImageGenTaskScope,
  type ImageGenWorkerView
} from '@/api/imagegen'
import type { ColumnDef } from '@/types/ui'
import { copyText as copyToClipboard } from '@/utils/clipboard'
import { tt } from '@/utils/i18nText'
import { serviceDisplayName } from '@/utils/modelServiceMeta'
import { newIdempotencyKey } from '@/utils/id'

const props = defineProps<{ serviceId?: string }>()
const route = useRoute()
const router = useRouter()
const toast = useToast()
const fromPlayground = computed(() => Boolean(props.serviceId) || route.query.from === 'playground')
const service = ref<ModelService | null>(null)

const rows = ref<ImageGenTask[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('imagegen', 10)
const PAGE_SIZES = [10, 20]
if (!PAGE_SIZES.includes(size.value)) size.value = 10
const loading = ref(false)
const failed = ref(false)
const status = ref<string | number | null>(null)
const queue = ref<ImageGenQueueStatus | null>(null)
const workers = ref<ImageGenWorkerView[]>([])
const releasingVram = ref(false)
const loadedWorkers = computed(() => workers.value.filter((worker) => worker.loaded))
const releasableWorkers = computed(() => loadedWorkers.value.filter((worker) => !worker.busy))
const scope = ref<ImageGenTaskScope>('recent')
type TaskViewMode = 'cards' | 'list'
const viewMode = ref<TaskViewMode>(readViewMode())
const TERMINAL_STATUSES: string[] = ['succeeded', 'failed', 'cancelled']

/** 读取卡片/列表偏好；异常值回退卡片。 */
function readViewMode(): TaskViewMode {
  return localStorage.getItem('maas.imagegen.viewMode') === 'list' ? 'list' : 'cards'
}

/** 保存卡片/列表偏好。 */
function setViewMode(mode: TaskViewMode): void {
  viewMode.value = mode
  selected.value = []
  localStorage.setItem('maas.imagegen.viewMode', mode)
}

const scopeOptions: Array<{ label: string; value: ImageGenTaskScope }> = [
  { label: tt('imagegen.scopeActive', '活跃'), value: 'active' },
  { label: tt('imagegen.scopeRecent', '最近 7 天'), value: 'recent' },
  { label: tt('imagegen.scopeAll', '全部历史'), value: 'all' },
  { label: tt('imagegen.scopeHidden', '已隐藏'), value: 'hidden' },
  { label: tt('imagegen.scopeFavorite', '收藏'), value: 'favorite' }
]

const form = ref<CreateImageGenBody>({
  modelId: '',
  baseModelUri: '',
  baseDigest: '',
  prompt: '',
  negativePrompt: '',
  width: 1024,
  height: 1024,
  steps: 30,
  cfg: 7,
  scheduler: 'dpmpp-2m-karras',
  snapshotEnabled: false,
  snapshotIntervalSteps: undefined,
  snapshotMaxCount: 12,
  sourceUrl: ''
})
const sourceFile = ref<File | null>(null)
const sourcePreviewUrl = ref('')
const sourceInput = ref<HTMLInputElement | null>(null)
const generationReferenceFile = ref<File | null>(null)
const generationReferencePreviewUrl = ref('')
const generationReferenceInput = ref<HTMLInputElement | null>(null)
const referenceTab = ref<'subject' | 'source'>('subject')
const PROMPT_CACHE_KEY = 'maas.imagegen.promptCache'
const formPanel = ref<HTMLElement | null>(null)
const promptInput = ref<HTMLTextAreaElement | null>(null)
let promptCacheTimer: ReturnType<typeof setTimeout> | undefined

/** 恢复提示词/负向提示词缓存。 */
function restorePromptCache(): void {
  try {
    const raw = localStorage.getItem(PROMPT_CACHE_KEY)
    if (!raw) return
    const data = JSON.parse(raw) as { prompt?: unknown; negativePrompt?: unknown }
    if (typeof data.prompt === 'string') form.value.prompt = data.prompt
    if (typeof data.negativePrompt === 'string') form.value.negativePrompt = data.negativePrompt
  } catch {
    // 本地缓存损坏时忽略
  }
}

/** 保存提示词/负向提示词（短防抖）。 */
function savePromptCache(): void {
  if (promptCacheTimer) clearTimeout(promptCacheTimer)
  promptCacheTimer = setTimeout(() => {
    try {
      localStorage.setItem(PROMPT_CACHE_KEY, JSON.stringify({
        prompt: form.value.prompt,
        negativePrompt: form.value.negativePrompt || ''
      }))
    } catch {
      // 存储不可用时忽略
    }
  }, 200)
}

watch(() => [form.value.prompt, form.value.negativePrompt], savePromptCache)

/** 校验并接收来源对照图（文件选择与剪贴板共用）。 */
function acceptSourceFile(file: File): void {
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
    toast.error(tt('imagegen.sourceTypeInvalid', '仅支持 JPEG/PNG/WebP 来源对照图'))
    return
  }
  if (file.size > 20 * 1024 * 1024) {
    toast.error(tt('imagegen.sourceTooLarge', '来源对照图不能超过 20 MiB'))
    return
  }
  clearSourceFile()
  sourceFile.value = file
  sourcePreviewUrl.value = URL.createObjectURL(file)
}

/** 选择来源对照图：先做前端体积/类型预检，最终由服务端解码校验。 */
function onSourceFileChange(event: Event): void {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (file) acceptSourceFile(file)
}

/** 从剪贴板粘贴截图/图片；只拦截图片内容，普通文本粘贴保持原行为。 */
function onSourcePaste(event: ClipboardEvent): void {
  const items = Array.from(event.clipboardData?.items ?? [])
  const imageItem = items.find((item) => item.type.startsWith('image/'))
  if (!imageItem) return
  const file = imageItem.getAsFile()
  if (!file) return
  event.preventDefault()
  const normalized = file.type ? file : new File([file], 'clipboard.png', { type: 'image/png' })
  acceptSourceFile(normalized)
  toast.success(tt('imagegen.sourcePasted', '已从剪贴板粘贴来源对照图'))
}

/** 清理已选来源对照图及预览 URL。 */
function clearSourceFile(): void {
  if (sourcePreviewUrl.value) URL.revokeObjectURL(sourcePreviewUrl.value)
  sourcePreviewUrl.value = ''
  sourceFile.value = null
}

/** 清理已选生成参考图及预览 URL。 */
function clearGenerationReference(): void {
  if (generationReferencePreviewUrl.value) {
    URL.revokeObjectURL(generationReferencePreviewUrl.value)
  }
  generationReferencePreviewUrl.value = ''
  generationReferenceFile.value = null
}

/** 读取图片尺寸；同时验证文件确实可解码。 */
async function readImageDimensions(file: File): Promise<{ width: number; height: number } | null> {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(file)
    const img = new Image()
    img.onload = () => {
      const size = img.naturalWidth > 0 && img.naturalHeight > 0
        ? { width: img.naturalWidth, height: img.naturalHeight }
        : null
      URL.revokeObjectURL(url)
      resolve(size)
    }
    img.onerror = () => {
      URL.revokeObjectURL(url)
      resolve(null)
    }
    img.src = url
  })
}

/** 校验并接收生成参考图；不合规的图片提示，不清空已有选择。 */
async function acceptGenerationReference(file: File): Promise<boolean> {
  if (!generationReferenceFeatureReady.value) {
    toast.info(tt('imagegen.generationReferenceUnavailable',
      '当前环境未启用生成参考图'))
    return false
  }
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
    toast.error(tt('imagegen.generationReferenceTypeInvalid', '仅支持 JPEG/PNG/WebP 生成参考图'))
    return false
  }
  if (file.size > 20 * 1024 * 1024) {
    toast.error(tt('imagegen.generationReferenceTooLarge', '生成参考图不能超过 20 MiB'))
    return false
  }
  if (!await readImageDimensions(file)) {
    toast.error(tt('imagegen.generationReferenceInvalidImage', '无法读取该图片，请更换参考图'))
    return false
  }
  clearGenerationReference()
  generationReferenceFile.value = file
  generationReferencePreviewUrl.value = URL.createObjectURL(file)
  if (!generationReferenceModelSupported.value) {
    toast.info(tt('imagegen.generationReferenceUnavailable',
      '当前模型不支持生成参考图，请切换至 Qwen-Image-2.1-Turbo'))
  }
  return true
}

/** 选择生成参考图。 */
function onGenerationFileChange(event: Event): void {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (file) void acceptGenerationReference(file)
}

/** 拖拽生成参考图。 */
function onGenerationDrop(event: DragEvent): void {
  const file = event.dataTransfer?.files?.[0]
  if (file) void acceptGenerationReference(file)
}

/** 从剪贴板粘贴生成参考图。 */
async function onGenerationPaste(event: ClipboardEvent): Promise<void> {
  if (referenceTab.value !== 'subject') return
  const item = Array.from(event.clipboardData?.items ?? [])
    .find((entry) => entry.type.startsWith('image/'))
  if (!item) return
  const file = item.getAsFile()
  if (!file) return
  event.preventDefault()
  const accepted = await acceptGenerationReference(
    file.type ? file : new File([file], 'generation-reference.png', { type: 'image/png' }))
  if (accepted) toast.success(tt('imagegen.generationReferencePasted', '已粘贴生成参考图'))
}

/** 当前环境/worker 是否具备生成参考图能力。 */
const generationReferenceFeatureReady = computed(() =>
  Boolean(queue.value?.generationReferenceEnabled))

/** 当前模型是否在生成参考图白名单。 */
const generationReferenceModelSupported = computed(() => Boolean(
  queue.value?.generationReferenceModels.includes(form.value.modelId)))

/** 当前模型和环境是否可以提交主体参考。 */
const generationReferenceSupported = computed(() => Boolean(
  generationReferenceFeatureReady.value && generationReferenceModelSupported.value))

/** 参考图存在但当前模型/环境不可提交；尺寸仍由通用 worker 能力校验。 */
const generationReferenceSubmitBlocked = computed(() => Boolean(
  generationReferenceFile.value && !generationReferenceSupported.value))

/** 模型/环境变化时保留已选图片，只提示当前不可用。 */
watch(generationReferenceSupported, (supported) => {
  if (!supported && generationReferenceFile.value) {
    toast.info(tt('imagegen.generationReferenceUnavailable',
      '当前模型或环境不支持生成参考图；图片已保留，切换支持模型后可继续'))
  }
})

/** 选择已验证的 Qwen 图像模型，保留当前参考图。 */
function switchToReferenceModel(): void {
  const target = baseModels.value.find((model) => {
    const name = `${model.name || ''} ${model.sourceRepoId || ''}`.toLowerCase()
    return name.includes('qwen') && name.includes('image') && name.includes('2.1')
  })
  if (!target) {
    toast.error(tt('imagegen.generationReferenceModelMissing',
      '没有找到可用的 Qwen-Image-2.1 模型'))
    return
  }
  selectedBaseId.value = target.id
  void onBaseChange()
}

const submitting = ref(false)
const assetsLoading = ref(false)
const baseModels = ref<BaseModel[]>([])
const baseVariants = ref<ModelAssetVariant[]>([])
const loras = ref<Artifact[]>([])
const selectedBaseId = ref('')
const selectedVariantId = ref('')
const selectedLoraId = ref('')
const selectedBaseName = ref('')
const selectedVariantName = ref('')
const VARIANT_NAME_KEY = 'maas.imagegen.variantNames'
const ADAPTER_NAME_KEY = 'maas.imagegen.adapterNames'
const variantNames = ref<Record<string, string>>(readNameCache(VARIANT_NAME_KEY))
const adapterNames = ref<Record<string, string>>(readNameCache(ADAPTER_NAME_KEY))

/** 读取本地名称缓存；仅用于历史任务的可读展示。 */
function readNameCache(key: string): Record<string, string> {
  try {
    const raw = localStorage.getItem(key)
    return raw ? JSON.parse(raw) as Record<string, string> : {}
  } catch {
    return {}
  }
}

/** 记住模型/变体名称，避免任务卡只显示数字 ID。 */
function rememberNames(key: string, target: Record<string, string>,
                      values: Record<string, string>): void {
  Object.assign(target, values)
  try {
    localStorage.setItem(key, JSON.stringify(target))
  } catch {
    // localStorage 满或禁用时忽略
  }
}

/** 变体 ID → 可读名称。 */
function variantName(value?: string): string {
  if (!value) return ''
  return variantNames.value[value] || ''
}

/** LoRA 制品 ID → 可读名称。 */
function adapterName(value?: string): string {
  if (!value) return ''
  return adapterNames.value[value] || ''
}

const selectedBaseModel = computed(() =>
  baseModels.value.find((model) => model.id === selectedBaseId.value))

interface SizePreset {
  key: string
  label: string
  width: number
  height: number
}

const ratioOptions = [
  { key: '1:1', label: '1:1' },
  { key: '3:4', label: tt('imagegen.ratioPortrait', '3:4 纵向') },
  { key: '4:3', label: tt('imagegen.ratioLandscape', '4:3 横向') },
  { key: '9:16', label: tt('imagegen.ratioVertical', '9:16 竖向') },
  { key: '16:9', label: tt('imagegen.ratioWide', '16:9 横向') }
]

const sizePresets: Record<string, SizePreset[]> = {
  '1:1': [
    { key: '1:1-512', label: '512²', width: 512, height: 512 },
    { key: '1:1-768', label: '768²', width: 768, height: 768 },
    { key: '1:1-1024', label: '1024²', width: 1024, height: 1024 },
    { key: '1:1-1536', label: '1536²', width: 1536, height: 1536 },
    { key: '1:1-2048', label: '2048²', width: 2048, height: 2048 }
  ],
  '3:4': [
    { key: '3:4-576', label: '576×768', width: 576, height: 768 },
    { key: '3:4-768', label: '768×1024', width: 768, height: 1024 },
    { key: '3:4-1152', label: '1152×1536', width: 1152, height: 1536 }
  ],
  '4:3': [
    { key: '4:3-768', label: '768×576', width: 768, height: 576 },
    { key: '4:3-1024', label: '1024×768', width: 1024, height: 768 },
    { key: '4:3-1536', label: '1536×1152', width: 1536, height: 1152 }
  ],
  '9:16': [
    { key: '9:16-576', label: '576×1024', width: 576, height: 1024 },
    { key: '9:16-864', label: '864×1536', width: 864, height: 1536 }
  ],
  '16:9': [
    { key: '16:9-1024', label: '1024×576', width: 1024, height: 576 },
    { key: '16:9-1536', label: '1536×864', width: 1536, height: 864 }
  ]
}
const selectedRatio = ref('1:1')
const currentSizeOptions = computed(() => sizePresets[selectedRatio.value] || sizePresets['1:1'])

const qwenSelected = computed(() =>
  Boolean(selectedBaseModel.value)
  && pipelineClass(selectedBaseModel.value!).toLowerCase().includes('qwenimage'))
const zImageSelected = computed(() =>
  Boolean(selectedBaseModel.value)
  && pipelineClass(selectedBaseModel.value!).toLowerCase().includes('zimage'))
const qwenTurboSelected = computed(() =>
  qwenSelected.value && /turbo|viggle/i.test(selectedBaseModel.value?.name || ''))

/** 常用步数按模型家族提供；只改步数，不碰尺寸。 */
const stepOptions = computed<number[]>(() => {
  if (zImageSelected.value) return [6, 10, 15, 20]
  if (qwenTurboSelected.value) return [4, 6, 8, 12]
  if (qwenSelected.value) return [20, 25, 30, 40]
  return [8, 20, 30, 40, 50]
})
const cfgOptions = [1, 2, 3, 4, 5, 7]

const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('imagegen.status.queued', '排队中'), value: 'queued' },
  { label: tt('imagegen.status.leased', '已分配'), value: 'leased' },
  { label: tt('imagegen.status.loading', '加载中'), value: 'loading' },
  { label: tt('imagegen.status.running', '生成中'), value: 'running' },
  { label: tt('imagegen.status.postprocessing', '后处理'), value: 'postprocessing' },
  { label: tt('imagegen.status.succeeded', '成功'), value: 'succeeded' },
  { label: tt('imagegen.status.failed', '失败'), value: 'failed' },
  { label: tt('imagegen.status.cancelled', '已取消'), value: 'cancelled' }
]

const columns: ColumnDef<ImageGenTask>[] = [
  { key: 'id', label: tt('imagegen.promptAndTask', '提示词 / 任务'), width: 235 },
  { key: 'status', label: tt('common.status', '状态'), width: 60, align: 'center' },
  { key: 'progress', label: tt('imagegen.progressOrDuration', '进度 / 耗时'), width: 86 },
  { key: 'modelId', label: tt('imagegen.modelAndParams', '模型 / 参数'), width: 92 },
  { key: 'createdAt', label: tt('imagegen.submittedAt', '提交时间'), width: 140 },
  { key: 'actions', label: tt('common.actions', '操作'), width: 208, fixed: 'right', align: 'right' }
]

/** 列表中可删除的选中任务。 */
const selectedDeletableIds = computed(() => rows.value
  .filter((task) => selected.value.map(String).includes(task.id) && canDelete(task))
  .map((task) => task.id))
const selectedHidableIds = computed(() => rows.value
  .filter((task) => selected.value.map(String).includes(task.id) && canHide(task))
  .map((task) => task.id))
const schedulerOptions = [
  { label: 'DPM++ 2M Karras', value: 'dpmpp-2m-karras' },
  { label: 'Euler', value: 'euler' },
  { label: 'Euler a', value: 'euler-a' },
  { label: 'DDIM', value: 'ddim' }
]

const imageUrls = ref<Record<string, string>>({})
const snapshotUrls = ref<Record<string, string>>({})
const loadedSnapshotIds = ref<Record<string, string>>({})
const preview = ref<{ visible: boolean; taskId: string; anchor: number }>({
  visible: false, taskId: '', anchor: 0
})
const previewTasks = ref<ImageGenTask[]>([])
const confirm = ref<{ visible: boolean; task: ImageGenTask | null }>({ visible: false, task: null })
const deleteConfirm = ref<{ visible: boolean; ids: string[] }>({ visible: false, ids: [] })
const retryConfirm = ref<{ visible: boolean; task: ImageGenTask | null }>({ visible: false, task: null })
const regenerateConfirm = ref<{ visible: boolean; task: ImageGenTask | null }>({ visible: false, task: null })
const thumbPreview = ref<{ task: ImageGenTask; left: number; top: number } | null>(null)
const promptBubble = ref<{ task: ImageGenTask; left: number; top: number } | null>(null)
const modelBubble = ref<{ task: ImageGenTask; left: number; top: number } | null>(null)
const promptEditorVisible = ref(false)
const promptDraft = ref('')
const selected = ref<Array<string | number>>([])

/** 空列表类型：无任务、筛选无结果、已隐藏为空。 */
const emptyState = computed(() => {
  if (scope.value === 'hidden') return 'hidden'
  if (scope.value === 'favorite') return 'favorite'
  if (status.value != null) return 'filtered'
  return 'empty'
})

/** 清除状态/范围筛选并回到最近任务。 */
function clearFilters(): void {
  status.value = null
  scope.value = 'recent'
  page.value = 1
  selected.value = []
  void fetchList()
}
const errorBubble = ref<{ task: ImageGenTask; left: number; top: number } | null>(null)
const errorPinned = ref(false)
const nowTick = ref(Date.now())
let nowTimer: ReturnType<typeof setInterval> | undefined
let errorCloseTimer: ReturnType<typeof setTimeout> | undefined
let lastSilent = false

/** 拉取已成功任务的 PNG（同一任务只拉一次）。 */
async function syncImages(items: ImageGenTask[]): Promise<void> {
  for (const task of items) {
    if (task.status !== 'succeeded' || imageUrls.value[task.id]) continue
    try {
      const blob = await fetchImageGenImage(task.id)
      const url = URL.createObjectURL(blob)
      if (imageUrls.value[task.id]) {
        URL.revokeObjectURL(url)
      } else {
        imageUrls.value = { ...imageUrls.value, [task.id]: url }
      }
    } catch {
      // 图片尚未可读时不阻塞列表；下一轮轮询会重试
    }
  }
}

/** 拉取活跃任务的最新过程快照；同一快照只拉一次。 */
async function syncSnapshots(items: ImageGenTask[]): Promise<void> {
  for (const task of items) {
    if (!task.latestSnapshotId || imageUrls.value[task.id]) continue
    const marker = `${task.id}:${task.latestSnapshotId}`
    if (loadedSnapshotIds.value[task.id] === marker) continue
    loadedSnapshotIds.value = { ...loadedSnapshotIds.value, [task.id]: marker }
    try {
      const blob = await fetchImageGenSnapshotImage(task.id, task.latestSnapshotId)
      const url = URL.createObjectURL(blob)
      const previous = snapshotUrls.value[task.id]
      if (previous) URL.revokeObjectURL(previous)
      snapshotUrls.value = { ...snapshotUrls.value, [task.id]: url }
    } catch {
      // 快照可能尚未写入完成，下一轮轮询重试
      delete loadedSnapshotIds.value[task.id]
    }
  }
}

const taskList = useResourceList<ImageGenTask>({
  namespace: 'imagegenTasks:v2',
  keyParts: () => `${page.value}|${size.value}|${status.value}|${scope.value}`,
  fetch: async () => {
    failed.value = false
    const [result, queueResult, workerResult] = await Promise.all([
      listImageGenTasks({
        page: page.value,
        size: size.value,
        status: (status.value as ImageGenStatus) || undefined,
        scope: scope.value
      }),
      getImageGenQueueStatus(),
      listImageGenWorkers().catch(() => [])
    ])
    queue.value = queueResult
    workers.value = workerResult
    return { items: result.items, total: result.total }
  },
  apply: (items, totalCount) => {
    rows.value = items
    total.value = totalCount
    void syncImages(items)
    void syncSnapshots(items)
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (value) => {
    loading.value = value
  },
  onError: (error) => {
    if (!lastSilent) {
      failed.value = true
      toast.error((error as Error).message)
    }
  }
})

async function fetchList(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await taskList.refresh(silent, manual)
}

/** 释放所有已加载 worker 的常驻模型显存。 */
async function releaseWorkerVram(): Promise<void> {
  const targets = releasableWorkers.value
  if (!targets.length) return
  const names = targets.map((worker) => worker.nodeId).join(', ')
  if (!window.confirm(tt('imagegen.releaseVramConfirm',
    '将卸载 {names} 上的图像模型并释放显存，确定继续？', { names }))) return
  releasingVram.value = true
  try {
    for (const worker of targets) {
      await unloadImageGenWorker(worker.nodeId)
    }
    toast.success(tt('imagegen.releaseVramSuccess', '已下发释放显存指令'))
    await fetchList(false, true)
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    releasingVram.value = false
  }
}

const hasTransitioning = computed(() =>
  rows.value.some((task) => !['succeeded', 'failed', 'cancelled'].includes(task.status))
)
useAutoRefresh({
  key: 'imagegen',
  fetch: (silent, manual) => fetchList(silent, manual),
  defaultInterval: 8,
  fastWhen: () => hasTransitioning.value,
  fastInterval: 2
})

function onFilter(): void {
  page.value = 1
  selected.value = []
  void fetchList()
}

/** 切换生命周期范围；活跃视图不保留终态状态筛选。 */
function onScope(next: ImageGenTaskScope): void {
  scope.value = next
  page.value = 1
  selected.value = []
  if (next === 'active' && status.value && TERMINAL_STATUSES.includes(String(status.value))) {
    status.value = null
  }
  void fetchList()
}

/** 切换每页条数：严格重置到第一页。 */
function onSizeChange(value: number): void {
  size.value = value
  page.value = 1
  selected.value = []
  void fetchList()
}

/** 关闭失败原因气泡。 */
function closeError(): void {
  if (errorCloseTimer) clearTimeout(errorCloseTimer)
  errorCloseTimer = undefined
  errorBubble.value = null
  errorPinned.value = false
}

function cancelCloseError(): void {
  if (errorCloseTimer) clearTimeout(errorCloseTimer)
  errorCloseTimer = undefined
}

function scheduleCloseError(): void {
  if (errorPinned.value) return
  cancelCloseError()
  errorCloseTimer = setTimeout(closeError, 150)
}

function onDocumentClick(event: MouseEvent): void {
  const target = event.target as Element
  if (errorBubble.value && !target.closest('.task-error__trigger')
      && !target.closest('.error-popover')) closeError()
}

/** 打开失败原因气泡；固定定位避免被列表滚动容器裁切。 */
function openError(task: ImageGenTask, event: Event): void {
  cancelCloseError()
  if (errorBubble.value?.task.id === task.id) return
  const rect = (event.currentTarget as HTMLElement).getBoundingClientRect()
  const width = Math.min(260, window.innerWidth - 16)
  const left = Math.min(Math.max(8, rect.left), window.innerWidth - width - 8)
  let top = rect.bottom + 6
  if (top + 190 > window.innerHeight) top = Math.max(8, rect.top - 196)
  errorBubble.value = { task, left, top }
}

/** 点击固定/取消固定；悬停只做临时展示。 */
function toggleError(task: ImageGenTask, event: MouseEvent): void {
  if (errorBubble.value?.task.id === task.id && errorPinned.value) {
    closeError()
    return
  }
  openError(task, event)
  errorPinned.value = true
}

/** 悬停预览图：最终图优先，运行中回退最新快照。 */
function taskThumbUrl(task: ImageGenTask): string | undefined {
  return imageUrls.value[task.id] || snapshotUrls.value[task.id]
}

/** 显示提示词全文气泡。 */
function showPromptBubble(task: ImageGenTask, event: Event): void {
  if (!task.prompt) return
  const rect = (event.currentTarget as HTMLElement).getBoundingClientRect()
  const width = Math.min(360, window.innerWidth - 16)
  const left = Math.min(Math.max(8, rect.left), window.innerWidth - width - 8)
  const top = Math.min(rect.bottom + 6, window.innerHeight - 220)
  promptBubble.value = { task, left, top }
}

function hidePromptBubble(): void {
  promptBubble.value = null
}

/** 显示模型/变体信息气泡，避免卡片里塞满长变体名。 */
function showModelBubble(task: ImageGenTask, event: Event): void {
  const rect = (event.currentTarget as HTMLElement).getBoundingClientRect()
  const width = Math.min(320, window.innerWidth - 16)
  const left = Math.min(Math.max(8, rect.left), window.innerWidth - width - 8)
  const top = Math.min(rect.bottom + 6, window.innerHeight - 170)
  modelBubble.value = { task, left, top }
}

function hideModelBubble(): void {
  modelBubble.value = null
}

/** 打开提示词大编辑框。 */
function openPromptEditor(): void {
  promptDraft.value = form.value.prompt
  promptEditorVisible.value = true
}

/** 应用提示词大编辑框。 */
function applyPromptEditor(): void {
  form.value.prompt = promptDraft.value
  promptEditorVisible.value = false
}

/** 清空提示词编辑草稿。 */
function clearPromptEditor(): void {
  promptDraft.value = ''
}

/** 复制完整提示词。 */
async function copyPrompt(task: ImageGenTask): Promise<void> {
  const text = task.prompt || task.promptSummary || ''
  if (!text) return
  if (await copyToClipboard(text)) {
    toast.success(tt('imagegen.copied', '已复制'))
  } else {
    toast.error(tt('imagegen.copyFailed', '复制失败'))
  }
}

/** 显示列表眼睛按钮的缩略图浮层。 */
function showTaskThumb(task: ImageGenTask, event: Event): void {
  const rect = (event.currentTarget as HTMLElement).getBoundingClientRect()
  const width = 180
  const left = Math.min(Math.max(8, rect.left), window.innerWidth - width - 8)
  const top = Math.min(rect.bottom + 8, window.innerHeight - 190)
  thumbPreview.value = { task, left, top }
  if (!taskThumbUrl(task)) {
    void syncImages([task])
    void syncSnapshots([task])
  }
}

function hideTaskThumb(): void {
  thumbPreview.value = null
}

function digest(value?: string | null): string {
  if (!value) return ''
  return value.startsWith('sha256:') ? value : `sha256:${value}`
}

/** 加载当前 media_gen 服务元数据；不可见时返回统一入口。 */
async function loadService(): Promise<void> {
  if (!props.serviceId) return
  try {
    const list = await listModelServices()
    const hit = list.find((item) => item.serviceId === props.serviceId)
    if (!hit) {
      toast.error(tt('playground.serviceNotFound', '服务不存在或当前租户不可见'))
      await router.replace('/playground')
      return
    }
    service.value = hit
    applyServiceDefaults(hit)
  } catch {
    // 服务目录暂不可达时保留页面基础能力；队列/资产接口会继续给出自身错误
  }
}

/** 用服务元数据补全生成参数默认值；不覆盖用户已输入内容。 */
function applyServiceDefaults(item: ModelService): void {
  if (form.value.prompt) return
  const control = (key: string) => item.controls.find((c) => c.key === key)
  const width = Number(control('width')?.default)
  const height = Number(control('height')?.default)
  const steps = Number(control('steps')?.default)
  const cfg = Number(control('cfg')?.default)
  const scheduler = control('scheduler')?.default
  if (Number.isFinite(width) && width > 0) form.value.width = width
  if (Number.isFinite(height) && height > 0) form.value.height = height
  if (Number.isFinite(steps) && steps > 0) form.value.steps = steps
  if (Number.isFinite(cfg) && cfg > 0) form.value.cfg = cfg
  if (typeof scheduler === 'string' && scheduler) form.value.scheduler = scheduler
}

/** 常用基模优先顺序；新模型默认按名称排序，不会打乱已有顺序。 */
const COMMON_MODEL_ORDER = [
  'Qwen/Qwen-Image-2.1-Turbo',
  'Qwen/Qwen-Image-2.1',
  'Tongyi-MAI/Z-Image-Turbo',
  'Viggle/Qwen-Image-2.1-viggle-turbo',
  'stabilityai/stable-diffusion-xl-base-1.0'
]

/** 测试/示例模型统一置后。 */
function isTestModel(model: BaseModel): boolean {
  const text = `${model.name} ${(model.tags || []).join(' ')}`.toLowerCase()
  return /(^|[/: _-])(test|tiny-random|demo|example|mock)([/: _-]|$)/.test(text)
    || (model.tags || []).some((tag) => tag === 'imagegen:test')
}

/** 显式优先级标签，数字越大越靠前。 */
function modelPriority(model: BaseModel): number {
  const tag = (model.tags || []).find((item) => item.startsWith('imagegen:priority:'))
  const value = tag ? Number(tag.slice('imagegen:priority:'.length)) : 0
  return Number.isFinite(value) ? value : 0
}

/** 基模排序：测试最后，其次常用/推荐/显式优先级，再按名称。 */
function modelSortKey(model: BaseModel): [number, number, number, string] {
  const common = COMMON_MODEL_ORDER.indexOf(model.name)
  const commonRank = common < 0 ? COMMON_MODEL_ORDER.length : common
  const recommended = (model.tags || []).includes('recommended') ? 0 : 1
  return [isTestModel(model) ? 1 : 0, commonRank, -modelPriority(model) + recommended, model.name]
}

/** 加载图像生成基模（只保留有可调度图像变体的模型）。 */
async function loadAssets(): Promise<void> {
  assetsLoading.value = true
  try {
    const models = await listBaseModels({
      page: 1, size: 100, taskType: 'text-to-image'
    })
    const seen = new Map<string, BaseModel>()
    for (const model of models.items) {
      const pipeline = pipelineClass(model)
      if ((model.assetSummary?.schedulable ?? 0) <= 0
          && !pipeline.toLowerCase().includes('qwenimage')) continue
      const key = model.sourceRepoId || model.name
      const previous = seen.get(key)
      if (!previous || (model.assetSummary?.schedulable ?? 0)
          > (previous.assetSummary?.schedulable ?? 0)) {
        seen.set(key, model)
      }
    }
    baseModels.value = [...seen.values()].sort((a, b) => {
      const left = modelSortKey(a)
      const right = modelSortKey(b)
      for (let i = 0; i < left.length; i += 1) {
        if (left[i] !== right[i]) return left[i] < right[i] ? -1 : 1
      }
      return 0
    })
  } catch (error) {
    if (import.meta.env.DEV) console.warn('[imagegen] load assets failed', error)
    toast.error(tt('imagegen.assetsFailed', '图像模型加载失败，请稍后重试'))
  } finally {
    assetsLoading.value = false
  }
}

/** 从平台 tags 提取 diffusers pipeline 类名。 */
function pipelineClass(model: BaseModel): string {
  return (model.tags || []).find((tag) => tag.startsWith('diffusers:'))?.slice(10) || ''
}

/** 基模展示文案。 */
function baseLabel(model: BaseModel): string {
  const raw = model.name.split('/').pop() || model.name
  const lower = raw.toLowerCase()
  let title = raw.replace(/-/g, ' ')
  if (lower.includes('stable-diffusion-xl')) title = 'SDXL Base 1.0'
  if (lower.includes('tiny-random')) title = `Tiny SDXL${tt('imagegen.testSuffix', '（测试）')}`
  const family = model.family && model.family !== 'Other'
    ? model.family : (lower.includes('stable-diffusion-xl') ? 'SDXL' : '')
  const bits = [family, model.parameterScale].filter(Boolean)
  const variants = model.assetSummary?.schedulable ?? 0
  const count = variants ? tt('imagegen.variantCount', '{n} 个变体', { n: variants })
    : (pipelineClass(model).toLowerCase().includes('qwenimage') ? tt('imagegen.pipelineReady', '完整 pipeline') : '')
  return [title, ...bits, count].filter(Boolean).join(' · ')
}

/** 变体展示文案：不显示 S3 路径。 */
function variantLabel(variant: ModelAssetVariant): string {
  return variant.displayName || variant.variant
}

/** 变体辅助信息：精度 / 大小 / 单文件或目录。 */
/** 下拉选项短文案：详细信息在选中卡片中展示。 */
function variantOption(variant: ModelAssetVariant): string {
  const size = variant.sizeBytes ? formatSize(variant.sizeBytes) : ''
  return [variantLabel(variant), size, variant.recommended ? '★' : ''].filter(Boolean).join(' · ')
}

function variantMeta(variant: ModelAssetVariant): string {
  const bits: string[] = []
  try {
    const q = variant.quantization ? JSON.parse(variant.quantization) as { precision?: string } : {}
    if (q.precision) {
      const precision = q.precision.toLowerCase()
      bits.push(['float16', 'f16', 'fp16'].includes(precision) ? 'FP16'
        : ['bfloat16', 'bf16'].includes(precision) ? 'BF16'
        : ['float32', 'f32', 'fp32'].includes(precision) ? 'FP32' : precision.toUpperCase())
    }
  } catch {
    // 忽略非 JSON 量化字段
  }
  if (variant.sizeBytes) bits.push(formatSize(variant.sizeBytes))
  bits.push(variant.entryPath ? tt('imagegen.singleFile', '单文件') : tt('imagegen.directory', '目录'))
  if (variant.recommended) bits.push(tt('imagegen.recommended', '推荐'))
  return bits.join(' · ')
}

function formatSize(bytes: number): string {
  if (!bytes) return ''
  const gb = bytes / 1024 ** 3
  if (gb >= 1) return `${gb.toFixed(1)} GB`
  return `${Math.round(bytes / 1024 ** 2)} MB`
}

function selectedVariant(): ModelAssetVariant | undefined {
  return baseVariants.value.find((v) => v.id === selectedVariantId.value)
}

/** 选择基模：加载详情与可调度变体，自动回填模型/URI/digest。 */
async function onBaseChange(): Promise<void> {
  const id = selectedBaseId.value
  baseVariants.value = []
  selectedVariantId.value = ''
  selectedVariantName.value = ''
  selectedLoraId.value = ''
  loras.value = []
  form.value.adapterUri = undefined
  form.value.adapterDigest = undefined
  if (!id) {
    selectedBaseName.value = ''
    return
  }
  try {
    const [model, variants] = await Promise.all([
      getBaseModel(id),
      listModelVariants(id)
    ])
    selectedBaseName.value = model.name || model.sourceRepoId || id
    baseVariants.value = variants
      .filter((v) => v.schedulable && v.assetKind === 'base'
        && Boolean(v.entryPath || v.downloadUri || v.storagePrefix))
      .sort((a, b) => Number(Boolean(b.recommended)) - Number(Boolean(a.recommended))
        || variantLabel(a).localeCompare(variantLabel(b)))
    rememberNames(VARIANT_NAME_KEY, variantNames.value, Object.fromEntries(
      baseVariants.value.map((variant) => [String(variant.id), variantLabel(variant)])))
    form.value.modelId = selectedBaseName.value
    applyBaseModel(model)
    if (!baseVariants.value.length && pipelineClass(model).toLowerCase().includes('qwenimage')) {
      baseVariants.value = [{
        id: `pipeline-${model.id}`,
        baseModelId: model.id,
        revision: 'main',
        variant: 'pipeline',
        displayName: 'Qwen-Image 2.1 · 完整 pipeline',
        assetKind: 'base',
        recommended: true,
        schedulable: true,
        awaitingAck: false,
        status: 'ready',
        downloadUri: model.modelUri,
        entryDigest: model.checksum,
        sizeBytes: model.sizeBytes
      } as ModelAssetVariant]
    }
    if (baseVariants.value.length) {
      const preferred = baseVariants.value.find((v) => v.recommended) ?? baseVariants.value[0]
      selectedVariantId.value = preferred.id
      selectedVariantName.value = variantLabel(preferred)
      applyVariant(preferred, model)
    }
    await loadLoras(id)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

/** LoRA 只加载与当前基模关联的可用 adapter。 */
async function loadLoras(baseModelId: string): Promise<void> {
  try {
    const artifacts = await listArtifacts({
      page: 1, size: 100, artifactType: 'adapter', status: 'available', baseModelId
    })
    loras.value = artifacts.items.filter((a) => String(a.baseModelId) === String(baseModelId))
    rememberNames(ADAPTER_NAME_KEY, adapterNames.value, Object.fromEntries(
      loras.value.map((artifact) => [String(artifact.id), artifact.name])))
  } catch (error) {
    loras.value = []
    if (import.meta.env.DEV) console.warn('[imagegen] load loras failed', error)
  }
}

function applyBaseModel(model: BaseModel): void {
  form.value.baseModelUri = model.modelUri || ''
  form.value.baseDigest = digest(model.checksum)
  if (!form.value.baseDigest) {
    toast.info(tt('imagegen.baseDigestMissing', '该基模未记录 checksum，请选择变体或更换基模'))
  }
}

/** 画面比例只有一个事实源：点击时设置唯一比例和首个尺寸。 */
function applyRatio(ratio: string): void {
  selectedRatio.value = ratio
  const preset = (sizePresets[ratio] || [])[0]
  if (preset) {
    form.value.width = preset.width
    form.value.height = preset.height
  }
}

/** 尺寸切换；保留步数/CFG/种子等参数，并精确反推比例。 */
function applySizePreset(preset: SizePreset, ratio?: string): void {
  form.value.width = preset.width
  form.value.height = preset.height
  selectedRatio.value = ratio || exactRatioForSize(preset.width, preset.height)
}

/** 当前尺寸是否匹配某个预设。 */
function isSizeActive(preset: SizePreset): boolean {
  return Number(form.value.width) === preset.width
    && Number(form.value.height) === preset.height
}

/** 精确匹配比例；不匹配时返回空字符串，避免多个比例同时高亮。 */
function exactRatioForSize(width: number, height: number): string {
  for (const [key, presets] of Object.entries(sizePresets)) {
    if (presets.some((preset) => preset.width === width && preset.height === height)) {
      return key
    }
  }
  return ''
}

watch([() => form.value.width, () => form.value.height], ([width, height]) => {
  selectedRatio.value = exactRatioForSize(Number(width), Number(height))
})

/** 选择变体：优先使用变体 storagePrefix。 */
function onVariantChange(): void {
  const variant = selectedVariant()
  if (!variant) return
  selectedVariantName.value = variantLabel(variant)
  const model = baseModels.value.find((m) => m.id === selectedBaseId.value)
  if (model) applyVariant(variant, model)
}

function applyVariant(variant: ModelAssetVariant, model: BaseModel): void {
  const variantUri = variant.downloadUri || variant.storagePrefix
  if (variantUri) form.value.baseModelUri = variantUri
  const value = digest(variant.entryDigest || model.checksum)
  if (value) form.value.baseDigest = value
}

/** 选择 LoRA 制品：回填 storageUri/digest。 */
function onLoraChange(): void {
  const artifact = loras.value.find((a) => a.id === selectedLoraId.value)
  if (!artifact) {
    form.value.adapterUri = undefined
    form.value.adapterDigest = undefined
    return
  }
  form.value.adapterUri = artifact.storageUri
  form.value.adapterDigest = digest(artifact.checksum || artifact.sourceHash) || undefined
  if (!form.value.adapterDigest) {
    toast.info(tt('imagegen.adapterDigestMissing', '该制品未记录 checksum，平台无法解析'))
  }
}

const workerMaxResolution = computed(() => queue.value?.maxResolution || 0)
const selectedModelSizeGb = computed(() => {
  const bytes = selectedVariant()?.sizeBytes || selectedBaseModel.value?.sizeBytes || 0
  return bytes > 0 ? bytes / 1024 ** 3 : 0
})
const estimatedPeakMemory = computed(() => {
  const size = selectedModelSizeGb.value
  if (!size) return ''
  const factor = zImageSelected.value ? 0.45 : qwenSelected.value ? 0.65 : 1.2
  return `~${Math.max(2, Math.round(size * factor))} GB`
})
/** 无在线 worker 时按平台上限 2048 放行，交由后端排队/能力预检。 */
const effectiveMaxResolution = computed(() => workerMaxResolution.value > 0
  ? workerMaxResolution.value
  : 2048)
const resolutionSupported = computed(() =>
  Number(form.value.width) <= effectiveMaxResolution.value
  && Number(form.value.height) <= effectiveMaxResolution.value)
/** 预计快照数量；与 worker 的 30% 起步、均匀降采样规则保持一致。 */
const snapshotEstimate = computed(() => {
  if (!form.value.snapshotEnabled) return 0
  const total = Math.max(1, Number(form.value.steps) || 30)
  const start = Math.max(1, Math.ceil(total * 0.3))
  const gap = form.value.snapshotIntervalSteps
    ? Math.max(1, Number(form.value.snapshotIntervalSteps))
    : Math.max(1, Math.min(5, Math.ceil(total * 0.2)))
  const limit = Math.max(1, Math.min(30, Number(form.value.snapshotMaxCount) || 12))
  const candidates: number[] = []
  for (let step = start; step <= total; step += gap) candidates.push(step)
  if (!candidates.length) return 0
  return candidates.length > limit ? limit : candidates.length
})

const canSubmit = computed(() => Boolean(selectedBaseId.value && selectedVariantId.value
  && form.value.prompt.trim() && !submitting.value && !isQueueFull.value
  && resolutionSupported.value && !generationReferenceSubmitBlocked.value))
const isQueueFull = computed(() => Boolean(queue.value
  && queue.value.queued >= queue.value.maxQueueLen))

/** 从已有任务回填参数，不自动提交。 */
async function reuseTask(task: ImageGenTask, autoSubmit = false): Promise<boolean> {
  if (submitting.value) return false
  try {
    const detail = await getImageGenTask(task.id)
    if (!detail.baseModelId) {
      toast.error(tt('imagegen.reuseUnavailable', '该任务缺少平台基模/变体 ID，无法复用'))
      return false
    }
    if (!baseModels.value.length) await loadAssets()
    const model = baseModels.value.find((item) => String(item.id) === String(detail.baseModelId))
      ?? baseModels.value.find((item) => item.name === detail.modelId)
    if (!model) {
      toast.error(tt('imagegen.reuseUnavailable', '该任务缺少平台基模/变体 ID，无法复用'))
      return false
    }
    selectedBaseId.value = model.id
    await onBaseChange()
    const variant = detail.variantId
      ? baseVariants.value.find((item) => String(item.id) === String(detail.variantId))
      : baseVariants.value.find((item) => String(item.id).startsWith('pipeline-'))
    if (!variant) {
      toast.error(tt('imagegen.reuseVariantMissing', '原任务变体已不可用，请重新选择变体'))
      return false
    }
    selectedVariantId.value = variant.id
    selectedVariantName.value = variantLabel(variant)
    onVariantChange()
    selectedLoraId.value = ''
    form.value.adapterUri = undefined
    form.value.adapterDigest = undefined
    if (detail.adapterArtifactId) {
      const lora = loras.value.find((item) => String(item.id) === String(detail.adapterArtifactId))
      if (lora) {
        selectedLoraId.value = lora.id
        onLoraChange()
      } else {
        toast.info(tt('imagegen.reuseLoraMissing', '原 LoRA 已不可用，已清空'))
      }
    }
    form.value.prompt = detail.prompt || ''
    form.value.negativePrompt = detail.negativePrompt || ''
    form.value.sourceUrl = detail.sourceUrl || ''
    clearSourceFile()
    form.value.width = detail.width
    form.value.height = detail.height
    form.value.steps = detail.steps
    form.value.cfg = detail.cfg
    form.value.seed = detail.seed
    form.value.scheduler = detail.scheduler || form.value.scheduler
    form.value.snapshotEnabled = detail.snapshotEnabled
    form.value.snapshotIntervalSteps = detail.snapshotIntervalSteps
    form.value.snapshotMaxCount = detail.snapshotMaxCount || 12
    form.value.modelId = detail.modelId
    form.value.baseModelUri = detail.baseModelUri
    form.value.baseDigest = detail.baseDigest
    form.value.adapterUri = detail.adapterUri
    form.value.adapterDigest = detail.adapterDigest
    if (!autoSubmit) toast.success(tt('imagegen.reused', '已载入任务参数，可修改后提交'))
    await nextTick()
    formPanel.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
    promptInput.value?.focus({ preventScroll: true })
    return true
  } catch (error) {
    toast.error((error as Error).message)
    return false
  }
}

async function submit(): Promise<void> {
  if (!selectedBaseId.value || !selectedVariantId.value) {
    toast.error(tt('imagegen.selectRequired', '请选择基模与变体'))
    return
  }
  if (!form.value.prompt.trim()) {
    toast.error(tt('imagegen.promptRequired', '请填写提示词'))
    return
  }
  if (isQueueFull.value) {
    toast.error(tt('imagegen.queueFull', '队列已满，请稍后再试'))
    return
  }
  if (!resolutionSupported.value) {
    toast.error(tt('imagegen.resolutionUnsupported',
      '当前 worker 最大边长为 {max}，请降低宽度/高度', { max: effectiveMaxResolution.value }))
    return
  }
  if (generationReferenceSubmitBlocked.value) {
    toast.error(tt('imagegen.generationReferenceUnavailable',
      '当前模型或环境不支持生成参考图；图片已保留，请切换支持模型后提交'))
    return
  }
  submitting.value = true
  try {
    const createBody = {
      ...form.value,
      modelId: form.value.modelId.trim(),
      baseModelId: selectedBaseId.value,
      variantId: /^\d+$/.test(selectedVariantId.value) ? selectedVariantId.value : undefined,
      adapterArtifactId: selectedLoraId.value || undefined,
      adapterUri: selectedLoraId.value ? undefined : form.value.adapterUri?.trim(),
      adapterDigest: selectedLoraId.value ? undefined : form.value.adapterDigest?.trim(),
      baseModelUri: /^\d+$/.test(selectedVariantId.value) ? undefined : form.value.baseModelUri?.trim(),
      baseDigest: /^\d+$/.test(selectedVariantId.value) ? undefined : form.value.baseDigest?.trim(),
      prompt: form.value.prompt.trim(),
      negativePrompt: form.value.negativePrompt?.trim() || undefined,
      width: Number(form.value.width),
      height: Number(form.value.height),
      steps: Number(form.value.steps),
      cfg: Number(form.value.cfg),
      seed: form.value.seed == null ? undefined : Number(form.value.seed),
      snapshotEnabled: Boolean(form.value.snapshotEnabled),
      snapshotIntervalSteps: form.value.snapshotEnabled && form.value.snapshotIntervalSteps
        ? Number(form.value.snapshotIntervalSteps)
        : undefined,
      snapshotMaxCount: form.value.snapshotEnabled ? Number(form.value.snapshotMaxCount) || 12 : 12,
      sourceUrl: form.value.sourceUrl?.trim() || undefined,
      sourceAutoFetch: !sourceFile.value
    }
    const created = generationReferenceFile.value
      ? await createImageGenTaskWithReference(createBody, generationReferenceFile.value,
        newIdempotencyKey('imagegen-'))
      : await createImageGenTask(createBody, newIdempotencyKey('imagegen-'))
    if (sourceFile.value) {
      try {
        await uploadImageGenComparison(created.id, sourceFile.value)
      } catch (error) {
        toast.error(tt('imagegen.sourceUploadFailed', '任务已提交，来源对照图上传失败：{msg}',
          { msg: (error as Error).message }))
      }
    }
    clearSourceFile()
    clearGenerationReference()
    form.value.sourceUrl = ''
    toast.success(tt('imagegen.submitted', '任务已提交'))
    page.value = 1
    await fetchList(false, true)
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    submitting.value = false
  }
}

/** 复制任务 ID。 */
async function copyTaskId(task: ImageGenTask): Promise<void> {
  if (await copyToClipboard(task.id)) {
    toast.success(tt('imagegen.copied', '已复制'))
  } else {
    toast.error(tt('imagegen.copyFailed', '复制失败'))
  }
}

function askCancel(task: ImageGenTask): void {
  confirm.value = { visible: true, task }
}

async function doCancel(): Promise<void> {
  const task = confirm.value.task
  if (!task) return
  try {
    const updated = await cancelImageGenTask(task.id)
    toast.success(updated.status === 'cancelled'
      ? tt('imagegen.cancelled', '已取消')
      : tt('imagegen.cancelRequested', '取消请求已提交，等待 worker 停止'))
    await fetchList(false, true)
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    confirm.value = { visible: false, task: null }
  }
}

/** 取消请求已提交但 worker 尚未确认时显示“取消中”。 */
function taskDisplayStatus(task: ImageGenTask): string {
  return task.cancelRequestedAt && !['succeeded', 'failed', 'cancelled'].includes(task.status)
    ? 'cancelling'
    : task.status
}

function canCancel(task: ImageGenTask): boolean {
  return !['succeeded', 'failed', 'cancelled'].includes(task.status)
}

/** 仅失败/已取消任务允许删除。 */
function canDelete(task: ImageGenTask): boolean {
  return ['failed', 'cancelled'].includes(task.status)
}

/** 终态任务可隐藏；隐藏视图中的任务可恢复。 */
function canHide(task: ImageGenTask): boolean {
  return ['succeeded', 'failed', 'cancelled'].includes(task.status) && !task.hiddenAt
}

function canUnhide(task: ImageGenTask): boolean {
  return Boolean(task.hiddenAt)
}

function canRetry(task: ImageGenTask): boolean {
  return task.status === 'failed' && !task.hiddenAt
}

/** 隐藏任务并从默认列表移除。 */
async function hideTask(task: ImageGenTask): Promise<void> {
  try {
    await hideImageGenTask(task.id)
    toast.success(tt('imagegen.hiddenSuccess', '任务已隐藏'))
    await fetchList(false, true)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

/** 恢复隐藏任务。 */
async function unhideTask(task: ImageGenTask): Promise<void> {
  try {
    await unhideImageGenTask(task.id)
    toast.success(tt('imagegen.unhiddenSuccess', '任务已恢复'))
    await fetchList(false, true)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

/** 批量隐藏终态任务。 */
async function hideSelected(): Promise<void> {
  const ids = selectedHidableIds.value
  if (!ids.length) return
  try {
    const result = await hideImageGenTasks(ids)
    if (result.skipped?.length) {
      toast.info(tt('imagegen.hideSkipped', '已跳过 {n} 个不可隐藏任务', {
        n: result.skipped.length
      }))
    }
    toast.success(tt('imagegen.hiddenSuccess', '任务已隐藏'))
    selected.value = []
    await fetchList(false, true)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

/** 重试前确认，避免误触消耗额度。 */
function askRetry(task: ImageGenTask): void {
  if (!canRetry(task)) return
  retryConfirm.value = { visible: true, task }
}

/** 确认后重试失败任务；后端复制完整参数。 */
async function retryTask(task: ImageGenTask): Promise<void> {
  try {
    const created = await retryImageGenTask(task.id)
    toast.success(tt('imagegen.retrySuccess', '已创建重试任务'))
    await fetchList(false, true)
    void openPreview(created)
  } catch (error) {
    toast.error((error as Error).message)
  }
}

/** 确认重试。 */
async function doRetry(): Promise<void> {
  const task = retryConfirm.value.task
  if (!task) return
  retryConfirm.value = { visible: false, task: null }
  await retryTask(task)
}

/** 同一 seed 再次生成；无 seed 时补一个固定随机值。 */
async function regenerateTask(task: ImageGenTask): Promise<void> {
  const ok = await reuseTask(task, true)
  if (!ok) return
  if (form.value.seed == null) {
    form.value.seed = Math.floor(Math.random() * 2147483647)
  }
  await nextTick()
  await submit()
}

/** 收藏/取消收藏任务（详情页触发）。 */
async function onFavorite(_task: ImageGenTask): Promise<void> {
  // 收藏提示由预览组件统一负责，这里只刷新列表，避免重复 toast。
  await fetchList(false, true)
}

/** 固定 seed 再生成前确认。 */
function askRegenerate(task: ImageGenTask): void {
  regenerateConfirm.value = { visible: true, task }
}

/** 确认固定 seed 再生成。 */
async function doRegenerate(): Promise<void> {
  const task = regenerateConfirm.value.task
  regenerateConfirm.value = { visible: false, task: null }
  if (task) await regenerateTask(task)
}

/** 运行错误码可读标签；未知错误保留原码便于排障。 */
function errorCodeLabel(code?: string, message?: string): string {
  const value = code == null ? '' : String(code)
  const text = message ?? ''
  if (value === '4200' || value === 'GPU_OOM') {
    // 兼容历史任务：旧版本把 host/cgroup 内存不足也写成了 GPU_OOM。
    if (text.includes('内存不足') || text.includes('cgroup')) {
      return tt('imagegen.errorCode.memoryInsufficient', '节点内存不足')
    }
    return tt('imagegen.errorCode.gpuOom', 'GPU 显存不足')
  }
  if (value === '4202' || value === 'MEMORY_INSUFFICIENT') {
    return tt('imagegen.errorCode.memoryInsufficient', '节点内存不足')
  }
  return value || 'ERROR'
}

/** 列表提交时间：YYYY-MM-DD HH:mm:ss。 */
function taskSubmittedLabel(task: ImageGenTask): string {
  if (!task.createdAt) return '—'
  const date = new Date(task.createdAt)
  if (Number.isNaN(date.getTime())) return String(task.createdAt)
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} `
    + `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

/** 单条删除确认。 */
function askDelete(task: ImageGenTask): void {
  if (!canDelete(task)) return
  deleteConfirm.value = { visible: true, ids: [task.id] }
}

/** 批量删除失败/取消任务确认。 */
function askBatchDelete(): void {
  const ids = selectedDeletableIds.value
  if (!ids.length) return
  deleteConfirm.value = { visible: true, ids }
}

/** 清理被删除任务的本地图片 URL。 */
function cleanupTaskUrls(ids: string[]): void {
  const images = { ...imageUrls.value }
  const snapshots = { ...snapshotUrls.value }
  const loaded = { ...loadedSnapshotIds.value }
  for (const id of ids) {
    if (images[id]) URL.revokeObjectURL(images[id])
    if (snapshots[id]) URL.revokeObjectURL(snapshots[id])
    delete images[id]
    delete snapshots[id]
    delete loaded[id]
  }
  imageUrls.value = images
  snapshotUrls.value = snapshots
  loadedSnapshotIds.value = loaded
}

/** 删除单条/批量任务。 */
async function doDelete(): Promise<void> {
  const ids = deleteConfirm.value.ids
  if (!ids.length) return
  try {
    if (ids.length === 1) {
      await deleteImageGenTask(ids[0])
    } else {
      const result = await deleteImageGenTasks(ids)
      if (result.skipped.length) {
        toast.info(tt('imagegen.deleteSkipped', '已跳过 {n} 个不可删除任务', {
          n: result.skipped.length
        }))
      }
    }
    cleanupTaskUrls(ids)
    if (preview.value.visible && ids.includes(preview.value.taskId)) {
      preview.value = { ...preview.value, visible: false }
    }
    toast.success(tt('imagegen.deleted', '已删除'))
    selected.value = []
    if (ids.length >= rows.value.length && page.value > 1) page.value--
    await fetchList(false, true)
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    deleteConfirm.value = { visible: false, ids: [] }
  }
}

function openPreview(task: ImageGenTask): void {
  // 递增锚点，即使预览已最小化/已打开同一任务也能唤醒。
  preview.value = { visible: true, taskId: task.id, anchor: preview.value.anchor + 1 }
  previewTasks.value = rows.value.some((item) => item.id === task.id)
    ? rows.value : [task, ...rows.value]
  void loadAllPreviewTasks()
}

/** 支持 GPU 租约任务上下文深链：?taskId=... 打开对应任务预览。 */
let taskDeepLinkOpened = false
async function openTaskFromQuery(): Promise<void> {
  const taskId = typeof route.query.taskId === 'string' ? route.query.taskId : ''
  if (!taskId || taskDeepLinkOpened) return
  const fromRows = rows.value.find((task) => String(task.id) === taskId)
  const task = fromRows ?? await getImageGenTask(taskId).catch(() => null)
  if (!task) return
  taskDeepLinkOpened = true
  openPreview(task)
  await router.replace({ query: { ...route.query, taskId: undefined } })
}

watch(rows, () => { if (rows.value.length) void openTaskFromQuery() }, { flush: 'post' })
onMounted(() => { void openTaskFromQuery() })

/** 预览跨越分页：一次加载当前筛选下的全部任务元数据，图片按需加载。 */
async function loadAllPreviewTasks(): Promise<void> {
  try {
    const statusFilter = (status.value as ImageGenStatus) || undefined
    const first = await listImageGenTasks({
      page: 1, size: 100, status: statusFilter, scope: scope.value
    })
    const all = [...first.items]
    const pages = Math.ceil(first.total / Math.max(1, first.size))
    for (let p = 2; p <= pages; p++) {
      const next = await listImageGenTasks({
        page: p, size: first.size, status: statusFilter, scope: scope.value
      })
      all.push(...next.items)
    }
    const unique = new Map(all.map((item) => [item.id, item]))
    previewTasks.value = [...unique.values()]
    preview.value = { ...preview.value, anchor: preview.value.anchor + 1 }
  } catch (error) {
    if (import.meta.env.DEV) console.warn('[imagegen] preview load failed', error)
  }
}

/** 预览翻到其他分页/任务完成时按需读取图片。 */
async function loadPreviewImage(id: string): Promise<void> {
  if (imageUrls.value[id]) return
  try {
    const blob = await fetchImageGenImage(id)
    const url = URL.createObjectURL(blob)
    imageUrls.value = { ...imageUrls.value, [id]: url }
  } catch {
    // 图片可能尚未可读，保留状态占位
  }
}

/** 模型短名，完整值放 title。 */
function modelName(value: string): string {
  return value.split('/').pop() || value
}

/** 基模 ID → 名称（仅覆盖当前页已加载模型）。 */
const baseNameById = computed(() => new Map(baseModels.value.map((model) => [String(model.id), model.name])))
const baseNameDictionary = computed(() => Object.fromEntries(baseNameById.value))

/** 任务展示模型名：优先真实模型名，缺失时回退基模 ID。 */
function taskModelName(task: ImageGenTask): string {
  const direct = task.modelId && task.modelId !== 'imagegen' ? task.modelId : ''
  const mapped = task.baseModelId ? baseNameById.value.get(String(task.baseModelId)) : ''
  return modelName(direct || mapped || (task.baseModelId ? `#${task.baseModelId}` : '—'))
}

/** 变体/LoRA 简要标识。 */
function taskVariantLabel(task: ImageGenTask): string {
  const parts: string[] = []
  if (task.variantId) {
    parts.push(variantName(task.variantId) || tt('imagegen.variantShort', '变体'))
  }
  if (task.adapterArtifactId) {
    parts.push(adapterName(task.adapterArtifactId) || 'LoRA')
  }
  return parts.join(' · ')
}

/** 状态语义图标。 */
function taskStatusIcon(task: ImageGenTask) {
  if (task.status === 'succeeded') return PhCheckCircle
  if (task.status === 'failed') return PhWarningCircle
  if (task.status === 'cancelled') return PhXCircle
  if (task.status === 'running' || task.status === 'postprocessing') return PhSpinnerGap
  return PhHourglass
}

/** 活跃任务（加载/生成/后处理）。 */
function isActiveTask(task: ImageGenTask): boolean {
  return ['loading', 'running', 'postprocessing'].includes(task.status)
}

/** 卡片/列表进度文案。 */
function taskProgressLabel(task: ImageGenTask): string {
  if (task.status === 'loading') {
    return tt('imagegen.progressLoading', '加载模型 · {n}%', { n: task.progress })
  }
  if (task.status === 'postprocessing') {
    return tt('imagegen.progressPost', '后处理 · {n}%', { n: task.progress })
  }
  const step = task.currentStep ?? 0
  const total = task.totalSteps ?? task.steps
  return tt('imagegen.progressStep', '{n}% · {step}/{total} 步', {
    n: task.progress, step, total
  })
}

/** 预计剩余时间文案；无 ETA 时返回空。 */
function taskEtaLabel(task: ImageGenTask): string {
  if (!isActiveTask(task) || task.etaSeconds == null || task.etaSeconds <= 0) return ''
  return tt('imagegen.progressEta', '预计剩余 {n} 秒', { n: task.etaSeconds })
}

/** 无图卡片/预览的状态说明。 */
function taskStatusHint(task: ImageGenTask): string {
  if (task.status === 'queued' && task.recoveryCount > 0) {
    return tt('imagegen.statusHintRecovering', 'worker 重启，自动恢复中')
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

/** 排队等待或运行耗时。 */
function taskTimeLabel(task: ImageGenTask): string {
  if (task.startedAt) return elapsedLabel(task)
  if (!task.createdAt) return '—'
  const start = new Date(task.createdAt).getTime()
  if (!Number.isFinite(start)) return '—'
  const seconds = Math.max(0, Math.round((nowTick.value - start) / 1000))
  return tt('imagegen.waited', '已等待 {n} 秒', { n: seconds })
}

/** 开始时间精确到秒。 */
/** 已运行秒数；未开始显示占位。 */
function elapsedLabel(task: ImageGenTask): string {
  if (!task.startedAt) return '—'
  const start = new Date(task.startedAt).getTime()
  const end = task.finishedAt ? new Date(task.finishedAt).getTime() : nowTick.value
  if (!Number.isFinite(start) || !Number.isFinite(end)) return '—'
  const seconds = Math.max(0, Math.round((end - start) / 1000))
  return tt('imagegen.elapsed', '用时 {n} 秒', { n: seconds })
}

onMounted(() => {
  restorePromptCache()
  nowTimer = setInterval(() => { nowTick.value = Date.now() }, 1000)
  document.addEventListener('click', onDocumentClick)
  window.addEventListener('resize', closeError)
  window.addEventListener('resize', hideTaskThumb)
  document.addEventListener('scroll', closeError, true)
  document.addEventListener('scroll', hidePromptBubble, true)
  void loadService()
  void loadAssets()
})

onBeforeUnmount(() => {
  if (promptCacheTimer) clearTimeout(promptCacheTimer)
  savePromptCache()
  if (nowTimer) clearInterval(nowTimer)
  cancelCloseError()
  document.removeEventListener('click', onDocumentClick)
  window.removeEventListener('resize', closeError)
  window.removeEventListener('resize', hideTaskThumb)
  document.removeEventListener('scroll', closeError, true)
  document.removeEventListener('scroll', hidePromptBubble, true)
  for (const url of Object.values(imageUrls.value)) URL.revokeObjectURL(url)
  for (const url of Object.values(snapshotUrls.value)) URL.revokeObjectURL(url)
  clearSourceFile()
  clearGenerationReference()
})
</script>

<template>
  <div class="imagegen-page">
    <PageHeader :title="service ? serviceDisplayName(service) : tt('imagegen.title', '图像生成')"
      :subtitle="service ? tt('playground.mediaGenSubtitle', '模型体验 · 图像生成服务') : tt('imagegen.subtitle', '提交 SDXL 任务，查看队列与出图结果')">
      <template #actions>
        <button v-if="fromPlayground" class="btn" type="button" @click="router.push('/playground')">
          <PhArrowLeft :size="15" />{{ tt('playground.backToCatalog', '返回模型体验') }}
        </button>
        <div class="queue-pill" v-if="queue">
          <PhImage :size="15" weight="duotone" />
          <span>{{ tt('imagegen.queue', '队列') }} {{ queue.queued }}/{{ queue.maxQueueLen }}</span>
          <span class="queue-pill__sep">·</span>
          <span>{{ tt('imagegen.idleWorkers', '空闲 worker') }} {{ queue.idleWorkers }}/{{ queue.workerCount }}</span>
          <span class="queue-pill__sep">·</span>
          <span>{{ !loadedWorkers.length
            ? tt('imagegen.residentCold', '模型已释放，下次生成会重新加载')
            : releasableWorkers.length
              ? tt('imagegen.residentLoaded', '模型已加载，可直接生成')
              : tt('imagegen.residentBusy', '模型忙，暂不可释放') }}</span>
          <template v-if="queue.queued > 0">
            <span class="queue-pill__sep">·</span>
            <span>{{ tt('imagegen.queueOldest', '队首等待 {seconds} 秒', {
              seconds: Math.round(queue.oldestQueuedSeconds)
            }) }}</span>
          </template>
        </div>
        <button v-if="queue && queue.workerCount" class="btn btn--ghost" type="button"
          :disabled="!releasableWorkers.length || releasingVram"
          :title="releasableWorkers.length
            ? releasableWorkers.map((worker) => worker.nodeId).join(', ')
            : tt('imagegen.residentCold', '模型已释放，下次生成会重新加载')"
          @click="releaseWorkerVram">
          <PhArrowLineDown :size="15" :class="{ spin: releasingVram }" />
          {{ tt('imagegen.releaseVram', '释放模型显存') }}
        </button>
        <button class="btn btn--ghost" type="button" :disabled="loading" @click="fetchList(false, true)">
          <PhArrowsClockwise :size="15" :class="{ spin: loading }" />
          {{ tt('common.refresh', '刷新') }}
        </button>
      </template>
    </PageHeader>

    <div class="imagegen-layout" :class="{ 'imagegen-layout--list': viewMode === 'list' }">
      <section ref="formPanel" class="panel imagegen-form" @paste="onSourcePaste">
        <div class="panel__head">
          <div>
            <h2 class="panel__title"><PhCube :size="18" weight="duotone" /> {{ tt('imagegen.formTitle', '生成参数') }}</h2>
            <p class="panel__hint">{{ tt('imagegen.formHint', '仅可使用平台已放行的图像模型与制品') }}</p>
            <p v-if="queue && queue.workerCount && !loadedWorkers.length" class="panel__hint">
              {{ tt('imagegen.residentCold', '模型已释放，下次生成会重新加载') }}
            </p>
          </div>
        </div>

        <div class="composer-section">
          <div class="section-head"><PhCube :size="15" weight="duotone" /> {{ tt('imagegen.modelSection', '模型') }}</div>
          <label class="field">
            <span class="field__label">{{ tt('imagegen.selectBase', '选择基模') }}</span>
            <select v-model="selectedBaseId" class="input" :disabled="assetsLoading" @change="onBaseChange">
              <option value="">{{ assetsLoading ? tt('common.loading', '加载中...') : tt('imagegen.selectBasePlaceholder', '选择图像生成基模') }}</option>
              <option v-for="model in baseModels" :key="model.id" :value="model.id">{{ baseLabel(model) }}</option>
            </select>
          </label>
          <div v-if="!assetsLoading && !baseModels.length" class="inline-empty">
            {{ tt('imagegen.noImageModels', '没有可用的图像生成基模。') }}
            <router-link to="/base-models">{{ tt('imagegen.goBaseModels', '前往基座模型') }}</router-link>
          </div>

          <label v-if="baseVariants.length" class="field">
            <span class="field__label">{{ tt('imagegen.selectVariant', '选择变体') }}</span>
            <select v-model="selectedVariantId" class="input" @change="onVariantChange">
              <option v-for="variant in baseVariants" :key="variant.id" :value="variant.id">
                {{ variantOption(variant) }}
              </option>
            </select>
          </label>
          <div v-if="selectedVariant()" class="selection-card">
            <div class="selection-card__title">
              <span>{{ selectedVariantName }}</span>
              <span v-if="selectedVariant()?.recommended" class="badge badge--success">{{ tt('imagegen.recommended', '推荐') }}</span>
            </div>
            <div class="selection-card__meta">{{ variantMeta(selectedVariant()!) }}</div>
            <div class="selection-card__meta">
              {{ tt('imagegen.modelVolume', '模型体积') }}
              {{ selectedModelSizeGb ? `~${selectedModelSizeGb.toFixed(1)} GB` : '—' }}
              <span v-if="estimatedPeakMemory"> · {{ tt('imagegen.estimatedPeak', '预计峰值') }} {{ estimatedPeakMemory }}</span>
              <span> · {{ loadedWorkers.length
                ? tt('imagegen.residentLoaded', '模型已加载')
                : tt('imagegen.residentCold', '模型已释放') }}</span>
            </div>
          </div>
          <div v-else-if="selectedBaseId && !baseVariants.length" class="inline-warning">
            {{ tt('imagegen.noVariants', '该基模暂无可用于图像生成的完整变体。') }}
          </div>

          <label class="field">
            <span class="field__label">{{ tt('imagegen.selectLora', '选择 LoRA 制品（可选）') }}</span>
            <select v-model="selectedLoraId" class="input" :disabled="!selectedBaseId" @change="onLoraChange">
              <option value="">{{ selectedBaseId ? tt('imagegen.none', '不使用 LoRA') : tt('imagegen.loraNeedsBase', '请先选择基模') }}</option>
              <option v-for="artifact in loras" :key="artifact.id" :value="artifact.id">{{ artifact.name }} · {{ artifact.format || 'LoRA' }}</option>
            </select>
          </label>
          <p v-if="selectedBaseId && !loras.length" class="field__hint">
            {{ tt('imagegen.noLoras', '该基模暂无可用 LoRA 制品。') }}
          </p>
        </div>

        <div class="composer-section reference-section">
          <div class="section-head"><PhImage :size="15" weight="duotone" /> {{ tt('imagegen.referenceSection', '参考图（可选）') }}</div>
          <div class="preset-row reference-tabs" role="tablist">
            <button class="chip" :class="{ 'chip--active': referenceTab === 'subject' }"
              type="button" role="tab" :aria-selected="referenceTab === 'subject'"
              @click="referenceTab = 'subject'">{{ tt('imagegen.subjectReferenceTab', '主体参考（参与生成）') }}</button>
            <button class="chip" :class="{ 'chip--active': referenceTab === 'source' }"
              type="button" role="tab" :aria-selected="referenceTab === 'source'"
              @click="referenceTab = 'source'">{{ tt('imagegen.sourceReferenceTab', '来源对照（仅对比）') }}</button>
          </div>
          <div v-if="referenceTab === 'subject'" class="source-field generation-reference"
            @paste.stop="onGenerationPaste" @dragover.prevent @drop.prevent="onGenerationDrop">
            <span class="field__label">{{ tt('imagegen.generationReference', '主体参考图（参与生成）') }}</span>
            <p class="field__hint">
              {{ tt('imagegen.generationReferenceHint', '仅支持 1 张主体参考；参与生成，不代表来源对照；目标图尺寸独立设置，受模型和节点能力约束。') }}
            </p>
            <div v-if="generationReferencePreviewUrl" class="source-preview">
              <img :src="generationReferencePreviewUrl" alt="generation-reference" />
              <span>{{ tt('imagegen.generationReferencePreviewHint', '生成参考图预览（最大 20 MiB）') }}</span>
            </div>
            <div v-if="generationReferenceSupported" class="source-upload">
              <input ref="generationReferenceInput" type="file" accept="image/jpeg,image/png,image/webp"
                class="source-upload__input" @change="onGenerationFileChange" />
              <button class="btn btn--ghost btn--sm" type="button" @click="generationReferenceInput?.click()">
                <PhImage :size="14" /> {{ generationReferenceFile
                  ? tt('imagegen.generationReferenceReplace', '替换参考图')
                  : tt('imagegen.generationReferenceUpload', '上传参考图') }}
              </button>
              <span v-if="generationReferenceFile" class="source-upload__name">{{ generationReferenceFile.name }}</span>
              <button v-if="generationReferenceFile" class="link link--danger" type="button" @click="clearGenerationReference">
                {{ tt('common.remove', '移除') }}
              </button>
            </div>
            <div v-else-if="generationReferenceFile" class="source-upload">
              <button class="link link--danger" type="button" @click="clearGenerationReference">
                {{ tt('common.remove', '移除') }}
              </button>
            </div>
            <div v-if="generationReferenceFeatureReady && !generationReferenceModelSupported" class="inline-warning">
              {{ tt('imagegen.generationReferenceModelUnsupported', '当前模型不支持主体参考，请切换至 Qwen-Image-2.1-Turbo。') }}
              <button class="btn btn--ghost btn--sm" type="button" @click="switchToReferenceModel">
                {{ tt('imagegen.switchReferenceModel', '切换至 Qwen-Image-2.1-Turbo') }}
              </button>
            </div>
            <div v-else-if="!generationReferenceFeatureReady" class="inline-warning">
              {{ tt('imagegen.generationReferenceUnavailableHint',
                '参考图能力当前未启用或 worker 未就绪；暂不提供上传。') }}
            </div>
            <p v-if="generationReferenceSupported" class="field__hint">
              {{ tt('imagegen.generationReferencePasteHint', '支持拖拽或按 Ctrl+V / ⌘V 粘贴参考图。') }}
            </p>
          </div>
          <div v-else class="source-field">
            <span class="field__label">{{ tt('imagegen.sourceUrl', '来源链接（可选）') }}</span>
            <input v-model="form.sourceUrl" class="input" type="url" maxlength="2048"
              :placeholder="tt('imagegen.sourceUrlPlaceholder', 'https://来源网页或图片地址')" />
            <p class="field__hint">
              {{ tt('imagegen.sourceHint', '仅保存来源与来源对照图用于对比，不参与生成；源站不可访问时可手动上传。') }}
            </p>
            <div class="source-upload">
              <input ref="sourceInput" type="file" accept="image/jpeg,image/png,image/webp"
                class="source-upload__input" @change="onSourceFileChange" />
              <button class="btn btn--ghost btn--sm" type="button" @click="sourceInput?.click()">
                <PhImage :size="14" /> {{ tt('imagegen.sourceUpload', '上传来源对照图') }}
              </button>
              <span v-if="sourceFile" class="source-upload__name">{{ sourceFile.name }}</span>
              <button v-if="sourceFile" class="link link--danger" type="button" @click="clearSourceFile">
                {{ tt('common.remove', '移除') }}
              </button>
            </div>
            <div v-if="sourcePreviewUrl" class="source-preview">
              <img :src="sourcePreviewUrl" alt="comparison" />
              <span>{{ tt('imagegen.sourcePreviewHint', '来源对照图预览（最大 20 MiB）') }}</span>
            </div>
          </div>
        </div>

        <div class="composer-section">
          <div class="section-head"><PhSparkle :size="15" weight="duotone" /> {{ tt('imagegen.promptSection', '提示词') }}</div>
          <label class="field">
            <div class="field__label-row">
              <span class="field__label">{{ tt('imagegen.prompt', '提示词') }}</span>
              <button class="textarea-expand" type="button"
                :title="tt('imagegen.openPromptEditor', '展开编辑提示词')"
                :aria-label="tt('imagegen.openPromptEditor', '展开编辑提示词')"
                @click="openPromptEditor">
                <PhPencilSimple :size="15" />
              </button>
            </div>
            <textarea ref="promptInput" v-model="form.prompt" class="input textarea" rows="6"
              :placeholder="tt('imagegen.promptPlaceholder', '描述你想生成的图像…')" />
          </label>
          <label class="field">
            <span class="field__label">{{ tt('imagegen.negativePrompt', '负向提示词') }}</span>
            <textarea v-model="form.negativePrompt" class="input textarea" rows="3"
              :placeholder="tt('imagegen.negativePromptPlaceholder', '不希望出现的内容（可选）')" />
          </label>
        </div>

        <div class="composer-section">
          <div class="section-head"><PhSlidersHorizontal :size="15" weight="duotone" /> {{ tt('imagegen.paramsSection', '参数') }}</div>
          <div class="preset-row">
            <span class="field__label">{{ tt('imagegen.ratioPreset', '画面比例') }}</span>
            <button v-for="ratio in ratioOptions" :key="ratio.key" class="chip"
              :class="{ 'chip--active': selectedRatio === ratio.key }"
              type="button" @click="applyRatio(ratio.key)">{{ ratio.label }}</button>
          </div>
          <div class="preset-row">
            <span class="field__label">{{ tt('imagegen.sizePreset', '尺寸') }}</span>
            <button v-for="preset in currentSizeOptions" :key="preset.key" class="chip"
              :class="{ 'chip--active': isSizeActive(preset) }"
              :disabled="Math.max(preset.width, preset.height) > effectiveMaxResolution"
              type="button" @click="applySizePreset(preset, selectedRatio)">{{ preset.label }}</button>
          </div>
          <p v-if="workerMaxResolution > 0 && workerMaxResolution < 2048" class="field__hint">
            {{ tt('imagegen.maxResolutionHint', '当前在线 worker 最大边长 {max}，超出会被拒绝。', { max: workerMaxResolution }) }}
          </p>
          <div class="preset-row">
            <span class="field__label">{{ tt('imagegen.stepsPreset', '步数') }}</span>
            <button v-for="steps in stepOptions" :key="steps" class="chip"
              :class="{ 'chip--active': Number(form.steps) === steps }"
              type="button" @click="form.steps = steps">{{ steps }}</button>
          </div>
          <div class="preset-row">
            <span class="field__label">CFG</span>
            <button v-for="cfg in cfgOptions" :key="cfg" class="chip"
              :class="{ 'chip--active': Number(form.cfg) === cfg }"
              type="button" @click="form.cfg = cfg">{{ cfg }}</button>
          </div>
          <p v-if="qwenSelected" class="field__hint">
            {{ tt('imagegen.qwenHint', 'Qwen-Image 使用 FlowMatch 调度器；首次加载约 31GB，生成速度较慢。') }}
          </p>
          <div class="snapshot-option">
            <label class="snapshot-option__toggle">
              <input v-model="form.snapshotEnabled" type="checkbox" />
              <span>{{ tt('imagegen.snapshotEnabled', '生成过程快照') }}</span>
            </label>
            <p class="field__hint">
              {{ tt('imagegen.snapshotHint', '30% 后按间隔抓拍，超上限会均匀降采样并保留末尾；会额外占用显存。') }}
            </p>
            <div v-if="form.snapshotEnabled" class="snapshot-option__grid">
              <label class="snapshot-option__interval">
                <span>{{ tt('imagegen.snapshotInterval', '快照间隔（步）') }}</span>
                <input v-model.number="form.snapshotIntervalSteps" class="input" type="number"
                  min="1" max="50" :placeholder="tt('imagegen.snapshotIntervalAuto', '自动')" />
              </label>
              <label class="snapshot-option__interval">
                <span>{{ tt('imagegen.snapshotMaxCount', '最多张数') }}</span>
                <input v-model.number="form.snapshotMaxCount" class="input" type="number"
                  min="1" max="30" />
              </label>
            </div>
            <p v-if="form.snapshotEnabled" class="field__hint">
              {{ tt('imagegen.snapshotEstimate', '预计 {n} 张（上限 {max}）', {
                n: snapshotEstimate, max: form.snapshotMaxCount || 12
              }) }}
            </p>
          </div>
          <div class="form-grid">
            <label class="field">
              <span class="field__label">{{ tt('imagegen.width', '宽度') }}</span>
              <input v-model.number="form.width" class="input" type="number" min="512"
                :max="effectiveMaxResolution" step="8" />
            </label>
            <label class="field">
              <span class="field__label">{{ tt('imagegen.height', '高度') }}</span>
              <input v-model.number="form.height" class="input" type="number" min="512"
                :max="effectiveMaxResolution" step="8" />
            </label>
            <label class="field">
              <span class="field__label">{{ tt('imagegen.steps', '步数') }}</span>
              <input v-model.number="form.steps" class="input" type="number" min="1" max="100" />
            </label>
            <label class="field">
              <span class="field__label">CFG</span>
              <input v-model.number="form.cfg" class="input" type="number" min="1" max="20" step="0.5" />
            </label>
            <label class="field">
              <span class="field__label">{{ tt('imagegen.seed', '种子') }}</span>
              <div class="seed-row">
                <input v-model.number="form.seed" class="input" type="number" min="0" :placeholder="tt('imagegen.seedAuto', '自动')" />
                <button class="btn btn--ghost btn--sm" type="button" @click="form.seed = Math.floor(Math.random() * 2147483647)">
                  {{ tt('imagegen.randomSeed', '随机') }}
                </button>
              </div>
            </label>
            <label v-if="!qwenSelected" class="field">
              <span class="field__label">{{ tt('imagegen.scheduler', '采样器') }}</span>
              <select v-model="form.scheduler" class="input">
                <option v-for="option in schedulerOptions" :key="option.value" :value="option.value">{{ option.label }}</option>
              </select>
            </label>
            <div v-else class="field">
              <span class="field__label">{{ tt('imagegen.scheduler', '采样器') }}</span>
              <div class="input input--readonly">{{ tt('imagegen.flowMatchFixed', 'FlowMatch（固定）') }}</div>
            </div>
          </div>
        </div>

        <details class="tech">
          <summary><PhCube :size="14" weight="duotone" /> {{ tt('imagegen.technical', '技术信息（只读）') }}</summary>
          <div class="tech__grid">
            <div><span>{{ tt('imagegen.baseModelId', '基模 ID') }}</span><code>{{ selectedBaseId || '—' }}</code></div>
            <div><span>{{ tt('imagegen.variantId', '变体') }}</span><code>{{ selectedVariantName || '—' }}</code></div>
            <div><span>{{ tt('imagegen.baseDigest', '基模 digest') }}</span><code>{{ form.baseDigest ? form.baseDigest.slice(0, 22) + '…' : '—' }}</code></div>
            <div><span>{{ tt('imagegen.adapterArtifactId', 'LoRA 制品 ID') }}</span><code>{{ selectedLoraId || '—' }}</code></div>
            <div><span>{{ tt('imagegen.adapterDigest', 'LoRA digest') }}</span><code>{{ form.adapterDigest ? form.adapterDigest.slice(0, 22) + '…' : '—' }}</code></div>
          </div>
        </details>

        <div v-if="isQueueFull" class="inline-warning">
          {{ tt('imagegen.queueFull', '队列已满，请等待运行中的任务完成后再提交。') }}
        </div>
        <div v-else-if="queue && queue.workerCount === 0" class="inline-warning">
          {{ tt('imagegen.queueNoWorker', '当前没有在线 worker，任务会保留在队列中，worker 上线后自动执行') }}
        </div>
        <div class="composer-footer">
          <button class="btn btn--primary submit" type="button" :disabled="!canSubmit" @click="submit">
            <PhPaperPlaneTilt :size="16" weight="fill" />
            {{ submitting ? tt('imagegen.submitting', '提交中…') : tt('imagegen.submit', '提交任务') }}
          </button>
          <p class="submit-hint">
            <PhStack :size="13" weight="duotone" />
            {{ isQueueFull ? tt('imagegen.queueFullShort', '队列已满') : tt('imagegen.submitHint', '提交后进入队列，任务串行执行') }}
          </p>
        </div>
      </section>

      <section class="panel imagegen-list">
        <div class="panel__head">
          <h2 class="panel__title">{{ tt('imagegen.tasks', '任务') }}</h2>
          <div class="task-toolbar">
            <div class="task-scope" role="group" :aria-label="tt('imagegen.scopeLabel', '任务范围')">
              <button v-for="option in scopeOptions" :key="option.value" class="task-scope__item"
                :class="{ 'is-on': scope === option.value }" type="button"
                @click="onScope(option.value)">{{ option.label }}</button>
            </div>
            <select v-model="status" class="input status-filter" @change="onFilter">
              <option v-for="option in statusOptions" :key="String(option.value)" :value="option.value">{{ option.label }}</option>
            </select>
            <div class="view-toggle" role="group" :aria-label="tt('imagegen.viewLabel', '显示方式')">
              <button class="view-toggle__item" :class="{ 'is-on': viewMode === 'cards' }"
                type="button" :title="tt('node.viewCards', '卡片')" @click="setViewMode('cards')">
                <PhSquaresFour :size="15" />
              </button>
              <button class="view-toggle__item" :class="{ 'is-on': viewMode === 'list' }"
                type="button" :title="tt('node.viewList', '列表')" @click="setViewMode('list')">
                <PhListBullets :size="15" />
              </button>
            </div>
            <button v-if="viewMode === 'list' && selectedHidableIds.length"
              class="btn btn--ghost btn--sm" type="button" @click="hideSelected">
              <PhEyeSlash :size="14" /> {{ tt('imagegen.hideSelected', '隐藏所选') }}
              ({{ selectedHidableIds.length }})
            </button>
            <button v-if="viewMode === 'list' && selectedDeletableIds.length"
              class="btn btn--danger btn--sm" type="button" @click="askBatchDelete">
              <PhTrash :size="14" /> {{ tt('imagegen.deleteSelected', '删除所选') }}
              ({{ selectedDeletableIds.length }})
            </button>
          </div>
        </div>
        <div class="task-list-body">
        <ErrorState v-if="failed" @retry="fetchList(false, true)" />
        <div v-else-if="rows.length === 0" class="empty">
          <PhImage :size="34" weight="duotone" />
          <p v-if="emptyState === 'hidden'">{{ tt('imagegen.emptyHidden', '没有已隐藏任务') }}</p>
          <p v-else-if="emptyState === 'favorite'">{{ tt('imagegen.emptyFavorite', '还没有收藏任务') }}</p>
          <p v-else-if="emptyState === 'filtered'">{{ tt('imagegen.emptyFiltered', '当前筛选没有任务') }}</p>
          <p v-else>{{ tt('imagegen.empty', '还没有图像生成任务') }}</p>
          <small v-if="emptyState === 'empty'">{{ tt('imagegen.emptyHint', '从左侧选择基模与变体，填写提示词后提交第一个任务。') }}</small>
          <small v-else-if="emptyState === 'hidden'">{{ tt('imagegen.emptyHiddenHint', '隐藏的任务会出现在这里，可随时恢复。') }}</small>
          <small v-else-if="emptyState === 'favorite'">{{ tt('imagegen.emptyFavoriteHint', '在任务详情中点击星标即可收藏。') }}</small>
          <small v-else>{{ tt('imagegen.emptyFilteredHint', '尝试清除状态筛选或切换任务范围。') }}</small>
          <button v-if="emptyState !== 'empty'" class="btn btn--ghost btn--sm" type="button" @click="clearFilters">
            {{ tt('imagegen.clearFilters', '清除筛选') }}
          </button>
        </div>
        <template v-else>
          <div v-if="viewMode === 'cards'" class="task-grid" :class="{ 'task-grid--dense': size >= 20 }">
            <article v-for="task in rows" :key="task.id" class="task-card">
              <button class="task-card__media" type="button"
                :aria-label="tt('imagegen.viewTask', '查看任务')" @click="openPreview(task)">
                <img v-if="imageUrls[task.id] || snapshotUrls[task.id]"
                  :src="imageUrls[task.id] || snapshotUrls[task.id]" :alt="task.id" loading="lazy" />
                <span v-else class="task-card__placeholder" :class="`is-${task.status}`">
                  <component :is="taskStatusIcon(task)" :size="28" />
                  <span class="task-card__placeholder-text">{{ taskStatusHint(task) }}</span>
                </span>
                <span v-if="imageUrls[task.id]" class="task-card__preview-hint">
                  <PhEye :size="16" weight="bold" />
                </span>
                <span v-else-if="snapshotUrls[task.id]" class="task-card__snapshot-badge">
                  {{ tt('imagegen.snapshotBadge', '快照 {step}/{total}', {
                    step: task.latestSnapshotStep ?? 0,
                    total: task.totalSteps ?? task.steps
                  }) }}
                </span>
              </button>
              <div class="task-card__body">
                <div class="task-card__top">
                  <div class="task-card__status">
                    <StatusTag :status="taskDisplayStatus(task)" type="imagegen" />
                    <PhStar v-if="task.favorite" :size="12" weight="fill" class="task-card__favorite"
                      :title="tt('imagegen.favorite', '收藏')" />
                    <div v-if="task.errorCode || task.errorMessage" class="task-error">
                      <button class="task-error__trigger" type="button"
                        :aria-expanded="errorBubble?.task.id === task.id"
                        :aria-label="tt('imagegen.failureReason', '失败原因')"
                        :title="tt('imagegen.failureReason', '失败原因')"
                        @mouseenter="openError(task, $event)" @mouseleave="scheduleCloseError"
                        @focus="openError(task, $event)" @blur="scheduleCloseError"
                        @click.stop="toggleError(task, $event)" @keydown.esc.stop="closeError">
                        <PhWarningCircle :size="13" weight="fill" />
                      </button>
                    </div>
                  </div>
                </div>
                <div class="task-card__model" :title="taskModelName(task)"
                  @mouseenter="showModelBubble(task, $event)" @mouseleave="hideModelBubble"
                  @focus="showModelBubble(task, $event)" @blur="hideModelBubble" tabindex="0">
                  {{ taskModelName(task) }}<PhInfo :size="11" weight="duotone" />
                </div>
                <div class="task-card__params">{{ task.width }}×{{ task.height }} · {{ task.steps }} steps · CFG {{ task.cfg }}</div>
                <div v-if="task.sourceUrl || task.hasComparisonImage || task.hasGenerationReference" class="task-card__source">
                  <a v-if="task.sourceUrl" :href="task.sourceUrl" target="_blank" rel="noopener noreferrer"
                    :title="task.sourceUrl" @click.stop>{{ task.sourceDomain || tt('imagegen.sourceDomain', '来源') }}</a>
                  <span v-if="task.hasComparisonImage" class="task-card__source-badge">{{ tt('imagegen.hasComparisonImage', '有对照图') }}</span>
                  <span v-if="task.hasGenerationReference" class="task-card__source-badge is-generation">{{ tt('imagegen.hasGenerationReference', '有生成参考') }}</span>
                  <span v-else-if="task.comparisonStatus === 'pending'" class="task-card__source-badge is-pending">
                    {{ tt('imagegen.sourceImporting', '对照图导入中') }}
                  </span>
                  <span v-else-if="task.comparisonStatus === 'failed'" class="task-card__source-badge is-failed">
                    {{ tt('imagegen.sourceFailed', '对照图未导入') }}
                  </span>
                </div>
                <div v-if="isActiveTask(task)" class="task-progress">
                  <div class="task-progress__bar"><i :style="{ width: `${task.progress}%` }" /></div>
                  <span>{{ taskProgressLabel(task) }}</span>
                  <span v-if="taskEtaLabel(task)" class="task-progress__eta">{{ taskEtaLabel(task) }}</span>
                </div>
                <div class="task-card__time">
                  <span><PhClock :size="11" /> {{ taskTimeLabel(task) }}</span>
                  <span v-if="task.workerId" :title="task.workerId"><PhTimer :size="11" /> {{ task.workerId.slice(-8) }}</span>
                </div>
                <div class="task-card__actions">
                  <button class="btn btn--ghost btn--sm" type="button" @click="openPreview(task)">
                    <PhEye :size="14" /> {{ imageUrls[task.id] ? tt('imagegen.preview', '预览') : tt('imagegen.viewTask', '查看任务') }}
                  </button>
                  <button class="btn btn--ghost btn--sm task-card__reuse" type="button"
                    :aria-label="tt('imagegen.reuse', '复用参数')"
                    :title="tt('imagegen.reuse', '复用参数')" @click="reuseTask(task)">
                    <PhRepeat :size="14" />
                  </button>
                  <button v-if="canRetry(task)" class="btn btn--ghost btn--sm" type="button"
                    :title="tt('common.retry', '重试')" @click="askRetry(task)">
                    <PhArrowsClockwise :size="14" />
                  </button>
                  <button v-if="canHide(task)" class="btn btn--ghost btn--sm" type="button"
                    :title="tt('imagegen.hide', '隐藏')" @click="hideTask(task)">
                    <PhEyeSlash :size="14" />
                  </button>
                  <button v-if="canUnhide(task)" class="btn btn--ghost btn--sm" type="button"
                    :title="tt('imagegen.unhide', '恢复')" @click="unhideTask(task)">
                    <PhArrowCounterClockwise :size="14" />
                  </button>
                  <button v-if="canCancel(task)" class="btn btn--ghost btn--sm task-card__cancel" type="button" @click="askCancel(task)">
                    <PhX :size="14" /> {{ tt('common.cancel', '取消') }}
                  </button>
                  <button v-else-if="canDelete(task)" class="btn btn--ghost btn--sm task-card__delete"
                    type="button" :aria-label="tt('common.delete', '删除')"
                    :title="tt('common.delete', '删除')" @click="askDelete(task)">
                    <PhTrash :size="14" />
                  </button>
                </div>
              </div>
            </article>
          </div>

          <DataTable v-else v-model:selected="selected" class="task-table" :columns="columns"
            :rows="rows" :loading="loading" row-key="id" selectable dense :select-width="16"
            @row-click="openPreview">
            <template #cell-id="{ value, row }">
              <div class="task-content-cell">
                <div class="task-prompt-line">
                  <span class="task-prompt" tabindex="0"
                    @mouseenter="showPromptBubble(row, $event)" @mouseleave="hidePromptBubble"
                    @focus="showPromptBubble(row, $event)" @blur="hidePromptBubble">
                    {{ row.promptSummary || '—' }}
                  </span>
                  <button class="task-prompt-copy" type="button"
                    :aria-label="tt('imagegen.copyPrompt', '复制提示词')"
                    :title="tt('imagegen.copyPrompt', '复制提示词')"
                    :disabled="!row.prompt && !row.promptSummary"
                    @click.stop="copyPrompt(row)">
                    <PhCopy :size="11" />
                  </button>
                  <button class="task-prompt-eye" type="button"
                    :aria-label="tt('imagegen.viewTask', '查看任务')"
                    :title="tt('imagegen.viewTask', '查看任务')"
                    @click.stop="openPreview(row)"
                    @mouseenter="showTaskThumb(row, $event)" @mouseleave="hideTaskThumb"
                    @focus="showTaskThumb(row, $event)" @blur="hideTaskThumb">
                    <PhEye :size="12" />
                  </button>
                </div>
                <button class="task-id" type="button" :title="row.id" @click.stop="copyTaskId(row)">
                  <code>{{ String(value) }}</code>
                  <PhCopy :size="11" />
                </button>
              </div>
            </template>
            <template #cell-status="{ row }">
              <div class="task-list-status">
                <StatusTag :status="taskDisplayStatus(row)" type="imagegen" />
                <span v-if="row.status === 'queued' && row.recoveryCount > 0"
                  class="task-recovery">{{ tt('imagegen.recovering', '自动恢复中') }}</span>
                <button v-if="row.errorCode || row.errorMessage" class="task-error__trigger"
                  type="button" :aria-label="tt('imagegen.failureReason', '失败原因')"
                  :title="tt('imagegen.failureReason', '失败原因')"
                  @mouseenter="openError(row, $event)" @mouseleave="scheduleCloseError"
                  @focus="openError(row, $event)" @blur="scheduleCloseError"
                  @click.stop="toggleError(row, $event)" @keydown.esc.stop="closeError">
                  <PhWarningCircle :size="13" weight="fill" />
                </button>
              </div>
            </template>
            <template #cell-progress="{ row }">
              <div v-if="isActiveTask(row)" class="task-list-progress">
                <div class="task-list-progress__bar"><i :style="{ width: `${row.progress}%` }" /></div>
                <span>{{ taskProgressLabel(row) }}</span>
              </div>
              <span v-else class="task-list-muted">{{ taskTimeLabel(row) }}</span>
            </template>
            <template #cell-modelId="{ row }">
              <div class="task-model-cell" :title="taskModelName(row)"
                @mouseenter="showModelBubble(row, $event)" @mouseleave="hideModelBubble"
                @focus="showModelBubble(row, $event)" @blur="hideModelBubble" tabindex="0">
                <span>{{ taskModelName(row) }}<PhInfo :size="11" weight="duotone" /></span>
                <small>{{ row.width }}×{{ row.height }} · {{ row.steps }} steps</small>
              </div>
            </template>
            <template #cell-createdAt="{ row }">
              <span class="task-submitted">{{ taskSubmittedLabel(row) }}</span>
            </template>
            <template #cell-actions="{ row }">
              <div class="task-row-actions">
                <button class="task-action" type="button"
                  :aria-label="imageUrls[row.id] ? tt('imagegen.preview', '预览') : tt('imagegen.viewTask', '查看任务')"
                  :title="imageUrls[row.id] ? tt('imagegen.preview', '预览') : tt('imagegen.viewTask', '查看任务')"
                  @click.stop="openPreview(row)"
                  @mouseenter="showTaskThumb(row, $event)" @mouseleave="hideTaskThumb"
                  @focus="showTaskThumb(row, $event)" @blur="hideTaskThumb">
                  <PhEye :size="15" />
                </button>
                <button class="task-action" type="button"
                  :aria-label="tt('imagegen.reuse', '复用参数')"
                  :title="tt('imagegen.reuse', '复用参数')" @click.stop="reuseTask(row)">
                  <PhRepeat :size="14" />
                </button>
                <button class="task-action" type="button" :aria-label="tt('common.copy', '复制')"
                  :title="tt('common.copy', '复制')" @click.stop="copyTaskId(row)">
                  <PhCopy :size="15" />
                </button>
                <button v-if="canRetry(row)" class="task-action" type="button"
                  :aria-label="tt('common.retry', '重试')" :title="tt('common.retry', '重试')"
                  @click.stop="askRetry(row)">
                  <PhArrowsClockwise :size="15" />
                </button>
                <button v-if="canHide(row)" class="task-action" type="button"
                  :aria-label="tt('imagegen.hide', '隐藏')" :title="tt('imagegen.hide', '隐藏')"
                  @click.stop="hideTask(row)">
                  <PhEyeSlash :size="15" />
                </button>
                <button v-if="canUnhide(row)" class="task-action" type="button"
                  :aria-label="tt('imagegen.unhide', '恢复')" :title="tt('imagegen.unhide', '恢复')"
                  @click.stop="unhideTask(row)">
                  <PhArrowCounterClockwise :size="15" />
                </button>
                <button v-if="canCancel(row)" class="task-action task-action--danger" type="button"
                  :aria-label="tt('common.cancel', '取消')" :title="tt('common.cancel', '取消')"
                  @click.stop="askCancel(row)">
                  <PhX :size="15" />
                </button>
                <button v-else-if="canDelete(row)" class="task-action task-action--danger" type="button"
                  :aria-label="tt('common.delete', '删除')" :title="tt('common.delete', '删除')"
                  @click.stop="askDelete(row)">
                  <PhTrash :size="15" />
                </button>
              </div>
            </template>
          </DataTable>
        </template>
        </div>
        <PaginationBar v-model:page="page" :size="size" :sizes="PAGE_SIZES" :total="total"
          @update:page="fetchList()" @update:size="onSizeChange" />
      </section>
    </div>

    <ImageGenPreview v-model:visible="preview.visible" :tasks="previewTasks" :image-urls="imageUrls"
      :model-names="baseNameDictionary" :variant-names="variantNames"
      :adapter-names="adapterNames" :start-id="preview.taskId"
      :anchor-version="preview.anchor" @request-image="loadPreviewImage" @reuse="reuseTask"
      @regenerate="askRegenerate" @favorite="onFavorite" />

    <Teleport to="body">
      <div v-if="errorBubble" class="error-popover" role="tooltip"
        :style="{ left: `${errorBubble.left}px`, top: `${errorBubble.top}px` }"
        @mouseenter="cancelCloseError" @mouseleave="scheduleCloseError">
        <strong>{{ errorCodeLabel(errorBubble.task.errorCode, errorBubble.task.errorMessage) }}</strong>
        <p>{{ errorBubble.task.errorMessage || tt('imagegen.unknownError', '未提供详细原因') }}</p>
        <button v-if="['4202', 'MEMORY_INSUFFICIENT'].includes(String(errorBubble.task.errorCode))" type="button" class="link"
          @click="askRegenerate(errorBubble.task); closeError()">{{ tt('imagegen.regenerate', '再次生成') }}</button>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="promptBubble" class="task-prompt-popover" role="tooltip"
        :style="{ left: `${promptBubble.left}px`, top: `${promptBubble.top}px` }">
        <p>{{ promptBubble.task.prompt }}</p>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="modelBubble" class="task-model-popover" role="tooltip"
        :style="{ left: `${modelBubble.left}px`, top: `${modelBubble.top}px` }">
        <strong>{{ taskModelName(modelBubble.task) }}</strong>
        <p v-if="taskVariantLabel(modelBubble.task)">{{ taskVariantLabel(modelBubble.task) }}</p>
        <p>{{ modelBubble.task.width }}×{{ modelBubble.task.height }} · {{ modelBubble.task.steps }} steps · CFG {{ modelBubble.task.cfg }}</p>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="promptEditorVisible" class="prompt-editor-mask" @click.self="promptEditorVisible = false">
        <section class="prompt-editor" role="dialog" aria-modal="true"
          :aria-label="tt('imagegen.promptEditorTitle', '编辑提示词')">
          <header>
            <h3>{{ tt('imagegen.promptEditorTitle', '编辑提示词') }}</h3>
            <button class="btn btn--ghost btn--sm" type="button" @click="promptEditorVisible = false">
              <PhX :size="15" />
            </button>
          </header>
          <textarea v-model="promptDraft" class="input textarea" rows="16" />
          <footer>
            <span class="field__hint">{{ promptDraft.length }} {{ tt('imagegen.characters', '字') }}</span>
            <button class="btn btn--ghost" type="button" @click="clearPromptEditor">{{ tt('imagegen.clear', '清空') }}</button>
            <button class="btn btn--ghost" type="button" @click="promptEditorVisible = false">{{ tt('common.cancel', '取消') }}</button>
            <button class="btn btn--primary" type="button" @click="applyPromptEditor">{{ tt('common.confirm', '确认') }}</button>
          </footer>
        </section>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="thumbPreview" class="task-thumb-popover" role="tooltip"
        :style="{ left: `${thumbPreview.left}px`, top: `${thumbPreview.top}px` }">
        <img v-if="taskThumbUrl(thumbPreview.task)" :src="taskThumbUrl(thumbPreview.task)"
          :alt="thumbPreview.task.id" />
        <span v-else>{{ tt('imagegen.noThumbnail', '暂无图像') }}</span>
      </div>
    </Teleport>

    <ConfirmDialog :visible="confirm.visible" :title="tt('imagegen.cancelTitle', '取消任务')"
      :message="tt('imagegen.cancelMessage', '确定取消该图像生成任务？')"
      :confirm-text="tt('imagegen.cancelConfirmAction', '确认取消')"
      :cancel-text="tt('common.back', '返回')" danger
      @update:visible="(v: boolean) => (confirm.visible = v)" @confirm="doCancel" />

    <ConfirmDialog :visible="deleteConfirm.visible" :title="tt('imagegen.deleteTitle', '删除任务')"
      :message="deleteConfirm.ids.length > 1
        ? tt('imagegen.deleteBatchMessage', '确定删除选中的 {n} 个失败/取消任务？快照也会被清理。', { n: deleteConfirm.ids.length })
        : tt('imagegen.deleteMessage', '确定删除该任务？快照和输出对象会被清理，且不可恢复。')"
      :confirm-text="tt('common.delete', '删除')" :cancel-text="tt('common.cancel', '取消')" danger
      @update:visible="(v: boolean) => (deleteConfirm.visible = v)" @confirm="doDelete" />

    <ConfirmDialog :visible="regenerateConfirm.visible" :title="tt('imagegen.regenerateTitle', '再次生成')"
      :message="tt('imagegen.regenerateMessage', '将使用原任务参数和固定 seed 创建新任务，并消耗一次生成额度，确定继续？')"
      :confirm-text="tt('imagegen.regenerate', '再次生成')" :cancel-text="tt('common.cancel', '取消')"
      @update:visible="(v: boolean) => (regenerateConfirm.visible = v)" @confirm="doRegenerate" />

    <ConfirmDialog :visible="retryConfirm.visible" :title="tt('imagegen.retryTitle', '重试任务')"
      :message="tt('imagegen.retryMessage', '重试会复制原任务参数并消耗一次生成额度，确定继续？')"
      :confirm-text="tt('common.retry', '重试')" :cancel-text="tt('common.cancel', '取消')"
      @update:visible="(v: boolean) => (retryConfirm.visible = v)" @confirm="doRetry" />
  </div>
</template>

<style scoped>
.imagegen-page { display: flex; flex-direction: column; gap: var(--space-4); height: calc(100vh - 120px); min-height: 0; }
.queue-pill { display: inline-flex; align-items: center; gap: var(--space-1); padding: 0 var(--space-2); height: 30px; border: 1px solid var(--border); border-radius: var(--radius-sm); color: var(--text-secondary); font-size: var(--fs-small); }
.queue-pill__sep { color: var(--text-tertiary); }
.imagegen-layout { display: grid; grid-template-columns: minmax(360px, 460px) minmax(0, 1fr); gap: var(--space-4); align-items: stretch; min-height: 0; flex: 1; }
.imagegen-layout--list { grid-template-columns: minmax(360px, 400px) minmax(0, 1fr); }
.panel { border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-elevated); padding: var(--space-4); min-height: 0; display: flex; flex-direction: column; }
.imagegen-form { overflow-y: auto; overscroll-behavior: contain; }
.imagegen-list { min-height: 0; }
.task-list-body { flex: 1; min-height: 0; overflow-y: auto; overscroll-behavior: contain; padding-right: 2px; }
.composer-footer { position: sticky; bottom: 0; z-index: 3; margin-top: auto; padding-top: var(--space-3); background: var(--bg-elevated); box-shadow: 0 -8px 16px var(--bg-elevated); }
.submit { margin-top: 0; }
.panel__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); margin-bottom: var(--space-3); }
.panel__title { margin: 0; font-size: var(--fs-h3); color: var(--text-primary); display: flex; align-items: center; gap: 6px; }
.task-toolbar { display: flex; align-items: center; justify-content: flex-end; gap: 6px; flex-wrap: wrap; min-width: 0; }
.task-scope, .view-toggle { display: inline-flex; align-items: center; padding: 2px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-base); }
.task-scope__item, .view-toggle__item { appearance: none; border: 0; background: transparent; color: var(--text-tertiary); font: inherit; font-size: var(--fs-caption); cursor: pointer; border-radius: calc(var(--radius-sm) - 2px); }
.task-scope__item { height: 26px; padding: 0 8px; white-space: nowrap; }
.view-toggle__item { width: 28px; height: 26px; display: inline-flex; align-items: center; justify-content: center; }
.task-scope__item:hover, .view-toggle__item:hover { color: var(--text-primary); }
.task-scope__item.is-on, .view-toggle__item.is-on { background: var(--bg-elevated); color: var(--color-primary); box-shadow: var(--shadow-sm); }
.task-table { flex: 1; min-height: 0; }
.task-table :deep(.data-table__table) { font-size: 12px; }
.task-table :deep(.data-table__table th) { height: 40px; font-size: 12px; }
.task-table :deep(.data-table__table td) { height: 52px; padding-top: 5px; padding-bottom: 5px; }
.task-table :deep(.status-tag) { font-size: 11px; }
.task-table :deep(.data-table__table td:first-child) { vertical-align: middle; }
.task-content-cell { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.task-prompt-line { display: flex; align-items: center; gap: 3px; min-width: 0; }
.task-prompt { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--text-secondary); font-size: 11px; line-height: 1.25; cursor: help; outline: none; }
.task-prompt:focus-visible { color: var(--color-primary); text-decoration: underline; }
.task-prompt-copy { flex: none; width: 16px; height: 16px; display: inline-flex; align-items: center; justify-content: center; padding: 0; border: 0; border-radius: 3px; background: transparent; color: var(--text-tertiary); cursor: pointer; }
.task-prompt-copy:hover:not(:disabled) { color: var(--color-primary); background: var(--bg-hover); }
.task-prompt-copy:disabled { opacity: 0.35; cursor: not-allowed; }
.task-prompt-eye { flex: none; width: 16px; height: 16px; display: inline-flex; align-items: center; justify-content: center; padding: 0; border: 0; border-radius: 3px; background: transparent; color: var(--text-tertiary); cursor: pointer; }
.task-prompt-eye:hover, .task-prompt-eye:focus-visible { color: var(--color-primary); background: var(--bg-hover); }
.task-id { display: flex; align-items: center; gap: 4px; max-width: 100%; padding: 0; border: 0; background: transparent; color: var(--text-tertiary); font: inherit; cursor: pointer; }
.task-id code { font-family: var(--font-mono); font-size: 11px; line-height: 1.2; }
.task-id:hover { color: var(--color-primary); }
.task-model-cell { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.task-model-cell span { font-size: 12px; line-height: 1.25; }
.task-model-cell small { color: var(--text-tertiary); font-size: 11px; line-height: 1.25; }
.task-model-cell span, .task-model-cell small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.task-list-status { display: inline-flex; align-items: center; gap: 4px; }
.task-recovery { color: var(--color-warning); font-size: 11px; white-space: nowrap; }
.task-submitted { color: var(--text-tertiary); font-family: var(--font-mono); font-size: 11px; white-space: nowrap; font-variant-numeric: tabular-nums; }
.task-list-progress { display: flex; flex-direction: column; gap: 3px; min-width: 0; color: var(--text-secondary); font-size: 11px; font-variant-numeric: tabular-nums; white-space: nowrap; }
.task-list-progress__bar { height: 4px; border-radius: 999px; overflow: hidden; background: var(--bg-muted); }
.task-list-progress__bar i { display: block; height: 100%; border-radius: inherit; background: var(--color-primary); transition: width var(--transition-fast); }
.task-list-muted { color: var(--text-tertiary); }
.task-row-actions { display: flex; align-items: center; justify-content: flex-end; gap: 2px; }
.task-action { width: 32px; height: 32px; display: inline-flex; align-items: center; justify-content: center; padding: 0; border: 1px solid transparent; border-radius: var(--radius-sm); background: transparent; color: var(--text-secondary); cursor: pointer; }
.task-action:hover { border-color: var(--border); background: var(--bg-hover); color: var(--color-primary); }
.task-action--danger:hover { border-color: var(--color-danger); background: var(--color-danger-soft); color: var(--color-danger); }
.task-prompt-popover { position: fixed; z-index: 1200; width: min(360px, calc(100vw - 16px)); max-height: 220px; overflow-y: auto; padding: var(--space-2) var(--space-3); border: 1px solid var(--border-strong); border-radius: var(--radius-md); background: var(--bg-elevated); box-shadow: var(--shadow-lg); color: var(--text-secondary); font-size: var(--fs-small); line-height: 1.55; pointer-events: none; }
.task-prompt-popover p { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
.task-thumb-popover { position: fixed; z-index: 1200; width: 180px; min-height: 100px; display: flex; align-items: center; justify-content: center; padding: 4px; border: 1px solid var(--border-strong); border-radius: var(--radius-md); background: var(--bg-elevated); box-shadow: var(--shadow-lg); pointer-events: none; }
.task-thumb-popover img { display: block; width: 100%; height: auto; max-height: 180px; object-fit: contain; border-radius: var(--radius-sm); }
.task-thumb-popover span { color: var(--text-tertiary); font-size: var(--fs-caption); }
.task-model-popover { position: fixed; z-index: 1200; width: min(320px, calc(100vw - 16px)); padding: var(--space-2) var(--space-3); border: 1px solid var(--border-strong); border-radius: var(--radius-md); background: var(--bg-elevated); box-shadow: var(--shadow-lg); color: var(--text-secondary); font-size: var(--fs-small); line-height: 1.5; pointer-events: none; }
.task-model-popover strong { display: block; color: var(--text-primary); }
.task-model-popover p { margin: 3px 0 0; overflow-wrap: anywhere; }
.field__label-row { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); }
.textarea-expand { width: 24px; height: 24px; display: inline-flex; align-items: center; justify-content: center; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-base); color: var(--text-tertiary); cursor: pointer; }
.textarea-expand:hover { color: var(--color-primary); border-color: var(--color-primary); }
.prompt-editor-mask { position: fixed; inset: 0; z-index: 1500; display: flex; align-items: center; justify-content: center; padding: var(--space-4); background: rgb(0 0 0 / 42%); }
.prompt-editor { width: min(760px, calc(100vw - 32px)); max-height: calc(100vh - 48px); display: flex; flex-direction: column; gap: var(--space-3); padding: var(--space-4); border-radius: var(--radius-lg); background: var(--bg-elevated); box-shadow: var(--shadow-lg); }
.prompt-editor header, .prompt-editor footer { display: flex; align-items: center; gap: var(--space-2); }
.prompt-editor header h3 { flex: 1; margin: 0; font-size: var(--fs-title); }
.prompt-editor textarea { flex: 1; min-height: 320px; resize: vertical; }
.prompt-editor footer .field__hint { margin-right: auto; }
.task-card__favorite { color: var(--color-warning); flex: none; }
.task-card__reuse { color: var(--color-primary); }
.task-card__delete { color: var(--color-danger); }
.task-card__delete:hover { border-color: var(--color-danger); color: var(--color-danger); background: var(--color-danger-soft); }
.panel__hint { margin: 4px 0 0; color: var(--text-tertiary); font-size: var(--fs-caption); }
.composer-section { display: flex; flex-direction: column; gap: var(--space-3); padding: var(--space-4) 0; border-top: 1px solid var(--border); }
.composer-section:first-of-type { border-top: 0; padding-top: 0; }
.section-head { display: flex; align-items: center; gap: 6px; color: var(--text-secondary); font-size: var(--fs-small); font-weight: var(--fw-semibold); }
.selection-card { border: 1px solid var(--border); border-left: 3px solid var(--color-primary); border-radius: var(--radius-sm); background: var(--bg-base); padding: var(--space-2) var(--space-3); }
.selection-card__title { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); color: var(--text-primary); font-size: var(--fs-small); font-weight: var(--fw-medium); }
.selection-card__meta { color: var(--text-tertiary); font-size: var(--fs-caption); margin-top: 4px; }
.badge { display: inline-flex; align-items: center; height: 20px; padding: 0 6px; border-radius: 999px; font-size: 11px; font-weight: var(--fw-medium); }
.badge--success { color: var(--color-success); background: var(--color-success-soft); }
.form-grid { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-3); }
.preset-row { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.chip { border: 1px solid var(--border); background: var(--bg-surface); color: var(--text-secondary); border-radius: 999px; padding: 4px 10px; font: inherit; font-size: var(--fs-caption); cursor: pointer; }
.chip:hover { border-color: var(--color-primary); color: var(--color-primary); }
.chip--active { border-color: var(--color-primary); color: var(--color-primary); background: var(--color-primary-soft); }
.seed-row { display: flex; gap: 6px; }
.seed-row .input { min-width: 0; }
.snapshot-option { display: flex; flex-direction: column; gap: 4px; padding: var(--space-2) var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-base); }
.snapshot-option__toggle { display: flex; align-items: center; gap: 6px; color: var(--text-secondary); font-size: var(--fs-small); cursor: pointer; }
.snapshot-option__interval { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.snapshot-option__grid { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-2); }
.snapshot-option__interval .input { width: 96px; }
.tech { margin-top: var(--space-2); border-top: 1px solid var(--border); padding-top: var(--space-3); }
.tech summary { display: flex; align-items: center; gap: 6px; color: var(--text-tertiary); font-size: var(--fs-caption); cursor: pointer; list-style: none; }
.tech summary::-webkit-details-marker { display: none; }
.tech__grid { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-2); margin-top: var(--space-2); }
.tech__grid div { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.tech__grid span { color: var(--text-tertiary); font-size: 11px; }
.tech__grid code { color: var(--text-secondary); font-size: 11px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.inline-empty, .inline-warning { border-radius: var(--radius-sm); padding: var(--space-2); font-size: var(--fs-caption); }
.inline-empty { color: var(--text-tertiary); background: var(--bg-base); }
.inline-empty a { color: var(--color-primary); margin-inline-start: 4px; }
.inline-warning { color: var(--color-warning); background: var(--color-warning-soft); }
.submit-hint { display: flex; align-items: center; justify-content: center; gap: 4px; margin: 8px 0 0; color: var(--text-tertiary); font-size: var(--fs-caption); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field--full { grid-column: 1 / -1; }
.field__label { color: var(--text-secondary); font-size: var(--fs-small); }
.field__hint { margin: 0; color: var(--text-tertiary); font-size: var(--fs-small); line-height: 1.5; }
.input { width: 100%; box-sizing: border-box; padding: 8px 10px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); font: inherit; }
.input:focus { outline: 2px solid var(--color-primary-soft); border-color: var(--color-primary); }
.textarea { resize: vertical; min-height: 64px; }
.input--readonly { display: flex; align-items: center; color: var(--text-secondary); background: var(--bg-base); }
.submit { width: 100%; margin-top: auto; }
.status-filter { width: 130px; }
.imagegen-list { min-height: 0; }
.task-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: var(--space-2); align-content: start; }
.task-grid--dense .task-card__media { max-height: clamp(88px, 10vh, 120px); }
.task-card { min-width: 0; border: 1px solid var(--border); border-radius: var(--radius-md); overflow: hidden; background: var(--bg-surface); display: flex; flex-direction: column; transition: border-color var(--transition-fast), box-shadow var(--transition-fast); }
.task-card:hover { border-color: var(--border-strong); box-shadow: var(--shadow-sm); }
.task-card__media { position: relative; appearance: none; border: 0; padding: 0; width: 100%; aspect-ratio: 1; max-height: clamp(112px, 16vh, 168px); background: var(--bg-base); cursor: zoom-in; display: flex; align-items: center; justify-content: center; overflow: hidden; border-radius: var(--radius-md) var(--radius-md) 0 0; }
.task-card__media:disabled { cursor: default; }
.task-card__media img { width: 100%; height: 100%; object-fit: contain; display: block; }
.task-card__preview-hint { position: absolute; top: 6px; right: 6px; width: 26px; height: 26px; display: inline-flex; align-items: center; justify-content: center; border-radius: 50%; background: color-mix(in srgb, var(--bg-base) 74%, transparent); color: var(--text-primary); opacity: 0; transition: opacity var(--transition-fast); }
.task-card__snapshot-badge { position: absolute; top: 6px; left: 6px; padding: 2px 6px; border-radius: 999px; background: color-mix(in srgb, var(--bg-base) 82%, transparent); color: var(--text-secondary); font-size: 10px; line-height: 1.4; }
.task-card__media:hover .task-card__preview-hint, .task-card__media:focus-visible .task-card__preview-hint { opacity: 1; }
.task-card__placeholder { display: flex; flex-direction: column; align-items: center; gap: 4px; color: var(--text-tertiary); }
.task-card__placeholder-text { font-size: 10px; }
.task-card__placeholder.is-queued { color: var(--color-warning); }
.task-card__placeholder.is-running, .task-card__placeholder.is-postprocessing, .task-card__placeholder.is-loading { color: var(--color-primary); }
.task-card__placeholder.is-failed { color: var(--color-danger); }
.task-card__placeholder.is-succeeded { color: var(--color-success); }
.task-card__body { min-width: 0; flex: 1; padding: 6px 8px 8px; display: flex; flex-direction: column; gap: 3px; line-height: 1.2; }
.task-card__top { display: flex; align-items: center; justify-content: space-between; gap: 4px; min-width: 0; }
.task-card__status { min-width: 0; display: flex; align-items: center; gap: 4px; }
.task-card__status :deep(.status-tag) { height: 20px; padding: 0 5px; gap: 2px; font-size: 10px; }
.task-card__status :deep(.status-tag__icon) { width: 12px; height: 12px; }
.task-card__model { display: inline-flex; align-items: center; gap: 3px; min-width: 0; color: var(--text-primary); font-size: 11px; font-weight: var(--fw-medium); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; cursor: help; outline: none; }
.task-card__model:focus-visible { color: var(--color-primary); text-decoration: underline; }
.task-card__params { color: var(--text-tertiary); font-size: 10px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.task-progress { display: flex; flex-direction: column; gap: 2px; padding-top: 2px; color: var(--text-secondary); font-size: 10px; font-variant-numeric: tabular-nums; }
.task-progress__bar { height: 4px; border-radius: 999px; overflow: hidden; background: var(--bg-muted); }
.task-progress__bar i { display: block; height: 100%; border-radius: inherit; background: var(--color-primary); transition: width var(--transition-fast); }
.task-progress__eta { color: var(--text-tertiary); }

.source-field { display: flex; flex-direction: column; gap: var(--space-1); }
.source-upload { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-2); }
.source-upload__input { display: none; }
.source-upload__name { max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--text-secondary); font-size: var(--fs-small); }
.source-preview { display: flex; align-items: center; gap: var(--space-2); margin-top: var(--space-1); }
.source-preview img { width: 72px; height: 72px; object-fit: cover; border: 1px solid var(--border); border-radius: var(--radius-sm); }
.source-preview span { color: var(--text-tertiary); font-size: var(--fs-caption); }
.task-card__source { display: flex; align-items: center; gap: 4px; min-width: 0; font-size: 10px; color: var(--text-tertiary); }
.task-card__source a { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--color-primary); text-decoration: none; }
.task-card__source a:hover { text-decoration: underline; }
.task-card__source-badge { flex: none; padding: 0 4px; border-radius: 999px; background: var(--color-primary-soft); color: var(--color-primary); font-size: 9px; line-height: 15px; }
.task-card__source-badge.is-pending { background: var(--color-warning-soft); color: var(--color-warning); }
.task-card__source-badge.is-failed { background: var(--color-danger-soft); color: var(--color-danger); }
.task-card__source-badge.is-generation { background: var(--color-warning-soft); color: var(--color-warning); }
.task-card__time { display: flex; flex-direction: column; gap: 1px; font-size: calc(var(--fs-small) * 0.75); line-height: 1.25; color: var(--text-tertiary); font-variant-numeric: tabular-nums; }
.task-card__time span { display: flex; align-items: center; gap: 3px; min-width: 0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.task-card__actions { display: flex; align-items: center; gap: 4px; min-width: 0; margin-top: auto; padding-top: 2px; }
.task-card__actions > * { flex: none; }
.task-card__actions > .btn:first-child { flex: 1 1 auto; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.task-card__actions .btn { height: 32px; min-width: 32px; padding: 0 7px; font-size: 11px; }
.task-card__actions .task-card__delete { width: 32px; padding: 0; }
.task-card__cancel { margin-inline-start: auto; color: var(--color-danger); }
.task-card__cancel:hover { border-color: var(--color-danger); color: var(--color-danger); background: var(--color-danger-soft); }
.task-error { position: relative; display: inline-flex; min-width: 0; }
.task-error__trigger { display: inline-flex; align-items: center; justify-content: center; width: 18px; height: 18px; padding: 0; border: 0; background: transparent; color: var(--color-danger); font: inherit; cursor: pointer; }
.task-error__trigger:hover, .task-error__trigger:focus-visible { color: var(--color-danger); filter: brightness(0.82); }
.error-popover { position: fixed; z-index: 1200; width: min(260px, calc(100vw - 16px)); max-height: 180px; overflow-y: auto; padding: var(--space-2) var(--space-3); border: 1px solid var(--color-danger); border-radius: var(--radius-sm); background: var(--bg-elevated); box-shadow: var(--shadow-lg); color: var(--text-secondary); font-size: var(--fs-small); }
.error-popover strong { display: block; margin-bottom: 3px; color: var(--color-danger); font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 10px; }
.error-popover p { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
.empty { min-height: 260px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: var(--space-2); color: var(--text-tertiary); }
.spin { animation: spin 1s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
@media (max-width: 1024px) {
  .imagegen-page { height: auto; }
  .imagegen-layout { grid-template-columns: 1fr; }
  .imagegen-form { overflow: visible; }
  .composer-footer { position: sticky; bottom: var(--space-3); }
}
@media (min-width: 1025px) and (max-height: 840px) { .task-card__media { max-height: clamp(80px, 12vh, 116px); } .task-card__params { display: none; } }
@media (max-width: 640px) {
  .form-grid, .tech__grid { grid-template-columns: 1fr; }
  .task-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 420px) { .task-grid { grid-template-columns: 1fr; } }
</style>
