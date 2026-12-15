<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 训练创建向导（P2，ADR-0014）。
 *
 * 6 步：基本信息 / 模型选择 / 数据准备 / 训练编排 / 资源调度 / 作业输出；
 * 配方 schema 驱动超参；缺基模/数据集走前置准备抽屉；草稿自动保存。
 */
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhArrowRight, PhCheckCircle, PhPlus, PhRocket, PhDatabase, PhCube, PhShuffle, PhPackage } from '@phosphor-icons/vue'
import { PageHeader, StatusChip } from '@/components/common'
import { useTrainingWizardStore, WIZARD_STEPS } from '@/stores/trainingWizard'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'
import { readableRuntimeError } from '@/utils/runtimeError'
import WizardStepper from './WizardStepper.vue'
import HyperparamForm from './HyperparamForm.vue'
import PrepareDrawer from './PrepareDrawer.vue'
import SizeRangeSlider from './SizeRangeSlider.vue'
import HintBubble from './HintBubble.vue'
import ValidateDialog from './ValidateDialog.vue'
import ResourcePicker, { type ResourceOption } from '@/components/pipeline/ResourcePicker.vue'
import type { TrainingMethod } from '@/api/types'
import type { Node } from '@/api/nodes'

const router = useRouter()
const route = useRoute()
const toast = useToast()
const { formatBytes } = useLocale()
const w = useTrainingWizardStore()

const methods: TrainingMethod[] = ['lora', 'qlora', 'full', 'dpo', 'pretrain']
const drawer = ref<{ visible: boolean; kind: 'base-model' | 'dataset' }>({ visible: false, kind: 'base-model' })
/** 校验对话框。 */
const validateVisible = ref(false)
const validatePayload = computed(() => w.buildBody())
const validateContext = computed(() => ({
  gpuCountMax: gpuCountMax.value,
  hasNodes: w.nodes.length > 0,
  nodeFitFits: w.nodeFit ? w.nodeFit.fits : null,
  runtimeAvailable: w.runtimeImages?.resolved ? w.runtimeImages.resolved.available : undefined
}))
/** 运行时镜像构建：内容策略与进行中状态。 */
const runtimeContent = ref('standard')
const building = ref(false)

/** 触发运行时镜像构建（轮询进度）。 */
async function onBuildRuntimeImage(): Promise<void> {
  building.value = true
  try {
    await w.startRuntimeImageBuild(runtimeContent.value)
    toast.info(tt('trainingWizard.buildSubmitted', '已提交构建，进度见下方'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    building.value = false
  }
}
const isEdit = computed(() => w.editMode)
const isView = computed(() => w.viewMode)
const hydrating = ref(false)
const pageTitle = computed(() => isView.value
  ? tt('trainingWizard.viewTitle', '查看训练配置')
  : isEdit.value
    ? tt('trainingWizard.editTitle', '编辑训练任务（向导）')
    : tt('trainingWizard.title', '创建训练任务（向导）'))

/** 字段组锁定原因（编辑态且状态不允许时非空）。 */
function lockReason(group: 'data' | 'sched' | 'output'): string {
  if (isView.value) return tt('trainingWizard.readonly', '只读模式，仅供查看')
  if (!isEdit.value) return ''
  if (group === 'data' && !w.canEditDataModel) return tt('trainingWizard.lockData', '已开始的任务不可更换基模/数据集/变体')
  if (group === 'output' && !w.canEditOutput) return tt('trainingWizard.lockOutput', '已开始的任务不可修改输出名/路径')
  if (group === 'sched' && !w.canEditScheduling) return tt('trainingWizard.lockSched', '运行中的任务仅可编辑名称/描述/标签/优先级')
  return ''
}

onMounted(async () => {
  const editId = String(route.query.edit || '')
  const viewId = String(route.query.view || '')
  const cloneId = String(route.query.clone || '')
  if (editId) w.beginEdit(editId)
  else if (viewId) w.beginView(viewId)
  else if (cloneId) w.beginClone()
  else await w.restoreDraft()
  await w.loadOptions()
  void w.loadRuntimeImages()
  const loadSiblings = (): void => {
    if (w.form.datasetId) void w.loadSubsets()
    if (w.form.validationDatasetId) void w.loadValSubsets()
    if (w.form.testDatasetId) void w.loadTestSubsets()
  }
  if (editId) {
    hydrating.value = true
    await w.loadJob(editId)
    loadSiblings()
    hydrating.value = false
    toast.info(tt('trainingWizard.editLoaded', '已载入任务，可编辑范围随当前状态而定'))
  } else if (viewId) {
    hydrating.value = true
    await w.loadView(viewId)
    loadSiblings()
    hydrating.value = false
  } else if (cloneId) {
    hydrating.value = true
    await w.loadClone(cloneId)
    loadSiblings()
    hydrating.value = false
    toast.info(tt('trainingWizard.cloneLoaded', '已按所选任务预填'))
  } else {
    if (w.form.baseModelId) await w.loadVariants()
    loadSiblings()
  }
})

watch(() => w.form.baseModelId, () => { if (hydrating.value) return; w.form.baseModelVariant = ''; void w.loadVariants() })
watch(() => w.form.nodeId, () => { if (w.form.gpuCount && w.form.gpuCount > gpuCountMax.value) w.form.gpuCount = gpuCountMax.value })
watch(() => w.form.datasetId, (value, old) => { if (!hydrating.value && value !== old) onDatasetChange() })
onUnmounted(() => w.stopBuildPolling())

/** 各步是否通过（用于完成态/下一步）。 */
const stepValid = (i: number): boolean => {
  switch (i) {
    case 0: return w.form.name.trim().length > 0
    case 1: return !!w.form.baseModelId
    case 2: return !!w.form.datasetId && (w.selectedDataset?.purpose !== 'training' || !!w.form.trainSplit)
    default: return true
  }
}
const doneKeys = computed(() => WIZARD_STEPS.filter((_, i) => i < w.step && (isView.value || stepValid(i))).map((s) => s.key))
const localizedSteps = computed(() => WIZARD_STEPS.map((s) => ({ ...s, label: tt(`trainingWizard.step.${s.key}`, s.label) })))
const canNext = computed(() => isView.value || stepValid(w.step))
const canSubmit = computed(() => !isView.value && stepValid(0) && stepValid(1) && stepValid(2))

const variantOptions = computed(() => w.variants)
const trainingBaseOptions = computed<ResourceOption[]>(() => w.baseModels.map((m) => ({
  id: String(m.id),
  label: `${m.name} · ${m.parameterScale || '-'} · ${m.modality || tt('trainingWizard.unlabeled', '未标注')}`,
  hint: `${m.taskType || ''}${m.weightFormat ? ' · ' + m.weightFormat : ''}`
})))
const trainingDatasetOptions = computed<ResourceOption[]>(() => w.datasets.map((d) => ({
  id: String(d.id),
  label: `${d.name} · ${d.dataType || tt('trainingWizard.unlabeled', '未标注')}${d.taskType ? ' · ' + d.taskType : ''}`,
  hint: `${d.format || ''} · ${sizeText(d.sampleCount, d.sizeBytes)}`
})))
const selectedVariant = computed(() => w.variants.find((v) => v.variant === w.form.baseModelVariant))
const selectedTrainSubset = computed(() => w.subsets.find((s) => String(s.id) === w.form.trainSubsetId))
const selectedValSubset = computed(() => w.valSubsets.find((s) => String(s.id) === w.form.validationSubsetId))
const selectedTestSubset = computed(() => w.testSubsets.find((s) => String(s.id) === w.form.testSubsetId))

/** 预计输出产物名（未填时按 {base短名}-finetune-{yyyyMMdd} 预览）。 */
const predictedOutputName = computed(() => {
  if (w.form.outputName) return w.form.outputName
  if (!w.selectedModel) return '—'
  const base = (w.selectedModel.name.split('/').pop() || 'model').replace(/[^A-Za-z0-9._-]/g, '-')
  const d = new Date().toISOString().slice(0, 10).replace(/-/g, '')
  return `${base}-finetune-${d}`
})

/** 模型筛选枚举。 */
const modalityOptions = ['text', 'image', 'audio', 'video', 'multimodal', 'tabular', 'timeseries', '3d', 'robot']
/** 任务类型两级分类（一级 → 二级 pipeline_tag）。 */
const TASK_CATEGORIES: Array<{ key: string; label: string; tags: string[] }> = [
  { key: 'nlp', label: 'NLP 文本', tags: ['text-generation', 'text2text-generation', 'feature-extraction',
    'sentence-similarity', 'text-classification', 'question-answering', 'summarization', 'fill-mask',
    'zero-shot-classification', 'token-classification', 'translation'] },
  { key: 'vision', label: '计算机视觉', tags: ['image-classification', 'image-segmentation', 'object-detection',
    'image-to-text', 'image-to-image', 'text-to-image', 'depth-estimation', 'zero-shot-image-classification',
    'video-classification', 'text-to-video', 'image-to-video'] },
  { key: 'audio', label: '音频/语音', tags: ['automatic-speech-recognition', 'audio-classification', 'text-to-speech',
    'audio-to-audio', 'voice-activity-detection'] },
  { key: 'multimodal', label: '多模态', tags: ['visual-question-answering', 'image-text-to-text', 'any-to-any'] },
  { key: 'other', label: '其他', tags: [] }
]
const scaleOptions = ['0.5B', '1B', '1.5B', '3B', '4B', '7B', '8B', '13B', '14B', '32B', '70B', '500B+']
/** 已知权重格式（模型）与已知数据集格式；实际取值会并入。 */
const KNOWN_WEIGHT_FORMATS = ['safetensors', 'gguf', 'bin', 'onnx', 'pt', 'pth']
const KNOWN_DATASET_FORMATS = ['jsonl', 'csv', 'parquet', 'json', 'arrow', 'txt', 'zip']
const NONE_OPT = '__none__'
const weightFormatOptions = computed(() => Array.from(new Set([
  ...KNOWN_WEIGHT_FORMATS, ...w.baseModels.map((m) => m.weightFormat).filter((x): x is string => !!x)
])))
const hasNoWeightFormat = computed(() => w.baseModels.some((m) => !m.weightFormat))
/** 大小滑尺：对数刻度（1K→1T，步距 10 倍），单滑杆=下限。 */
const SIZE_STEPS = [0, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11, 1e12, 1e13]
const SIZE_LABELS = ['<1K', '1K', '10K', '100K', '1M', '10M', '100M', '1G', '10G', '100G', '1T', '>1T']
function sizeIdx(val: number | null): number {
  if (!val || val <= 0) return 0
  let i = 1
  while (i < SIZE_STEPS.length - 1 && val >= SIZE_STEPS[i + 1]) i++
  return i
}
function idxValue(i: number): number | null {
  return i <= 0 ? null : SIZE_STEPS[i]
}
/** 厂商 → 计算平台映射。 */
const VENDOR_TO_PLATFORM: Record<string, string> = { nvidia: 'cuda', amd: 'rocm', huawei: 'cann', intel: 'cpu' }
const PLATFORM_TO_VENDOR: Record<string, string> = { cuda: 'nvidia', rocm: 'amd', cann: 'huawei', cpu: '' }
function onVendorChange(): void { const m = VENDOR_TO_PLATFORM[w.form.gpuType]; if (m) w.form.platform = m }
function onPlatformChange(): void { const v = PLATFORM_TO_VENDOR[w.form.platform]; if (v !== undefined) w.form.gpuType = v }
/** 节点候选：按厂商偏好过滤（无匹配则回退全部）。 */
const filteredNodes = computed(() => {
  const v = w.form.gpuType
  if (!v) return w.nodes
  const hit = w.nodes.filter((n) => (n.vendor || 'cpu') === v)
  return hit.length ? hit : w.nodes
})
/** GPU 卡数上限：选定节点取其实卡数，否则 16。 */
const gpuCountMax = computed(() => (w.selectedNode?.gpuCount && w.selectedNode.gpuCount > 0 ? w.selectedNode.gpuCount : 16))

/** 采样比例按 10 倍缩放（下调/上调），范围 [0.0001, 1]。 */
type RatioKey = 'samplingRatio' | 'valSamplingRatio' | 'testSamplingRatio'
function scaleRatio(key: RatioKey, factor: number): void {
  const cur = Number(w.form[key]) || 0.1
  const next = Math.min(1, Math.max(0.0001, Number((cur * factor).toFixed(6))))
  w.form[key] = next
}
/** 预估样本数：count 模式取条数；ratio 模式取 总数*比例。 */
function estCount(total: number | undefined, mode: string, ratio: number, count: number): number {
  const n = Number(total ?? 0)
  if (mode === 'count') return Math.max(0, Math.min(count || 0, n))
  return Math.max(0, Math.round(n * (Number(ratio) || 0)))
}
/** 物化规则气泡文本。 */
const MATERIALIZE_RULES = '物化规则：① 记录型数据集（jsonl/csv/parquet）把采样记录全量写入派生数据集；② 媒体文件（图像/音频/视频）不拷贝，manifest 记录对源对象的引用并由“引用守卫”保护，源删则引用失效；③ 路径：derived/tenant-*/{datasetId}/{split}-sample-{ratio|count}-{yyyyMMdd}/；④ 异步执行，不阻塞训练；⑤ 使用 seed 可复现，同一份数据训练与物化采样一致。'

/** 采样物化主开关：一键全选/全不选（三集子开关各自仍可调）。 */
const materializeAll = computed<boolean>({
  get: () => w.form.trainMaterialize && w.form.valMaterialize && w.form.testMaterialize,
  set: (v: boolean) => {
    w.form.trainMaterialize = v
    w.form.valMaterialize = v
    w.form.testMaterialize = v
  }
})
const modelSizeRange = computed<[number, number]>({
  get: (): [number, number] => [sizeIdx(w.modelFilters.minVariantSize),
    w.modelFilters.maxVariantSize ? sizeIdx(w.modelFilters.maxVariantSize) : SIZE_STEPS.length - 1],
  set: (v: [number, number]) => {
    w.modelFilters.minVariantSize = idxValue(v[0])
    w.modelFilters.maxVariantSize = v[1] >= SIZE_STEPS.length - 1 ? null : idxValue(v[1])
  }
})
/** 数据集行数范围（索引双端）。 */
const datasetRowRange = computed<[number, number]>({
  get: (): [number, number] => [sizeIdx(w.datasetFilters.minRowCount),
    w.datasetFilters.maxRowCount ? sizeIdx(w.datasetFilters.maxRowCount) : SIZE_STEPS.length - 1],
  set: (v: [number, number]) => {
    w.datasetFilters.minRowCount = idxValue(v[0])
    w.datasetFilters.maxRowCount = v[1] >= SIZE_STEPS.length - 1 ? null : idxValue(v[1])
  }
})
const datasetFormatOptions = computed(() => Array.from(new Set([
  ...KNOWN_DATASET_FORMATS, ...w.datasets.map((d) => d.format).filter((x): x is string => !!x)
])))
const hasNoDatasetFormat = computed(() => w.datasets.some((d) => !d.format))
const datasetModalityOptions = computed(() => Array.from(new Set<string>([
  'text', 'image', 'audio', 'video', 'multimodal', 'tabular', 'other',
  ...w.datasets.map((d) => d.dataType as string).filter(Boolean)
])))

let filterTimer: ReturnType<typeof setTimeout> | null = null
/** 关键词防抖（300ms），其余筛选即时生效。 */
function onModelKeyword(): void {
  if (filterTimer) clearTimeout(filterTimer)
  filterTimer = setTimeout(() => void w.loadBaseModels(), 300)
}
function applyModelFilter(): void {
  void w.loadBaseModels()
}

/** 变体文件格式（由变体名/架构推断）。 */
function variantFormat(v: { variant: string; architecture?: string | null }): string {
  const hay = `${v.variant} ${v.architecture || ''}`.toLowerCase()
  if (/gguf|q[2-8]_k|q[2-8]_0/.test(hay)) return 'gguf'
  if (/safetensors|fp16|bf16|f16/.test(hay)) return 'safetensors'
  if (/\.bin|onnx|awq|gptq/.test(hay)) return 'bin'
  return w.selectedModel?.weightFormat || '-'
}
/** 安全解析 JSON 字符串。 */
function parseJsonObj(text?: string | null): Record<string, unknown> {
  if (!text) return {}
  try { const v = JSON.parse(text); return v && typeof v === 'object' ? v : {} } catch { return {} }
}
/** 变体说明行（架构/量化/角色/来源）。 */
function variantDetail(v: typeof w.variants[number]): string {
  const arch = parseJsonObj(v.architecture)
  const quant = parseJsonObj(v.quantization)
  const prov = parseJsonObj(v.provenance)
  const parts: string[] = []
  const archName = String(arch.arch || v.role || '').trim()
  if (archName) parts.push(archName)
  const q = String(quant.method || quant.ggufType || v.quantization || '').trim()
  if (q) parts.push(q)
  if (v.sizeBytes) parts.push(formatBytes(v.sizeBytes))
  const rev = String(prov.revision || '').trim()
  if (rev) parts.push(`@${rev}`)
  return parts.join(' · ')
}
const openDrawer = (kind: 'base-model' | 'dataset') => { drawer.value = { visible: true, kind } }

/** 数据集筛选枚举。 */
/** 数据集 task_type 仅作元数据，不作为硬过滤（故不提供筛选）。 */
const selectedValDataset = computed(() => w.datasets.find((d) => String(d.id) === w.form.validationDatasetId))
const selectedTestDataset = computed(() => w.datasets.find((d) => String(d.id) === w.form.testDatasetId))

let datasetFilterTimer: ReturnType<typeof setTimeout> | null = null
function onDatasetKeyword(): void {
  if (datasetFilterTimer) clearTimeout(datasetFilterTimer)
  datasetFilterTimer = setTimeout(() => void w.loadDatasets(), 300)
}
function applyDatasetFilter(): void {
  void w.loadDatasets()
}

/** 主数据集变化：清空训练子集并加载子集列表；训练版本自动填 split。 */
function onDatasetChange(): void {
  w.form.trainSubsetId = ''
  const ds = w.datasets.find((d) => String(d.id) === w.form.datasetId)
  const training = ds?.purpose === 'training'
  w.form.trainSplit = training ? 'train' : ''
  w.form.validationSplit = ''
  w.form.testSplit = ''
  w.materializeHint = ''
  if (training) {
    w.form.validationDatasetId = ''
    w.form.testDatasetId = ''
    w.form.validationSubsetId = ''
    w.form.testSubsetId = ''
  }
  void w.loadSubsets()
}
function onValDatasetChange(): void {
  w.form.validationSubsetId = ''
  void w.loadValSubsets()
}
function onTestDatasetChange(): void {
  w.form.testSubsetId = ''
  void w.loadTestSubsets()
}

/** 规模文本：样本数 + 体积。 */
function sizeText(rows?: number | string | null, bytes?: number | null): string {
  const n = Number(rows ?? 0)
  const parts: string[] = []
  if (n > 0) parts.push(`${n.toLocaleString()} ${tt('trainingWizard.rows', '条')}`)
  if (bytes) parts.push(formatBytes(bytes))
  return parts.join(' · ') || '-'
}

/** 子集展示文本：名称 · 类型 · 样本 · 体积 · 状态。 */
function subsetLabel(s: { name: string; kind?: string; sampleCount?: number | null; sizeBytes?: number | null; status?: string }): string {
  const parts = [s.name]
  if (s.kind) parts.push(s.kind)
  if (s.sampleCount) parts.push(tt('trainingWizard.rowsCount', '{n} 条', { n: Number(s.sampleCount).toLocaleString() }))
  if (s.sizeBytes) parts.push(formatBytes(s.sizeBytes))
  if (s.status && s.status !== 'materialized') parts.push(tt('trainingWizard.subsetUnmaterialized', '未物化'))
  return parts.join(' · ')
}

/** 数据集来源/派生说明。 */
function provenanceText(d?: { source?: string; repoId?: string; provenance?: Record<string, unknown> }): string {
  if (!d) return ''
  const parts: string[] = []
  if (d.source) parts.push(d.source)
  if (d.repoId) parts.push(d.repoId)
  const p = d.provenance || {}
  const derived = p.derivedFrom || p.parentName || p.sourceDataset
  if (derived) parts.push(`${tt('trainingWizard.derivedFrom', '派生自')} ${String(derived)}`)
  const ops = p.operations || p.ops
  if (ops) parts.push(`${tt('trainingWizard.deriveMethod', '方法')} ${Array.isArray(ops) ? ops.join('/') : String(ops)}`)
  return parts.join(' · ')
}
async function onPrepared(id: string): Promise<void> {
  drawer.value.visible = false
  await w.loadOptions()
  if (drawer.value.kind === 'base-model') { w.form.baseModelId = id; await w.loadVariants() }
  else { w.form.datasetId = id }
}

function next(): void { if (w.step < WIZARD_STEPS.length - 1 && canNext.value) w.step++ }
function prev(): void { if (w.step > 0) w.step-- }

/** 只读页「复制为新任务」。 */
function cloneCurrent(): void {
  const id = w.viewJobId || w.editJobId
  if (id) void router.push({ name: 'trainingCreate', query: { clone: id } })
}

/** 节点加速器平台文本（CUDA/ROCm/CPU）。 */
function accelPlatform(n?: Node): string {
  if (!n) return 'CPU'
  const v = (n.vendor || '').toLowerCase()
  if (v === 'nvidia') return `CUDA${n.env?.cudaVersion ? ' ' + n.env.cudaVersion : ''}`
  if (v === 'amd') return `ROCm${n.env?.rocmVersion ? ' ' + n.env.rocmVersion : ''}`
  if (v === 'huawei') return `CANN${n.env?.cannVersion ? ' ' + n.env.cannVersion : ''}`
  return 'CPU'
}

/** 跳转基模详情（变体 tab）用于查看原因/放行。 */
function openBaseModelDetail(): void {
  if (!w.form.baseModelId) return
  void router.push({ name: 'baseModelDetail', params: { id: w.form.baseModelId }, query: { tab: 'variants' } })
}

/** 跳转数据集详情。 */
function openDatasetDetail(): void {
  if (!w.form.datasetId) return
  void router.push({ name: 'datasetDetail', params: { id: w.form.datasetId } })
}

/** 取消并返回列表。 */
function onCancel(): void {
  void router.push('/training')
}

/** 显式保存草稿到服务端（跨端同步）。 */
async function onSaveDraft(): Promise<void> {
  try {
    await w.saveDraft()
    toast.success(tt('trainingWizard.draftSaved', '草稿已保存到服务端'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 节点主要配置（下拉项内联展示）。 */
function nodeOptionLabel(n: Node): string {
  const gpu = n.gpuCount ? ` ×${n.gpuCount}` : ''
  const cpu = n.env?.cpuCores ? ` · ${n.env.cpuCores}C` : ''
  const mem = n.env?.memTotalBytes ? ` · ${formatBytes(n.env.memTotalBytes)}` : ''
  return `${n.hostname || n.nodeId} · ${accelPlatform(n)}${gpu}${cpu}${mem}`
}

/** 节点详情行（选中后辅助决策）。 */
function nodeDetails(n?: Node): string {
  if (!n) return ''
  const env = n.env
  const parts: string[] = []
  if (n.ipAddress) parts.push(n.ipAddress)
  if (env?.cpuModel) parts.push(env.cpuModel)
  else if (env?.cpuCores) parts.push(tt('trainingWizard.cores', '{n} 核', { n: env.cpuCores }))
  if (env?.memTotalBytes) parts.push(tt('trainingWizard.memory', '内存 {free}/{total}', { free: formatBytes(env.memFreeBytes || 0), total: formatBytes(env.memTotalBytes) }))
  const arch = env?.arch || n.architecture
  if (arch) parts.push(arch)
  if (env?.driverVersion) parts.push(tt('trainingWizard.driver', '驱动 {version}', { version: env.driverVersion }))
  return parts.join(' · ')
}

/** 放弃草稿，开始空白新建。 */
function discardDraft(): void {
  w.discardDraft()
  toast.info(tt('trainingWizard.draftDiscarded', '已放弃草稿，开始新任务'))
}

async function onSubmit(): Promise<void> {
  if (!canSubmit.value) { toast.error(tt('trainingWizard.incomplete', '请完成必填步骤（名称/模型/数据集）')); return }
  try {
    const id = await w.submit()
    toast.success(isEdit.value
      ? tt('trainingWizard.updated', '训练任务已保存')
      : tt('trainingWizard.created', '训练任务已创建'))
    void router.push(`/training/${id}`)
  } catch (e) {
    toast.error((e as Error).message)
  }
}
function tagsText(): string { return w.form.tags.join(', ') }
function setTags(text: string): void { w.form.tags = text.split(',').map((s) => s.trim()).filter(Boolean) }
</script>

<template>
  <div>
    <PageHeader
      :title="pageTitle"
      :subtitle="tt('trainingWizard.subtitle', '分步引导：模型/数据/编排/资源/输出')"
      :breadcrumb="[{ label: tt('nav.training', '训练任务'), to: '/training' }, { label: pageTitle }]"
    />

    <WizardStepper :steps="localizedSteps" :current="w.step" :done="doneKeys" @select="(i:number) => (w.step = i)" />

    <div v-if="w.restoredFromDraft" class="draft-banner">
      <span>{{ tt('trainingWizard.draftBanner', '已恢复上次未完成的训练草稿') }}</span>
      <button class="btn btn--sm" type="button" @click="discardDraft">{{ tt('trainingWizard.discardDraft', '放弃并新建') }}</button>
    </div>

    <div class="wiz">
      <section class="wiz__main">
        <!-- ① 基本信息 -->
        <div v-if="w.step === 0" class="card">
          <h3 class="card__title">{{ tt('trainingWizard.step.basic', '基本信息') }}</h3>
          <label class="field">
            <span class="field__label">{{ tt('training.name', '任务名称') }} *</span>
            <div class="row">
              <input v-model="w.form.name" class="field__control field--grow" placeholder="finance-qa-lora" :disabled="!w.canEditLight" />
              <button v-if="w.canEditLight" class="btn" type="button" @click="w.form.name = w.suggestName()">{{ tt('trainingWizard.suggestName', '建议名称') }}</button>
            </div>
          </label>
          <label class="field">
            <span class="field__label">{{ tt('trainingWizard.description', '描述') }}</span>
            <textarea v-model="w.form.description" class="field__control" rows="2" :disabled="!w.canEditLight"></textarea>
          </label>
          <label class="field">
            <span class="field__label">{{ tt('trainingWizard.tags', '标签（逗号分隔）') }}</span>
            <input :value="tagsText()" class="field__control" :placeholder="tt('trainingWizard.tagsPlaceholder2', '金融, 客服')" :disabled="!w.canEditLight" @input="setTags(($event.target as HTMLInputElement).value)" />
          </label>
        </div>

        <!-- ② 模型选择 -->
        <div v-else-if="w.step === 1" class="card">
          <h3 class="card__title">{{ tt('trainingWizard.step.model', '模型选择') }}</h3>
          <p v-if="lockReason('data')" class="plan__hint is-warn">{{ lockReason('data') }}</p>
          <div class="filter-bar" :class="{ 'is-locked': !w.canEditDataModel }">
            <input v-model="w.modelFilters.keyword" class="field__control filter-bar__search" :disabled="!w.canEditDataModel"
              :placeholder="tt('trainingWizard.modelSearch', '搜索模型名称…')" @input="onModelKeyword" />
            <select v-model="w.modelFilters.modality" class="field__control" :disabled="!w.canEditDataModel" @change="applyModelFilter">
              <option value="">{{ tt('trainingWizard.modalityAll', '全部模态') }}</option>
              <option v-for="m in modalityOptions" :key="m" :value="m">{{ m }}</option>
            </select>
            <select v-model="w.modelFilters.taskType" class="field__control" :disabled="!w.canEditDataModel" @change="applyModelFilter">
              <option value="">{{ tt('trainingWizard.taskAll', '全部任务') }}</option>
              <optgroup v-for="g in TASK_CATEGORIES" :key="g.key" :label="tt(`trainingWizard.taskCat.${g.key}`, g.label)">
                <option :value="'cat:' + g.key">{{ tt('trainingWizard.categoryAll', '全部') }} {{ g.label }}</option>
                <option v-for="t in g.tags" :key="t" :value="t">{{ t }}</option>
              </optgroup>
            </select>
            <select v-model="w.modelFilters.parameterScale" class="field__control" :disabled="!w.canEditDataModel" @change="applyModelFilter">
              <option value="">{{ tt('trainingWizard.scaleAll', '全部档位') }}</option>
              <option v-for="s in scaleOptions" :key="s" :value="s">{{ s }}</option>
            </select>
            <select v-model="w.modelFilters.weightFormat" class="field__control" :disabled="!w.canEditDataModel" @change="applyModelFilter">
              <option value="">{{ tt('trainingWizard.formatAll', '全部格式') }}</option>
              <option v-for="f in weightFormatOptions" :key="f" :value="f">{{ f }}</option>
              <option v-if="hasNoWeightFormat" :value="NONE_OPT">{{ tt('trainingWizard.unlabeled', '未标注') }}</option>
            </select>
            <button class="btn" type="button" :disabled="!w.canEditDataModel" @click="w.resetModelFilters()">{{ tt('common.reset', '重置') }}</button>
          </div>
          <div class="range-head">{{ tt('trainingWizard.variantSize', '变体大小') }}</div>
          <SizeRangeSlider v-model="modelSizeRange" :labels="SIZE_LABELS"
            :default-value="[0, SIZE_STEPS.length - 1]" :disabled="!w.canEditDataModel" @change="applyModelFilter" />
          <div class="row">
            <ResourcePicker v-model="w.form.baseModelId" class="field--grow"
              :label="`${tt('training.baseModel', '基座模型')} *${w.modelLoading ? ' · ' + tt('common.loading', '加载中…') : ''}`"
              :placeholder="tt('trainingWizard.chooseBase', '请选择基座模型')"
              :options="trainingBaseOptions" :disabled="!w.canEditDataModel" />
            <button v-if="w.canEditDataModel" class="btn" type="button" @click="openDrawer('base-model')"><PhPlus :size="14" /> {{ tt('trainingWizard.prepare', '去注册') }}</button>
          </div>
          <div v-if="w.selectedModel" class="chips">
            <span class="chip">{{ tt('training.baseModelFamily', '家族') }} {{ w.selectedModel.family || '-' }}</span>
            <span class="chip">{{ w.selectedModel.modality || tt('trainingWizard.unlabeled', '未标注') }}</span>
            <span v-if="w.selectedModel.taskType" class="chip">{{ w.selectedModel.taskType }}</span>
            <span class="chip">{{ w.selectedModel.parameterScale || '-' }}</span>
            <span class="chip">{{ formatBytes(w.selectedModel.sizeBytes) }}</span>
            <span v-if="w.selectedModel.contextLength" class="chip">{{ w.selectedModel.contextLength }} ctx</span>
            <StatusChip :label="w.selectedModel.status" tone="info" />
          </div>
          <label class="field">
            <span class="field__label">{{ tt('baseModel.variant', '模型变体') }}</span>
            <select v-model="w.form.baseModelVariant" class="field__control" :disabled="!w.canEditDataModel">
              <option value="">{{ tt('trainingWizard.variantAuto', '自动（可调度变体）') }}</option>
              <option v-for="v in variantOptions" :key="v.id" :value="v.variant" :disabled="!v.schedulable">
                {{ v.variant }} · {{ v.sizeBytes ? formatBytes(v.sizeBytes) : '-' }} · {{ variantFormat(v) }}{{ v.schedulable ? '' : tt('trainingWizard.unschedulable', '（不可调度）') }}
              </option>
            </select>
          </label>
          <div v-if="selectedVariant" class="variant-card">
            <div class="variant-card__title">{{ selectedVariant.variant }}</div>
            <div class="variant-card__meta">
              <span class="chip">{{ tt('trainingWizard.varFormat', '格式') }} {{ variantFormat(selectedVariant) }}</span>
              <span class="chip">{{ tt('trainingWizard.varSize', '大小') }} {{ selectedVariant.sizeBytes ? formatBytes(selectedVariant.sizeBytes) : '-' }}</span>
              <span v-if="selectedVariant.role" class="chip">{{ selectedVariant.role === 'component' ? tt('trainingWizard.varComponent', '管线组件') : tt('trainingWizard.varModel', '可独立部署') }}</span>
              <span class="chip" :class="selectedVariant.schedulable ? 'chip--ok' : 'chip--warn'">
                {{ selectedVariant.schedulable ? tt('trainingWizard.varSchedulable', '可调度') : tt('trainingWizard.varUnschedulable', '不可调度') }}
              </span>
            </div>
            <p class="variant-card__detail">{{ variantDetail(selectedVariant) || tt('trainingWizard.varNoDetail', '暂无更多信息') }}</p>
          </div>
          <div v-if="w.selectedModel" class="row">
            <p v-if="w.variants.length && !w.variants.some((v) => v.schedulable)" class="plan__hint is-warn">
              {{ tt('trainingWizard.noSchedulableVariant', '所选基模当前无可调度变体，可前往详情查看原因或放行。') }}
            </p>
            <button class="btn" type="button" @click="openBaseModelDetail">
              {{ tt('trainingWizard.viewModelDetail', '查看/放行变体') }}
            </button>
          </div>
        </div>

        <!-- ③ 数据准备 -->
        <div v-else-if="w.step === 2" class="card">
          <h3 class="card__title">{{ tt('trainingWizard.step.data', '数据准备') }}</h3>
          <p v-if="lockReason('data')" class="plan__hint is-warn">{{ lockReason('data') }}</p>
          <div class="filter-bar" :class="{ 'is-locked': !w.canEditDataModel }">
            <input v-model="w.datasetFilters.keyword" class="field__control filter-bar__search" :disabled="!w.canEditDataModel"
              :placeholder="tt('trainingWizard.datasetSearch', '搜索数据集名称…')" @input="onDatasetKeyword" />
            <select v-model="w.datasetFilters.modality" class="field__control" :disabled="!w.canEditDataModel" @change="applyDatasetFilter">
              <option value="">{{ tt('trainingWizard.modalityAll', '全部模态') }}</option>
              <option v-for="m in datasetModalityOptions" :key="m" :value="m">{{ m }}</option>
            </select>
            <select v-model="w.datasetFilters.format" class="field__control" :disabled="!w.canEditDataModel" @change="applyDatasetFilter">
              <option value="">{{ tt('trainingWizard.formatAll', '全部格式') }}</option>
              <option v-for="f in datasetFormatOptions" :key="f" :value="f">{{ f }}</option>
              <option v-if="hasNoDatasetFormat" :value="NONE_OPT">{{ tt('trainingWizard.unlabeled', '未标注') }}</option>
            </select>
            <select v-model="w.datasetFilters.source" class="field__control" :disabled="!w.canEditDataModel" @change="applyDatasetFilter">
              <option value="">{{ tt('trainingWizard.sourceAll', '全部来源') }}</option>
              <option value="huggingface">huggingface</option>
              <option value="modelscope">modelscope</option>
              <option value="local">local</option>
              <option value="oss">oss</option>
            </select>
            <button class="btn" type="button" :disabled="!w.canEditDataModel" @click="w.resetDatasetFilters()">{{ tt('common.reset', '重置') }}</button>
          </div>
          <div class="range-head">{{ tt('trainingWizard.datasetRows', '数据集行数') }}</div>
          <SizeRangeSlider v-model="datasetRowRange" :labels="SIZE_LABELS"
            :default-value="[0, SIZE_STEPS.length - 1]" :disabled="!w.canEditDataModel" @change="applyDatasetFilter" />
          <div class="materialize-all">
            <label class="field field--check">
              <input v-model="materializeAll" type="checkbox" :disabled="!w.canEditScheduling" />
              <PhPackage :size="13" /> {{ tt('trainingWizard.materializeAll', '物化采样数据集（全部）') }}
              <HintBubble :text="tt('trainingWizard.materializeRules', MATERIALIZE_RULES)" />
            </label>
            <div class="materialize-all__hint">{{ tt('trainingWizard.materializeAllHint2', '开启后三个数据集采样同时物化；可在各集内单独取消。') }}</div>
          </div>
          <div class="split-block split-block--train">
          <div class="split-block__title"><PhShuffle :size="13" weight="bold" /> {{ tt('trainingWizard.splitTrain', '训练集') }}</div>
          <div class="row">
            <ResourcePicker v-model="w.form.datasetId" class="field--grow"
              :label="`${tt('training.dataset', '数据集')} *（${w.datasets.length} ${tt('trainingWizard.results', '个结果')}${w.datasetLoading ? ' · ' + tt('common.loading', '加载中…') : ''}）`"
              :placeholder="tt('trainingWizard.chooseDataset', '请选择数据集')"
              :options="trainingDatasetOptions" :disabled="!w.canEditDataModel" />
            <button v-if="w.canEditDataModel" class="btn" type="button" @click="openDrawer('dataset')"><PhPlus :size="14" /> {{ tt('trainingWizard.create', '去创建') }}</button>
            <button v-if="w.form.datasetId" class="btn" type="button" @click="openDatasetDetail">{{ tt('trainingWizard.viewDatasetDetail', '查看详情') }}</button>
          </div>
          <div v-if="w.selectedDataset" class="chips">
            <span class="chip">{{ w.selectedDataset.dataType || tt('trainingWizard.unlabeled', '未标注') }}</span>
            <span v-if="w.selectedDataset.taskType" class="chip">{{ w.selectedDataset.taskType }}</span>
            <span v-if="w.selectedDataset.format" class="chip">{{ w.selectedDataset.format }}</span>
            <span class="chip">{{ sizeText(w.selectedDataset.sampleCount, w.selectedDataset.sizeBytes) }}</span>
            <StatusChip :label="w.selectedDataset.status" tone="info" />
          </div>
          <p v-if="w.selectedDataset && provenanceText(w.selectedDataset)" class="muted">
            {{ tt('trainingWizard.provenance', '来源') }}：{{ provenanceText(w.selectedDataset) }}
          </p>
          <div v-if="w.selectedDataset && w.selectedDataset.purpose !== 'training' && w.canEditDataModel" class="row">
            <button class="btn" type="button" :disabled="w.materializing" @click="w.materializeTrainingVersion()">
              <PhPackage :size="14" /> {{ w.materializing ? tt('common.loading', '处理中…') : tt('trainingWizard.materializeTrainingVersion', '物化训练版本（80/10/10）') }}
            </button>
            <button v-if="w.subsets.some(s => ['train', 'val', 'test'].includes(s.kind || ''))" class="btn" type="button"
              :disabled="w.materializing" @click="w.materializeTrainingVersionFromSubsets()">
              <PhPackage :size="14" /> {{ tt('trainingWizard.materializeFromSubsets', '按子集配方物化') }}
            </button>
            <span v-if="w.materializeHint" class="muted">{{ w.materializeHint }}</span>
          </div>
          <div v-if="w.selectedDataset?.purpose === 'training'" class="split-version">
            <div class="split-version__title">{{ tt('trainingWizard.trainingVersionSplits', '训练版本 split') }}</div>
            <div class="row">
              <label class="field field--grow"><span class="field__label">train</span>
                <input v-model="w.form.trainSplit" class="field__control" placeholder="train" :disabled="!w.canEditDataModel" /></label>
              <label class="field field--grow"><span class="field__label">val</span>
                <input v-model="w.form.validationSplit" class="field__control" placeholder="val" :disabled="!w.canEditDataModel" /></label>
              <label class="field field--grow"><span class="field__label">test</span>
                <input v-model="w.form.testSplit" class="field__control" placeholder="test" :disabled="!w.canEditDataModel" /></label>
            </div>
            <p class="muted">{{ tt('trainingWizard.trainingVersionHint', '按 manifest.splits 读取 data/train|val|test；验证/测试 split 留空则不提供。') }}</p>
            <div class="tv-summary">
              <span v-if="w.trainingVersionSummaryLoading" class="muted">{{ tt('common.loading', '加载中…') }}</span>
              <template v-else-if="w.trainingVersionSummary">
                <span class="chip" :class="{ 'chip--warn': w.trainingVersionSummary.integrity !== 'verified' }">
                  manifest {{ w.trainingVersionSummary.integrity }}
                </span>
                <span v-for="(s, name) in w.trainingVersionSummary.splits" :key="name" class="chip">
                  {{ name }} · {{ s.rowCount ?? '-' }}
                </span>
                <span v-if="w.trainingVersionSummary.leakage?.length" class="chip chip--warn"
                  :title="w.trainingVersionSummary.leakage.map(x => x.files.join(', ')).join(' | ')">
                  {{ tt('trainingWizard.leakageFiles', '跨 split 重复文件') }} · {{ w.trainingVersionSummary.leakage.length }}
                </span>
                <span v-if="(w.trainingVersionSummary.rowLeakage?.rowCount ?? 0) > 0" class="chip chip--warn">
                  {{ tt('trainingWizard.leakageRows', '跨 split 重复行') }} · {{ w.trainingVersionSummary.rowLeakage?.rowCount }}
                </span>
                <span v-if="w.trainingVersionSummary.recipe?.sourceDatasetId" class="chip">
                  {{ tt('trainingWizard.recipeSource', '来源') }} v{{ w.trainingVersionSummary.recipe.sourceVersion }}
                  · {{ w.trainingVersionSummary.recipe.subsetIds ? tt('trainingWizard.recipeSubsets', '子集配方') : tt('trainingWizard.recipeRatio', '比例 split') }}
                </span>
              </template>
            </div>
          </div>
          <label v-if="w.selectedDataset && w.subsets.length && w.selectedDataset.purpose !== 'training'" class="field">
            <span class="field__label">{{ tt('trainingWizard.trainSubset', '训练子集（可选，默认整份）') }}</span>
            <select v-model="w.form.trainSubsetId" class="field__control" :disabled="!w.canEditDataModel">
              <option value="">{{ tt('trainingWizard.wholeDataset', '整份数据集') }}</option>
              <option v-for="s in w.subsets" :key="s.id" :value="String(s.id)">{{ subsetLabel(s) }}</option>
            </select>
          </label>
          <div class="sub" data-split="train">
            <label class="field field--check"><input v-model="w.form.samplingEnabled" type="checkbox" :disabled="!w.canEditScheduling" /> <PhShuffle :size="13" /> {{ tt('trainingWizard.trainSampling', '训练集采样') }}</label>
            <div v-if="w.form.samplingEnabled" class="grid">
              <label class="field"><span class="field__label">{{ tt('trainingWizard.samplingMode', '采样方式') }}</span>
                <select v-model="w.form.samplingMode" class="field__control"><option value="ratio">{{ tt('trainingWizard.samplingRatio', '按比例') }}</option><option value="count">{{ tt('trainingWizard.samplingCount', '按条数') }}</option></select></label>
              <label v-if="w.form.samplingMode === 'ratio'" class="field"><span class="field__label">{{ tt('trainingWizard.ratio', '比例(0-1)') }}</span>
                <div class="ratio-row">
                  <input v-model.number="w.form.samplingRatio" class="field__control" type="number" min="0" max="1" step="0.01" />
                  <button class="btn btn--sm ratio-btn" type="button" :disabled="!w.canEditScheduling" @click="scaleRatio('samplingRatio', 0.1)">÷10</button>
                  <button class="btn btn--sm ratio-btn" type="button" :disabled="!w.canEditScheduling" @click="scaleRatio('samplingRatio', 10)">×10</button>
                  <span class="muted ratio-est">≈ {{ estCount(w.selectedDataset?.sampleCount, 'ratio', w.form.samplingRatio, w.form.samplingCount) }} {{ tt('trainingWizard.samples', '条') }}</span>
                </div></label>
              <label v-else class="field"><span class="field__label">{{ tt('trainingWizard.count', '条数') }}</span>
                <input v-model.number="w.form.samplingCount" class="field__control" type="number" min="1" /></label>
              <label class="field"><span class="field__label">{{ tt('trainingWizard.strategy', '策略') }}</span>
                <select v-model="w.form.samplingStrategy" class="field__control"><option value="random">{{ tt('trainingWizard.strategyRandom', '随机') }}</option><option value="stratified">{{ tt('trainingWizard.strategyStratified', '分层') }}</option></select></label>
              <label class="field"><span class="field__label">{{ tt('trainingWizard.seed', '随机种子') }}</span>
                <input v-model.number="w.form.samplingSeed" class="field__control" type="number" /></label>
            </div>
            <label v-if="w.form.samplingEnabled" class="field field--check"><input v-model="w.form.trainMaterialize" type="checkbox" :disabled="!w.canEditScheduling" /> <PhPackage :size="12" /> {{ tt('trainingWizard.materialize', '物化采样数据集') }} <HintBubble :text="tt('trainingWizard.materializeRules', MATERIALIZE_RULES)" /></label>
            <p v-if="w.form.samplingEnabled && w.form.trainMaterialize" class="plan__hint muted">{{ tt('trainingWizard.materializeHint', '物化路径：derived/tenant-*/{datasetId}/train-sample-{ratio|count}-{yyyyMMdd}/，派生数据集名：{dataset}-train-sample-*') }}</p>
          </div>
          </div>
          <div v-if="w.selectedDataset?.purpose !== 'training'" class="split-block split-block--val">
          <div class="split-block__title"><PhShuffle :size="13" weight="bold" /> {{ tt('trainingWizard.splitVal', '验证集') }}</div>
          <div class="row">
            <label class="field field--grow">
              <span class="field__label">{{ tt('trainingWizard.valDataset', '验证集（可选）') }}</span>
              <select v-model="w.form.validationDatasetId" class="field__control" :disabled="!w.canEditDataModel" @change="onValDatasetChange">
                <option value="">—</option>
                <option v-for="d in w.datasets" :key="d.id" :value="String(d.id)">{{ d.name }} · {{ sizeText(d.sampleCount, d.sizeBytes) }}</option>
              </select>
            </label>
            <label v-if="selectedValDataset && w.valSubsets.length" class="field field--grow">
              <span class="field__label">{{ tt('trainingWizard.valSubset', '验证子集（可选）') }}</span>
              <select v-model="w.form.validationSubsetId" class="field__control" :disabled="!w.canEditDataModel">
                <option value="">{{ tt('trainingWizard.wholeDataset', '整份数据集') }}</option>
                <option v-for="s in w.valSubsets" :key="s.id" :value="String(s.id)">{{ subsetLabel(s) }}</option>
              </select>
            </label>
          </div>
          <div v-if="w.form.validationDatasetId" class="sub" data-split="validation">
            <label class="field field--check"><input v-model="w.form.valSamplingEnabled" type="checkbox" :disabled="!w.canEditScheduling" /> <PhShuffle :size="13" /> {{ tt('trainingWizard.valSampling', '验证集采样') }}</label>
            <div v-if="w.form.valSamplingEnabled" class="grid">
              <label class="field"><span class="field__label">{{ tt('trainingWizard.samplingMode', '采样方式') }}</span>
                <select v-model="w.form.valSamplingMode" class="field__control"><option value="ratio">{{ tt('trainingWizard.samplingRatio', '按比例') }}</option><option value="count">{{ tt('trainingWizard.samplingCount', '按条数') }}</option></select></label>
              <label v-if="w.form.valSamplingMode === 'ratio'" class="field"><span class="field__label">{{ tt('trainingWizard.ratio', '比例(0-1)') }}</span>
                <div class="ratio-row">
                  <input v-model.number="w.form.valSamplingRatio" class="field__control" type="number" min="0" max="1" step="0.01" />
                  <button class="btn btn--sm ratio-btn" type="button" :disabled="!w.canEditScheduling" @click="scaleRatio('valSamplingRatio', 0.1)">÷10</button>
                  <button class="btn btn--sm ratio-btn" type="button" :disabled="!w.canEditScheduling" @click="scaleRatio('valSamplingRatio', 10)">×10</button>
                  <span class="muted ratio-est">≈ {{ estCount(selectedValDataset?.sampleCount, 'ratio', w.form.valSamplingRatio, w.form.valSamplingCount) }} {{ tt('trainingWizard.samples', '条') }}</span>
                </div></label>
              <label v-else class="field"><span class="field__label">{{ tt('trainingWizard.count', '条数') }}</span>
                <input v-model.number="w.form.valSamplingCount" class="field__control" type="number" min="1" /></label>
            </div>
            <label v-if="w.form.valSamplingEnabled" class="field field--check"><input v-model="w.form.valMaterialize" type="checkbox" :disabled="!w.canEditScheduling" /> <PhPackage :size="12" /> {{ tt('trainingWizard.materialize', '物化采样数据集') }} <HintBubble :text="tt('trainingWizard.materializeRules', MATERIALIZE_RULES)" /></label>
            <p v-if="w.form.valSamplingEnabled && w.form.valMaterialize" class="plan__hint muted">{{ tt('trainingWizard.materializeHint', '物化路径：derived/tenant-*/{datasetId}/train-sample-{ratio|count}-{yyyyMMdd}/，派生数据集名：{dataset}-train-sample-*') }}</p>
          </div>
          </div>
          <div v-if="w.selectedDataset?.purpose !== 'training'" class="split-block split-block--test">
          <div class="split-block__title"><PhShuffle :size="13" weight="bold" /> {{ tt('trainingWizard.splitTest', '测试集') }}</div>
          <div class="row">
            <label class="field field--grow">
              <span class="field__label">{{ tt('trainingWizard.testDataset', '测试集（可选）') }}</span>
              <select v-model="w.form.testDatasetId" class="field__control" :disabled="!w.canEditDataModel" @change="onTestDatasetChange">
                <option value="">—</option>
                <option v-for="d in w.datasets" :key="d.id" :value="String(d.id)">{{ d.name }} · {{ sizeText(d.sampleCount, d.sizeBytes) }}</option>
              </select>
            </label>
            <label v-if="selectedTestDataset && w.testSubsets.length" class="field field--grow">
              <span class="field__label">{{ tt('trainingWizard.testSubset', '测试子集（可选）') }}</span>
              <select v-model="w.form.testSubsetId" class="field__control" :disabled="!w.canEditDataModel">
                <option value="">{{ tt('trainingWizard.wholeDataset', '整份数据集') }}</option>
                <option v-for="s in w.testSubsets" :key="s.id" :value="String(s.id)">{{ subsetLabel(s) }}</option>
              </select>
            </label>
          </div>
          <div v-if="w.form.testDatasetId" class="sub" data-split="test">
            <label class="field field--check"><input v-model="w.form.testSamplingEnabled" type="checkbox" :disabled="!w.canEditScheduling" /> <PhShuffle :size="13" /> {{ tt('trainingWizard.testSampling', '测试集采样') }}</label>
            <div v-if="w.form.testSamplingEnabled" class="grid">
              <label class="field"><span class="field__label">{{ tt('trainingWizard.samplingMode', '采样方式') }}</span>
                <select v-model="w.form.testSamplingMode" class="field__control"><option value="ratio">{{ tt('trainingWizard.samplingRatio', '按比例') }}</option><option value="count">{{ tt('trainingWizard.samplingCount', '按条数') }}</option></select></label>
              <label v-if="w.form.testSamplingMode === 'ratio'" class="field"><span class="field__label">{{ tt('trainingWizard.ratio', '比例(0-1)') }}</span>
                <div class="ratio-row">
                  <input v-model.number="w.form.testSamplingRatio" class="field__control" type="number" min="0" max="1" step="0.01" />
                  <button class="btn btn--sm ratio-btn" type="button" :disabled="!w.canEditScheduling" @click="scaleRatio('testSamplingRatio', 0.1)">÷10</button>
                  <button class="btn btn--sm ratio-btn" type="button" :disabled="!w.canEditScheduling" @click="scaleRatio('testSamplingRatio', 10)">×10</button>
                  <span class="muted ratio-est">≈ {{ estCount(selectedTestDataset?.sampleCount, 'ratio', w.form.testSamplingRatio, w.form.testSamplingCount) }} {{ tt('trainingWizard.samples', '条') }}</span>
                </div></label>
              <label v-else class="field"><span class="field__label">{{ tt('trainingWizard.count', '条数') }}</span>
                <input v-model.number="w.form.testSamplingCount" class="field__control" type="number" min="1" /></label>
            </div>
            <label v-if="w.form.testSamplingEnabled" class="field field--check"><input v-model="w.form.testMaterialize" type="checkbox" :disabled="!w.canEditScheduling" /> <PhPackage :size="12" /> {{ tt('trainingWizard.materialize', '物化采样数据集') }} <HintBubble :text="tt('trainingWizard.materializeRules', MATERIALIZE_RULES)" /></label>
            <p v-if="w.form.testSamplingEnabled && w.form.testMaterialize" class="plan__hint muted">{{ tt('trainingWizard.materializeHint', '物化路径：derived/tenant-*/{datasetId}/train-sample-{ratio|count}-{yyyyMMdd}/，派生数据集名：{dataset}-train-sample-*') }}</p>
          </div>
          </div>
        </div>

        <!-- ④ 训练编排 -->
        <div v-else-if="w.step === 3" class="card">
          <h3 class="card__title">{{ tt('trainingWizard.step.pipeline', '训练编排') }}</h3>
          <p v-if="lockReason('sched')" class="plan__hint is-warn">{{ lockReason('sched') }}</p>
          <fieldset class="wiz__fs" :disabled="!w.canEditScheduling">
          <div class="row">
            <label class="field field--grow">
              <span class="field__label">{{ tt('training.method', '训练方法') }}</span>
              <select :value="w.form.method" class="field__control" @change="w.setMethod(($event.target as HTMLSelectElement).value as TrainingMethod)">
                <option v-for="m in methods" :key="m" :value="m">{{ tt(`trainingMethod.${m}`, m) }}</option>
              </select>
            </label>
            <label class="field field--grow">
              <span class="field__label">{{ tt('training.recipe', '训练配方') }}</span>
              <select :value="w.form.trainerId" class="field__control" @change="w.setTrainer(($event.target as HTMLSelectElement).value)">
                <option value="">{{ tt('trainingWizard.recipeAuto', '自动（按方法）') }}</option>
                <option v-for="r in w.recipes" :key="r.id" :value="r.id">{{ r.displayName || r.id }}</option>
              </select>
            </label>
          </div>
          <HyperparamForm
            :schema="w.hyperparamsSchema"
            :model-value="w.form.hyperparams"
            :method="w.form.method"
            @update:model-value="(v: Record<string, unknown>) => (w.form.hyperparams = v)"
          />
          </fieldset>
          <div class="row">
            <label class="field field--grow"><span class="field__label">{{ tt('training.precision', '精度') }}</span>
              <select v-model="w.form.precision" class="field__control" :disabled="!w.canEditScheduling">
                <option v-for="p in w.precisionOptions" :key="p" :value="p">{{ p }}</option>
              </select></label>
            <label class="field field--grow"><span class="field__label">{{ tt('trainingWizard.resumeFrom', '从检查点续跑（latest 或 s3 uri，可选）') }}</span>
              <input v-model="w.form.resumeFrom" class="field__control" :disabled="!w.canEditScheduling" placeholder="latest" /></label>
          </div>
          <div class="sub">
            <label class="field field--check"><input v-model="w.form.checkpointEnabled" type="checkbox" :disabled="!w.canEditScheduling" /> {{ tt('trainingWizard.checkpoint', '保存检查点') }}</label>
            <div v-if="w.form.checkpointEnabled" class="grid">
              <label class="field"><span class="field__label">{{ tt('trainingWizard.ckptSteps', '每 N 步') }}</span>
                <input v-model.number="w.form.checkpointSteps" class="field__control" type="number" min="0" :disabled="!w.canEditScheduling" /></label>
              <label class="field"><span class="field__label">{{ tt('trainingWizard.ckptEpochs', '每 N 轮') }}</span>
                <input v-model.number="w.form.checkpointEpochs" class="field__control" type="number" min="0" :disabled="!w.canEditScheduling" /></label>
              <label class="field"><span class="field__label">{{ tt('trainingWizard.ckptKeep', '保留份数') }}</span>
                <input v-model.number="w.form.checkpointKeep" class="field__control" type="number" min="1" :disabled="!w.canEditScheduling" /></label>
            </div>
            <label class="field field--check">
              <input v-model="w.form.checkpointSaveOptimizer" type="checkbox" :disabled="!w.canEditScheduling" />
              {{ tt('trainingWizard.saveOptimizer', '保存优化器状态（推荐）') }}
            </label>
            <p v-if="w.form.checkpointEnabled && !w.form.checkpointSaveOptimizer" class="plan__hint is-warn">
              {{ tt('trainingWizard.saveOptimizerOffHint', '仅保存权重将丢失优化器动量与学习率调度进度，续训初期 Loss 可能出现跳变。') }}
            </p>
          </div>
        </div>

        <!-- ⑤ 资源调度 -->
        <div v-else-if="w.step === 4" class="card">
          <h3 class="card__title">{{ tt('trainingWizard.step.resource', '资源调度') }}</h3>
          <p v-if="lockReason('sched')" class="plan__hint is-warn">{{ lockReason('sched') }}</p>
          <div class="row node-row">
            <label class="field field--grow">
              <span class="field__label">{{ tt('trainingWizard.node', '指定节点') }}（{{ tt('trainingWizard.important', '重要') }}）</span>
              <select v-model="w.form.nodeId" class="field__control" :disabled="!w.canEditScheduling">
                <option value="">{{ tt('trainingWizard.nodeAuto', '自动分配（按需调度）') }}</option>
                <option v-for="n in filteredNodes" :key="n.nodeId" :value="n.nodeId">{{ nodeOptionLabel(n) }}</option>
              </select>
            </label>
            <div class="accel-inline">
              <span class="plan__k">{{ tt('trainingWizard.accelerator', '加速器') }}</span>
              <span v-if="w.selectedNode" class="chips">
                <span class="chip">{{ accelPlatform(w.selectedNode) }}</span>
                <span class="chip">{{ w.selectedNode.vendor || 'cpu' }}</span>
                <span class="chip">×{{ w.selectedNode.gpuCount || 0 }} GPU</span>
              </span>
              <span v-else class="muted">{{ tt('trainingWizard.nodeAutoShort', '自动') }}</span>
            </div>
          </div>
          <p v-if="w.selectedNode" class="node-detail muted">
            <span v-if="w.selectedNode.env?.gpus?.[0]?.name" class="chip">{{ w.selectedNode.env.gpus[0].name }}</span>
            {{ nodeDetails(w.selectedNode) }}
          </p>
          <div class="row">
            <label class="field field--grow"><span class="field__label">{{ tt('trainingWizard.vendor', '厂商系列（偏好）') }}</span>
              <select v-model="w.form.gpuType" class="field__control" :disabled="!w.canEditScheduling" @change="onVendorChange">
                <option value="">{{ tt('trainingWizard.vendorAuto', '自动') }}</option>
                <option value="nvidia">nvidia</option><option value="amd">amd</option>
                <option value="huawei">huawei</option><option value="intel">intel</option>
              </select></label>
            <label class="field field--grow"><span class="field__label">{{ tt('trainingWizard.platform', '计算平台') }}</span>
              <select v-model="w.form.platform" class="field__control" :disabled="!w.canEditScheduling" @change="onPlatformChange">
                <option value="auto">auto</option><option value="cuda">CUDA (NVIDIA)</option>
                <option value="rocm">ROCm (AMD)</option><option value="cann">{{ tt('trainingWizard.platformCann', 'CANN (华为昇腾)') }}</option>
                <option value="cpu">CPU</option>
              </select></label>
          </div>
          <div class="row">
            <label class="field field--grow"><span class="field__label">{{ tt('trainingWizard.nodes', '节点数') }}</span>
              <input v-model.number="w.form.nodeCount" class="field__control" type="number" min="1" :disabled="!w.canEditScheduling" /></label>
            <label class="field field--grow"><span class="field__label">GPU {{ tt('trainingWizard.count', '卡数') }}</span>
              <input v-model.number="w.form.gpuCount" class="field__control" type="number" min="1" :max="gpuCountMax" :disabled="!w.canEditScheduling" /></label>
          </div>
          <div class="row">
            <label class="field field--grow"><span class="field__label">{{ tt('trainingWizard.pool', '资源池') }}</span>
              <input v-model="w.form.resourcePool" class="field__control" :disabled="!w.canEditScheduling" /></label>
          </div>
          <div class="row">
            <label class="field field--grow"><span class="field__label">{{ tt('training.priority', '优先级') }}</span>
              <input v-model.number="w.form.priority" class="field__control" type="number" /></label>
            <label class="field field--grow"><span class="field__label">{{ tt('trainingWizard.silentTimeout', '静默超时(s)') }}</span>
              <input v-model.number="w.form.heartbeatSeconds" class="field__control" type="number" min="60" :disabled="!w.canEditScheduling" /></label>
          </div>
          <div class="row">
            <label class="field field--grow field--check"><input v-model="w.form.autoRetry" type="checkbox" :disabled="!w.canEditScheduling" /> {{ tt('trainingWizard.allowRetry', '允许重试') }}</label>
            <label class="field field--grow"><span class="field__label">{{ tt('training.maxRetries', '最大重试次数') }}</span>
              <input v-model.number="w.form.maxRetries" class="field__control" type="number" min="0" :disabled="!w.canEditScheduling || !w.form.autoRetry" /></label>
          </div>
          <div class="sub plan">
            <p v-if="w.form.gpuType && !w.nodes.some((n) => (n.vendor || 'cpu') === w.form.gpuType)" class="plan__hint is-warn">
              {{ tt('trainingWizard.noVendorNode', '当前无该厂商的在线节点：节点候选已回退全部，可调整厂商或等待节点上线。') }}
            </p>
            <p v-if="!w.nodes.length" class="plan__hint muted">
              {{ tt('trainingWizard.noNodeHint', '当前无在线计算节点：将按调度运行；如镜像/节点未就绪，可切换运行时工作器模式（MAAS_TRAINING_CONTAINERIZED=false）。') }}
            </p>
            <p v-else-if="w.form.nodeId && w.fitLoading" class="plan__hint muted">{{ tt('common.loading', '加载中...') }}</p>
            <p v-else-if="w.form.nodeId && w.nodeFit" class="plan__hint" :class="w.nodeFit.fits ? 'is-ok' : 'is-warn'">
              {{ w.nodeFit.fits ? tt('trainingWizard.fitOk', '所选节点可承载该模型') : tt('trainingWizard.fitWarn', '所选节点可能无法承载该模型') }}
            </p>
          </div>
        </div>

        <!-- ⑥ 容器镜像 -->
        <div v-else-if="w.step === 5" class="card">
          <h3 class="card__title">{{ tt('trainingWizard.step.image', '容器镜像') }}</h3>
          <p v-if="lockReason('sched')" class="plan__hint is-warn">{{ lockReason('sched') }}</p>
          <div class="sub plan">
            <div class="plan__row">
              <span class="plan__k">{{ tt('trainingWizard.baseImage', '基础镜像') }}</span>
              <span class="plan__v mono">
                {{ w.resolvingImage ? tt('common.loading', '加载中...') : (w.resolvedImage || tt('training.imageAuto', '按节点自动匹配')) }}
                <small class="plan__note">{{ tt('trainingWizard.baseImageHint', '运行时镜像将在此基础上构建') }}</small>
              </span>
            </div>
            <div class="plan__row">
              <span class="plan__k">{{ tt('trainingWizard.runtimeImage', '运行时镜像') }}</span>
              <span class="plan__v runtime-image">
                <select v-model="w.runtimeImageSel" class="field__control" :disabled="!w.canEditScheduling">
                  <option value="">{{ tt('trainingWizard.runtimeAuto', '自动（{img}）', { img: w.runtimeImageResolved || '—' }) }}</option>
                  <option v-for="c in w.runtimeImages?.statics || []" :key="c.image" :value="c.image">
                    {{ c.image }}{{ c.available ? '' : tt('trainingWizard.imageUnavailable', '（不可达）') }}
                  </option>
                  <option v-for="img in w.runtimeImages?.dynamic || []" :key="img" :value="img">{{ img }}（dynamic）</option>
                </select>
                <select v-model="runtimeContent" class="field__control runtime-image__content" :disabled="!w.canEditScheduling">
                  <option v-for="cv in w.runtimeImages?.contentVariants || ['standard']" :key="cv" :value="cv">{{ cv }}</option>
                </select>
                <button class="btn btn--sm" type="button" :disabled="!w.canEditScheduling || building" @click="onBuildRuntimeImage">
                  {{ building ? tt('common.loading', '构建中…') : tt('trainingWizard.buildImage', '构建…') }}
                </button>
              </span>
            </div>
            <p v-if="w.runtimeImages?.resolved && !w.runtimeImages.resolved.available" class="plan__hint is-warn">
              {{ tt('trainingWizard.runtimeUnavailable', '默认运行时镜像在本地 registry 不可达：可点击「构建…」生成，或选择其它候选。') }}
            </p>
            <div v-if="w.buildDetail" class="build-progress">
              <div class="build-progress__head">
                <span class="chip" :class="w.buildDetail.status === 'succeeded' ? 'chip--ok' : (w.buildDetail.status === 'failed' ? 'chip--warn' : '')">
                  {{ tt('trainingWizard.buildStatus', '构建') }}: {{ w.buildDetail.status }}{{ w.buildDetail.phase ? ' · ' + w.buildDetail.phase : '' }}
                </span>
                <span class="muted">{{ w.buildDetail.progress ?? 0 }}%</span>
              </div>
              <div class="build-progress__bar"><i :style="{ width: (w.buildDetail.progress ?? 0) + '%' }" /></div>
              <p v-if="w.buildDetail.errorMessage" class="plan__hint is-warn">{{ readableRuntimeError(w.buildDetail.errorMessage) }}</p>
              <p v-else-if="w.buildDetail.imageRepository" class="plan__hint muted mono">
                {{ w.buildDetail.imageRepository }}{{ w.buildDetail.imageDigest ? '@' + String(w.buildDetail.imageDigest).slice(0, 19) : '' }}
              </p>
              <pre v-if="w.buildLogs.length" class="build-progress__log">{{ w.buildLogs.slice(-8).join('\n') }}</pre>
            </div>
            <p v-if="!w.form.nodeId && w.resolvedNodeHint" class="plan__hint muted">
              {{ tt('trainingWizard.autoImageHint', '自动分配：按首个在线节点 {node} 预估镜像（实际以派发节点为准）', { node: w.resolvedNodeHint }) }}
            </p>
          </div>
          <label class="field">
            <span class="field__label">{{ tt('trainingWizard.imageOverride', '高级：手填运行时镜像（覆盖，可选）') }}</span>
            <input v-model="w.form.imageOverride" class="field__control" :disabled="!w.canEditScheduling" placeholder="maas/model-trainer:cpu-0.2.3" />
          </label>
        </div>

        <!-- ⑦ 作业输出 -->
        <div v-else class="card">
          <h3 class="card__title">{{ tt('trainingWizard.step.output', '作业输出') }}</h3>
          <p v-if="lockReason('output')" class="plan__hint is-warn">{{ lockReason('output') }}</p>
          <label class="field">
            <span class="field__label">{{ tt('trainingWizard.outputName', '输出产物名') }}</span>
            <input v-model="w.form.outputName" class="field__control" :disabled="!w.canEditOutput" :placeholder="tt('trainingWizard.outputNameHint', '默认 {base}-finetune-{yyyyMMdd}')" />
          </label>
          <label class="field">
            <span class="field__label">{{ tt('trainingWizard.outputPath', '输出子路径（可选）') }}</span>
            <input v-model="w.form.outputPath" class="field__control" :disabled="!w.canEditOutput" placeholder="proj/run" />
          </label>
          <p class="muted">{{ tt('trainingWizard.outputHint', '前缀由系统固定；仅可自定义尾部子路径。') }}</p>
          <p class="muted">{{ tt('trainingWizard.outputPredict', '预计输出：') }} <span class="mono">{{ predictedOutputName }}</span>{{ w.form.outputPath ? ' / ' + w.form.outputPath : '' }}（{{ tt('trainingWizard.outputConflict', '重名自动加 -v2 等版本后缀') }}）</p>
        </div>

        <div class="wiz__foot">
          <button class="btn" type="button" :disabled="w.step === 0" @click="prev"><PhArrowLeft :size="14" /> {{ tt('trainingWizard.prev', '上一步') }}</button>
          <button v-if="w.step < WIZARD_STEPS.length - 1" class="btn btn--primary" type="button" :disabled="!canNext" @click="next">
            {{ tt('trainingWizard.next', '下一步') }} <PhArrowRight :size="14" />
          </button>
          <span class="wiz__spacer" />
          <button class="btn btn--validate" type="button" @click="validateVisible = true"><PhCheckCircle :size="15" weight="fill" /> {{ tt('trainingWizard.validate.open', '校验') }}</button>
          <button class="btn" type="button" @click="onCancel">{{ isView ? tt('trainingDetail.backToList', '返回列表') : tt('common.cancel', '取消') }}</button>
          <button v-if="!isView && !isEdit" class="btn" type="button" @click="onSaveDraft">{{ tt('trainingWizard.saveDraft', '保存草稿') }}</button>
          <template v-if="w.step === WIZARD_STEPS.length - 1">
            <button v-if="isView" class="btn btn--primary" type="button" @click="cloneCurrent">
              <PhPlus :size="15" /> {{ tt('trainingWizard.cloneFromView', '复制为新任务') }}
            </button>
            <button v-else class="btn btn--primary" type="button" :disabled="!canSubmit || w.submitting" @click="onSubmit">
              <PhRocket :size="15" /> {{ w.submitting ? tt('common.loading', '提交中…') : (isEdit ? tt('trainingWizard.save', '保存') : tt('trainingWizard.submit', '提交作业')) }}
            </button>
          </template>
          <span v-if="!canNext && w.step < WIZARD_STEPS.length - 1" class="wiz__hint muted">{{ tt('trainingWizard.stepIncomplete', '请先完成本步必填项') }}</span>
        </div>
      </section>

      <!-- 摘要面板 -->
      <aside class="wiz__summary">
        <h3 class="card__title">{{ tt('trainingWizard.summary', '摘要') }}</h3>
        <dl class="sum">
          <div><dt>{{ tt('training.name', '任务名称') }}</dt><dd>{{ w.form.name || '—' }}</dd></div>
          <div><dt><PhCube :size="13" /> {{ tt('training.baseModel', '基座模型') }}</dt>
            <dd>{{ w.selectedModel?.name || '—' }}<span v-if="w.form.baseModelVariant"> · {{ w.form.baseModelVariant }}</span>
              <span v-if="w.selectedModel?.sizeBytes" class="muted"> · {{ formatBytes(w.selectedModel.sizeBytes) }}</span></dd></div>
          <div><dt><PhDatabase :size="13" /> {{ tt('training.dataset', '数据集') }}</dt>
            <dd>{{ w.selectedDataset?.name || '—' }}<span v-if="selectedTrainSubset"> · {{ selectedTrainSubset.name }}</span>
              <span v-if="w.form.trainSplit"> · {{ w.form.trainSplit }}</span>
              <span v-if="w.selectedDataset" class="muted"> · {{ sizeText(w.selectedDataset.sampleCount, w.selectedDataset.sizeBytes) }}</span></dd></div>
          <div v-if="w.form.validationSplit"><dt>val</dt><dd>{{ w.form.validationSplit }}</dd></div>
          <div v-if="w.form.testSplit"><dt>test</dt><dd>{{ w.form.testSplit }}</dd></div>
          <div v-if="w.form.validationDatasetId"><dt>{{ tt('trainingWizard.valDataset', '验证集') }}</dt>
            <dd>{{ selectedValDataset?.name || '—' }}<span v-if="selectedValSubset"> · {{ selectedValSubset.name }}</span></dd></div>
          <div v-if="w.form.testDatasetId"><dt>{{ tt('trainingWizard.testDataset', '测试集') }}</dt>
            <dd>{{ selectedTestDataset?.name || '—' }}<span v-if="selectedTestSubset"> · {{ selectedTestSubset.name }}</span></dd></div>
          <div><dt>{{ tt('training.method', '方法') }} / {{ tt('training.recipe', '配方') }}</dt>
            <dd>{{ w.form.method }} · {{ w.selectedRecipe?.displayName || w.selectedRecipe?.id || '—' }}</dd></div>
          <div><dt>{{ tt('training.precision', '精度') }}</dt><dd>{{ w.form.precision }}</dd></div>
          <div><dt>{{ tt('trainingWizard.platform', '计算平台') }} / {{ tt('trainingWizard.vendor', '厂商') }}</dt>
            <dd>{{ w.form.platform }}{{ w.form.gpuType ? ' · ' + w.form.gpuType : '' }}</dd></div>
          <div><dt>{{ tt('trainingWizard.node', '指定节点') }}</dt>
            <dd>{{ w.selectedNode ? `${w.selectedNode.hostname || w.selectedNode.nodeId} · ${accelPlatform(w.selectedNode)} ×${w.selectedNode.gpuCount || 0}` : (w.resolvedNodeHint ? `${tt('trainingWizard.nodeAutoShort', '自动')} · ${w.resolvedNodeHint}` : tt('trainingWizard.nodeAutoShort', '自动')) }}</dd></div>
          <div><dt>{{ tt('trainingWizard.baseImage', '基础镜像') }}</dt><dd class="mono">{{ w.resolvedImage || '—' }}</dd></div>
          <div><dt>{{ tt('trainingWizard.runtimeImage', '运行时镜像') }}</dt><dd class="mono">{{ w.runtimeImageSel || w.runtimeImageResolved || '—' }}</dd></div>
          <div><dt>GPU / {{ tt('trainingWizard.nodes', '节点数') }} / {{ tt('trainingWizard.pool', '资源池') }}</dt>
            <dd>{{ w.form.gpuCount ?? '—' }} × {{ w.form.nodeCount || 1 }}{{ w.form.resourcePool ? ' · ' + w.form.resourcePool : '' }}</dd></div>
          <div><dt>{{ tt('trainingWizard.retry', '重试') }}</dt>
            <dd>{{ w.form.autoRetry ? tt('trainingWizard.retryOn', '允许（最多 {n} 次）', { n: w.form.maxRetries ?? 10 }) : tt('trainingWizard.retryOff', '不重试') }}</dd></div>
          <div><dt>{{ tt('trainingWizard.sampling', '采样') }}</dt>
            <dd>{{ w.form.samplingEnabled ? tt('trainingWizard.trainSampling', '训练集采样') : tt('trainingWizard.off', '关闭') }}{{ w.form.validationDatasetId && w.form.valSamplingEnabled ? ' · ' + tt('trainingWizard.valSampling', '验证集采样') : '' }}{{ w.form.testDatasetId && w.form.testSamplingEnabled ? ' · ' + tt('trainingWizard.testSampling', '测试集采样') : '' }}
              · {{ tt('trainingWizard.checkpoint', '检查点') }} {{ w.form.checkpointEnabled ? tt('trainingWizard.on', '开') : tt('trainingWizard.off', '关') }}</dd></div>
          <div v-if="w.form.resumeFrom"><dt>{{ tt('trainingWizard.resumeFrom', '续跑') }}</dt><dd class="mono">{{ w.form.resumeFrom }}</dd></div>
          <div><dt>{{ tt('trainingWizard.outputName', '输出') }}</dt>
            <dd>{{ predictedOutputName }}{{ w.form.outputPath ? ' · ' + w.form.outputPath : '' }}</dd></div>
          <div v-if="w.form.tags.length"><dt>{{ tt('trainingWizard.tags', '标签') }}</dt><dd>{{ w.form.tags.join(', ') }}</dd></div>
        </dl>
        <p class="sum__ok" :class="{ 'is-ok': canSubmit }">
          <PhCheckCircle v-if="canSubmit" :size="14" weight="fill" /> {{ canSubmit ? tt('trainingWizard.ready', '可提交') : tt('trainingWizard.incomplete', '请完成必填步骤') }}
        </p>
      </aside>
    </div>

    <ValidateDialog :visible="validateVisible" :payload="validatePayload" :schema="w.hyperparamsSchema" :context="validateContext" @close="validateVisible = false" />
    <PrepareDrawer :visible="drawer.visible" :kind="drawer.kind" @close="drawer.visible = false" @created="onPrepared" />
  </div>
</template>

<style scoped>
.wiz { display: grid; grid-template-columns: minmax(0, 1fr) 320px; gap: var(--space-4); align-items: start; }
@media (max-width: 1080px) { .wiz { grid-template-columns: 1fr; } }
.card { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); }
.card__title { margin: 0 0 var(--space-4); font-size: var(--fs-h3); }
.field { display: flex; flex-direction: column; gap: 4px; margin-bottom: var(--space-3); }
.field--grow { flex: 1; }
.field--check { flex-direction: row; align-items: center; gap: var(--space-2); }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { height: 32px; padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); }
textarea.field__control { height: auto; padding: var(--space-2); }
.row { display: flex; gap: var(--space-3); align-items: flex-end; }
.grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-2) var(--space-4); }
.sub { margin-top: var(--space-3); border-top: 1px dashed var(--border); padding-top: var(--space-3); }
.filter-bar { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-bottom: var(--space-3); align-items: center; }
.filter-bar__search { flex: 1 1 180px; min-width: 150px; }
.filter-bar select { flex: 0 1 auto; }
.filter-bar.is-locked { opacity: 0.75; }
.size-range { display: flex; align-items: center; gap: var(--space-2); margin: 0 0 var(--space-3); font-size: var(--fs-small); }
.size-range__label { color: var(--text-tertiary); flex: 0 0 auto; }
.size-range input[type="range"] { flex: 1 1 120px; min-width: 80px; accent-color: var(--color-primary, #3b82f6); }
.size-range__text { flex: 0 0 auto; min-width: 130px; text-align: end; }
.range-caption { font-size: var(--fs-small); margin: -6px 0 var(--space-3); }
.range-head { font-size: var(--fs-small); color: var(--text-tertiary); margin: var(--space-3) 0 2px; }
.materialize-all { margin-top: var(--space-3); font-size: var(--fs-small); }
.materialize-all .field--check { font-size: var(--fs-small); color: var(--text-secondary); display: inline-flex; align-items: center; gap: 4px; }
.materialize-all__hint { margin: 2px 0 0 22px; font-size: 11px; color: var(--text-tertiary); }
.ratio-row { display: flex; align-items: center; gap: 6px; }
.ratio-row .field__control { width: 96px; }
.ratio-btn { padding: 2px 6px; height: auto; font-size: 11px; }
.ratio-est { white-space: nowrap; }
.materialize-all .field--check { font-size: var(--fs-small); color: var(--text-secondary); }
.materialize-all svg { color: var(--color-primary, #3b82f6); }
.split-version { border: 1px solid rgba(16, 185, 129, 0.3); background: rgba(16, 185, 129, 0.06); border-radius: var(--radius-md, 8px); padding: var(--space-3); margin-top: var(--space-3); font-size: var(--fs-small); }
.split-version__title { font-size: var(--fs-small); font-weight: 600; color: #10b981; margin-bottom: var(--space-2); }
.tv-summary { display: flex; flex-wrap: wrap; gap: 6px; margin-top: var(--space-2); }
.chip--warn { border-color: rgba(245, 158, 11, 0.4); color: #f59e0b; }
.split-block { border: 1px solid var(--border); border-radius: var(--radius-md, 8px); padding: var(--space-3); margin-top: var(--space-3); font-size: var(--fs-small); }
.split-block .field__label, .split-block .field--check, .split-block .plan__hint, .split-block label { font-size: var(--fs-small); }
.split-block input[type=checkbox] { accent-color: var(--accent, var(--color-primary)); }
.split-block__title { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); font-weight: 600; color: var(--accent, var(--text-primary)); margin-bottom: var(--space-2); }
.split-block--train { --accent: #3b82f6; background: rgba(59, 130, 246, 0.06); border-color: rgba(59, 130, 246, 0.25); }
.split-block--val { --accent: #10b981; background: rgba(16, 185, 129, 0.06); border-color: rgba(16, 185, 129, 0.25); }
.split-block--test { --accent: #f59e0b; background: rgba(245, 158, 11, 0.06); border-color: rgba(245, 158, 11, 0.25); }
.node-row { align-items: flex-end; }
.accel-inline { display: flex; flex-direction: column; gap: 4px; padding-bottom: 2px; min-width: 160px; }
.node-detail {
  margin: var(--space-2) 0 var(--space-4);
  padding: 8px 12px;
  font-size: var(--fs-small);
  display: flex; flex-wrap: wrap; gap: 8px; align-items: center;
  background: var(--surface-2, rgba(148, 163, 184, 0.08));
  border-radius: var(--radius-md, 8px);
  line-height: 1.6;
}
.wiz__spacer { flex: 1 1 auto; }
.btn--validate { color: var(--color-primary, #3b82f6); border-color: var(--color-primary, #3b82f6); }
.btn--validate:hover { background: rgba(59, 130, 246, 0.08); }
.plan__note { display: block; font-size: var(--fs-tiny, 12px); color: var(--text-tertiary); font-weight: 400; margin-top: 1px; }
.runtime-image { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; justify-content: flex-end; }
.runtime-image select { max-width: 320px; }
.runtime-image__content { max-width: 120px; }
.btn--sm { padding: 2px 10px; font-size: var(--fs-small); height: auto; }
.build-progress { margin-top: var(--space-2); padding: var(--space-2) var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md, 8px); }
.build-progress__head { display: flex; justify-content: space-between; align-items: center; font-size: var(--fs-small); }
.build-progress__bar { height: 4px; margin: 6px 0; background: var(--surface-2, rgba(148,163,184,0.2)); border-radius: 999px; overflow: hidden; }
.build-progress__bar i { display: block; height: 100%; background: var(--color-primary, #3b82f6); transition: width .3s ease; }
.build-progress__log { margin: 6px 0 0; max-height: 120px; overflow: auto; font-size: 11px; line-height: 1.5; color: var(--text-tertiary); white-space: pre-wrap; }
.chips { display: flex; flex-wrap: wrap; gap: 6px; margin: var(--space-2) 0 var(--space-3); align-items: center; }
.chip {
  display: inline-flex; align-items: center; padding: 1px 8px; border-radius: 999px;
  font-size: var(--fs-tiny, 12px); background: var(--surface-2, rgba(148,163,184,0.14)); color: var(--text-secondary);
}
.chip--ok { color: var(--color-success); background: rgba(16,185,129,0.12); }
.chip--warn { color: var(--color-warning); background: rgba(245,158,11,0.12); }
.variant-card {
  margin-top: var(--space-2); padding: var(--space-3); border: 1px solid var(--border);
  border-radius: var(--radius-md, 8px); background: var(--surface-1, transparent);
}
.variant-card__title { font-weight: 600; font-size: var(--fs-small); margin-bottom: var(--space-2); }
.variant-card__meta { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.variant-card__detail { margin: var(--space-2) 0 0; font-size: var(--fs-small); color: var(--text-tertiary); }
.draft-banner {
  display: flex; align-items: center; justify-content: space-between; gap: var(--space-3);
  margin: var(--space-3) 0; padding: var(--space-2) var(--space-3);
  background: var(--color-info-soft, rgba(59, 130, 246, 0.1));
  border: 1px solid var(--color-info, #3b82f6); border-radius: var(--radius-md, 8px);
  font-size: var(--fs-small);
}
.draft-banner .btn--sm { padding: 2px 10px; font-size: var(--fs-small); }
.wiz__fs { border: 0; margin: 0; padding: 0; min-inline-size: auto; }
.wiz__fs:disabled { opacity: 0.7; }
.plan__row { display: flex; justify-content: space-between; gap: var(--space-3); font-size: var(--fs-small); margin-bottom: 4px; }
.plan__k { color: var(--text-tertiary); }
.plan__v { color: var(--text-primary); text-align: end; }
.plan__v.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.plan__hint { margin: var(--space-2) 0 0; font-size: var(--fs-small); }
.plan__hint.is-ok { color: var(--color-success); }
.plan__hint.is-warn { color: var(--color-warning); }
.wiz__foot { display: flex; align-items: center; gap: var(--space-3); margin-top: var(--space-4); }
.wiz__hint { font-size: var(--fs-small); }
.wiz__summary { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); position: sticky; top: var(--space-4); }
.sum { margin: 0; display: flex; flex-direction: column; gap: var(--space-2); }
.sum div { display: flex; justify-content: space-between; align-items: baseline; gap: var(--space-3); font-size: var(--fs-small); }
.sum dt { display: inline-flex; align-items: center; gap: 4px; color: var(--text-tertiary); flex: 0 0 auto; }
.sum dd { margin: 0; color: var(--text-primary); text-align: end; white-space: normal; overflow-wrap: anywhere; word-break: break-word; min-width: 0; }
.sum__ok { display: inline-flex; align-items: center; gap: 4px; margin: var(--space-3) 0 0; font-size: var(--fs-small); color: var(--color-warning); }
.sum__ok.is-ok { color: var(--color-success); }
.btn { display: inline-flex; align-items: center; gap: var(--space-1); height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
</style>
