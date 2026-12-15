/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 训练创建向导状态（ADR-0014 / P2）。
 *
 * 分步表单、配方 schema 驱动的超参、选项加载（基模/变体/数据集/配方）、草稿与提交。
 */
import { defineStore } from 'pinia'
import { computed, ref, watch } from 'vue'
import { tt } from '@/utils/i18nText'
import { createTrainingJob, updateTrainingJob, getTrainingJob, getTrainerRecipes, resolveTrainingImage, getTrainingDraft, saveTrainingDraft, deleteTrainingDraft, getRuntimeImages, buildRuntimeImage, getRuntimeBuild, getRuntimeBuildEvents, type HyperparamSpec, type TrainerRecipe, type CreateTrainingJobBody, type RuntimeImagesView, type RuntimeBuildDetail } from '@/api/training'
import { listBaseModels, listModelVariants } from '@/api/baseModels'
import { getDataset, getLatestDatasetTransformTask, getTrainingVersionSummary, listDatasets, listDatasetSubsets, materializeTrainingVersion as apiMaterializeTrainingVersion, materializeTrainingVersionFromSubsets as apiMaterializeTrainingVersionFromSubsets, type DatasetSubset, type TrainingVersionSummary } from '@/api/datasets'
import { listNodes, getNodeFit, type Node, type NodeFit } from '@/api/nodes'
import type { BaseModel, Dataset, ModelAssetVariant, TrainingMethod, TrainingJob } from '@/api/types'

/** 向导表单（分组扁平化存放）。 */
export interface WizardForm {
  name: string
  description: string
  tags: string[]
  baseModelId: string
  baseModelVariant: string
  datasetId: string
  validationDatasetId: string
  testDatasetId: string
  trainSubsetId: string
  validationSubsetId: string
  testSubsetId: string
  /** 训练版本 split（datasetId 为训练版本 ID 时使用）。 */
  trainSplit: string
  validationSplit: string
  testSplit: string
  method: TrainingMethod
  trainerId: string
  hyperparams: Record<string, unknown>
  /** 运行后端：auto/gpu/cpu/dry-run（写入 hyperparams.backend，运行时据此选设备）。 */
  backend: string
  /** 计算平台：auto/cuda/rocm/cpu（映射 backend；cuda/rocm 提示厂商）。 */
  platform: string
  /** 精度：auto/bf16/fp16/fp32（非 auto 时写入 hyperparams.precision）。 */
  precision: string
  gpuCount: number | null
  nodeCount: number
  gpuType: string
  resourcePool: string
  priority: number | null
  autoRetry: boolean
  maxRetries: number | null
  heartbeatSeconds: number | null
  /** 指定计算节点（空=自动调度）。 */
  nodeId: string
  /** 数据采样：按 train/validation/test 各自（写入 hyperparams.sampling.{split}）。 */
  samplingEnabled: boolean
  samplingMode: 'ratio' | 'count'
  samplingRatio: number
  samplingCount: number
  samplingStrategy: 'random' | 'stratified'
  samplingSeed: number
  valSamplingEnabled: boolean
  valSamplingMode: 'ratio' | 'count'
  valSamplingRatio: number
  valSamplingCount: number
  testSamplingEnabled: boolean
  testSamplingMode: 'ratio' | 'count'
  testSamplingRatio: number
  testSamplingCount: number
  /** 采样同时物化到对象存储（血缘/复用）。 */
  trainMaterialize: boolean
  valMaterialize: boolean
  testMaterialize: boolean
  /** 检查点（写入 hyperparams.checkpoint）。 */
  checkpointEnabled: boolean
  checkpointSteps: number
  checkpointEpochs: number
  checkpointKeep: number
  /** 是否保存优化器状态（默认 true；关闭后仅权重续训）。 */
  checkpointSaveOptimizer: boolean
  /** 从检查点续跑（latest/s3 uri）。 */
  resumeFrom: string
  /** 覆盖运行时镜像（空=按节点+配方自动解析）。 */
  imageOverride: string
  outputName: string
  outputPath: string
}

/** 步骤定义。 */
export interface WizardStep {
  key: string
  label: string
}

export const WIZARD_STEPS: WizardStep[] = [
  { key: 'basic', label: '基本信息' },
  { key: 'model', label: '模型选择' },
  { key: 'data', label: '数据准备' },
  { key: 'pipeline', label: '训练编排' },
  { key: 'resource', label: '资源调度' },
  { key: 'image', label: '容器镜像' },
  { key: 'output', label: '作业输出' }
]

function defaults(): WizardForm {
  return {
    name: '',
    description: '',
    tags: [],
    baseModelId: '',
    baseModelVariant: '',
    datasetId: '',
    validationDatasetId: '',
    testDatasetId: '',
    trainSubsetId: '',
    validationSubsetId: '',
    testSubsetId: '',
    trainSplit: '',
    validationSplit: '',
    testSplit: '',
    method: 'lora' as TrainingMethod,
    trainerId: '',
    hyperparams: {},
    backend: 'auto',
    platform: 'auto',
    precision: 'auto',
    gpuCount: 1,
    nodeCount: 1,
    gpuType: '',
    resourcePool: '',
    priority: 5,
    autoRetry: true,
    maxRetries: 10,
    heartbeatSeconds: null,
    nodeId: '',
    samplingEnabled: false,
    samplingMode: 'ratio' as const,
    samplingRatio: 0.1,
    samplingCount: 1000,
    samplingStrategy: 'random' as const,
    samplingSeed: 42,
    valSamplingEnabled: false,
    valSamplingMode: 'ratio' as const,
    valSamplingRatio: 0.1,
    valSamplingCount: 1000,
    testSamplingEnabled: false,
    testSamplingMode: 'ratio' as const,
    testSamplingRatio: 0.1,
    testSamplingCount: 1000,
    trainMaterialize: false,
    valMaterialize: false,
    testMaterialize: false,
    checkpointEnabled: true,
    checkpointSteps: 100,
    checkpointEpochs: 0,
    checkpointKeep: 3,
    checkpointSaveOptimizer: true,
    resumeFrom: '',
    imageOverride: '',
    outputName: '',
    outputPath: ''
  }
}

export const useTrainingWizardStore = defineStore('trainingWizard', () => {
  const step = ref(0)
  const form = ref<WizardForm>(defaults())
  const baseModels = ref<BaseModel[]>([])
  const datasets = ref<Dataset[]>([])
  const recipes = ref<TrainerRecipe[]>([])
  const nodes = ref<Node[]>([])
  const variants = ref<ModelAssetVariant[]>([])
  const optionsLoading = ref(false)
  const variantsLoading = ref(false)
  const submitting = ref(false)
  /** 运行时镜像解析（按配方/方法/节点）。 */
  const resolvedImage = ref<string>('')
  const resolvedVendor = ref<string>('')
  /** 自动模式下的候选节点展示名（首个在线节点）。 */
  const resolvedNodeHint = ref<string>('')
  const resolvingImage = ref(false)
  /** 节点适配评估（所选模型/序列/batch）。 */
  const nodeFit = ref<NodeFit | null>(null)
  const fitLoading = ref(false)

  /** 编辑模式：目标任务 ID 与原任务/原始提交体（用于 diff）。 */
  const editJobId = ref<string>('')
  /** 只读查看模式：目标任务 ID。 */
  const viewJobId = ref<string>('')
  /** 克隆模式（创建语义，但不由草稿接管）。 */
  const cloneMode = ref(false)
  const original = ref<TrainingJob | null>(null)
  const originalBody = ref<CreateTrainingJobBody | null>(null)
  const editMode = computed(() => !!editJobId.value)
  const viewMode = computed(() => !!viewJobId.value)
  const editStatus = computed(() => original.value?.status ?? '')
  /** 未派发（PENDING/QUEUED）。 */
  const editPreStart = computed(() => editStatus.value === 'pending' || editStatus.value === 'queued')
  /** 字段级可编辑（创建时全部可编辑；编辑时按状态矩阵；只读态全禁）。 */
  const canEditDataModel = computed(() => !viewMode.value && (!editMode.value || editPreStart.value))
  const canEditOutput = computed(() => !viewMode.value && (!editMode.value || editPreStart.value))
  const canEditScheduling = computed(() => !viewMode.value && (!editMode.value || editPreStart.value
    || editStatus.value === 'paused' || editStatus.value === 'failed'))
  /** 轻量字段可编辑（名称/描述/标签/优先级）。 */
  const canEditLight = computed(() => !viewMode.value)
  /** 服务端草稿恢复标记（仅“新建”模式使用）。 */
  const restoredFromDraft = ref(false)

  const selectedModel = computed<BaseModel | undefined>(() => baseModels.value.find((m) => String(m.id) === form.value.baseModelId))
  const selectedDataset = computed<Dataset | undefined>(() => datasets.value.find((d) => String(d.id) === form.value.datasetId))
  const selectedNode = computed<Node | undefined>(() => nodes.value.find((n) => n.nodeId === form.value.nodeId))
  const selectedRecipe = computed<TrainerRecipe | undefined>(() => {
    if (form.value.trainerId) return recipes.value.find((r) => r.id === form.value.trainerId)
    return recipes.value.find((r) => r.methods.includes(form.value.method))
  })
  const hyperparamsSchema = computed<Record<string, HyperparamSpec>>(() => selectedRecipe.value?.hyperparams ?? {})
  /** 精度选项：配方声明优先（含 fp8/int8/int4），回退通用集。 */
  const precisionOptions = computed<string[]>(() => {
    const raw = selectedRecipe.value?.precision
    const fromRecipe = Array.isArray(raw) ? raw.filter(Boolean) : []
    const base = fromRecipe.length ? fromRecipe : ['bf16', 'fp16', 'fp32']
    return ['auto', ...Array.from(new Set(base))]
  })

  /** 超参是否适用（visibleWhen.field=method 时按方法过滤）。 */
  function hyperparamApplicable(spec: HyperparamSpec): boolean {
    const vw = spec.visibleWhen
    if (!vw || vw.field !== 'method') return true
    if ('equals' in vw) return String(vw.equals) === form.value.method
    if (Array.isArray(vw.in)) return vw.in.map(String).includes(String(form.value.method))
    return true
  }

  /** 应用配方/方法默认值（不覆盖已填值；剔除不适用项）。 */
  function applyHyperparamDefaults(): void {
    const next: Record<string, unknown> = {}
    for (const [key, spec] of Object.entries(hyperparamsSchema.value)) {
      if (!hyperparamApplicable(spec)) continue
      const cur = form.value.hyperparams[key]
      if (cur !== undefined && cur !== null && cur !== '') next[key] = cur
      else if (spec.default !== undefined) next[key] = spec.default
    }
    form.value.hyperparams = next
  }

  /** 模型筛选条件（后端过滤）。 */
  const modelFilters = ref<{ keyword: string; modality: string; taskType: string; parameterScale: string; weightFormat: string; minVariantSize: number | null; maxVariantSize: number | null }>(
    { keyword: '', modality: '', taskType: '', parameterScale: '', weightFormat: '', minVariantSize: null, maxVariantSize: null })
  const modelLoading = ref(false)
  /** 运行时镜像候选（交付物⑧ R1）。 */
  const runtimeImages = ref<RuntimeImagesView | null>(null)
  const runtimeImageSel = ref('')
  const runtimeImageResolved = ref('')
  /** 本次构建目标镜像名（成功后自动选中）。 */
  const builtImage = ref('')
  /** 构建进度（交付物⑧ R2 可视化）。 */
  const buildDetail = ref<RuntimeBuildDetail | null>(null)
  const buildLogs = ref<string[]>([])
  let buildTimer: ReturnType<typeof setInterval> | null = null
  let buildCursor = 0

  /** 按筛选条件加载基模（后端过滤）。 */
  async function loadBaseModels(): Promise<void> {
    modelLoading.value = true
    try {
      const f = modelFilters.value
      const bm = await listBaseModels({
        page: 1,
        size: 200,
        keyword: f.keyword.trim() || undefined,
        modality: f.modality || undefined,
        taskType: f.taskType && !f.taskType.startsWith('cat:') ? f.taskType : undefined,
        taskCategory: f.taskType && f.taskType.startsWith('cat:') ? f.taskType.slice(4) : undefined,
        parameterScale: f.parameterScale || undefined,
        weightFormat: f.weightFormat || undefined,
        minVariantSize: f.minVariantSize ?? undefined,
        maxVariantSize: f.maxVariantSize ?? undefined
      }).catch(() => ({ items: [] as BaseModel[] }))
      baseModels.value = bm.items
    } finally {
      modelLoading.value = false
    }
  }

  /** 重置模型筛选并重载。 */
  function resetModelFilters(): void {
    modelFilters.value = { keyword: '', modality: '', taskType: '', parameterScale: '', weightFormat: '', minVariantSize: null, maxVariantSize: null }
    void loadBaseModels()
  }

  /** 加载运行时镜像候选（按当前计算平台解析默认）。 */
  async function loadRuntimeImages(): Promise<void> {
    const r = await getRuntimeImages(form.value.platform || 'auto').catch(() => null)
    runtimeImages.value = r
    runtimeImageResolved.value = r?.resolved?.image || ''
  }

  /** 触发运行时镜像构建并开始轮询进度，返回 buildId。 */
  async function startRuntimeImageBuild(content: string): Promise<string> {
    const vendor = ({ cuda: 'nvidia', rocm: 'amd', cann: 'huawei', xpu: 'intel', cpu: 'cpu' } as Record<string, string>)[form.value.platform] || ''
    const res = await buildRuntimeImage({ vendor, content, repository: runtimeImages.value?.repository })
    builtImage.value = res.image || ''
    buildDetail.value = { id: res.buildId, status: 'pending', progress: 0 }
    buildLogs.value = []
    buildCursor = 0
    stopBuildPolling()
    buildTimer = setInterval(() => { void pollBuild() }, 3000)
    void pollBuild()
    return res.buildId
  }

  /** 轮询构建详情与增量事件；终态停止并刷新候选。 */
  async function pollBuild(): Promise<void> {
    const id = buildDetail.value?.id
    if (!id) return
    try {
      const d = await getRuntimeBuild(String(id))
      buildDetail.value = d
      const events = await getRuntimeBuildEvents(String(id), buildCursor, 50)
      for (const e of events) {
        const ev = e as { id?: number; type?: string; payload?: unknown }
        if (typeof ev.id === 'number') buildCursor = Math.max(buildCursor, ev.id)
        const msg = typeof ev.payload === 'string' ? ev.payload
          : ev.payload ? JSON.stringify(ev.payload) : ''
        if (msg) buildLogs.value.push(`[${ev.type || 'event'}] ${msg}`)
      }
      if (['succeeded', 'failed', 'cancelled', 'abandoned'].includes(d.status)) {
        stopBuildPolling()
        if (d.status === 'succeeded') {
          void loadRuntimeImages()
          if (builtImage.value) runtimeImageSel.value = builtImage.value
        }
      }
    } catch {
      stopBuildPolling()
    }
  }

  /** 停止轮询。 */
  function stopBuildPolling(): void {
    if (buildTimer) { clearInterval(buildTimer); buildTimer = null }
  }

  /** 数据集筛选条件（后端过滤）。 */
  const datasetFilters = ref<{ keyword: string; modality: string; taskType: string; format: string; source: string; minSizeBytes: number | null; maxSizeBytes: number | null; minRowCount: number | null; maxRowCount: number | null }>(
    { keyword: '', modality: '', taskType: '', format: '', source: '', minSizeBytes: null, maxSizeBytes: null, minRowCount: null, maxRowCount: null })
  const datasetLoading = ref(false)
  /** 物化训练版本任务状态。 */
  const materializing = ref(false)
  const materializeHint = ref('')
  const trainingVersionSummary = ref<TrainingVersionSummary | null>(null)
  const trainingVersionSummaryLoading = ref(false)
  /** 子集：主数据集 / 验证集 / 测试集。 */
  const subsets = ref<DatasetSubset[]>([])
  const valSubsets = ref<DatasetSubset[]>([])
  const testSubsets = ref<DatasetSubset[]>([])

  /** 按筛选条件加载数据集（后端过滤）。 */
  async function loadDatasets(): Promise<void> {
    datasetLoading.value = true
    try {
      const f = datasetFilters.value
      const ds = await listDatasets({
        page: 1,
        size: 200,
        keyword: f.keyword.trim() || undefined,
        dataType: f.modality || undefined,
        taskType: f.taskType || undefined,
        format: f.format || undefined,
        source: f.source || undefined,
        minSizeBytes: f.minSizeBytes ?? undefined,
        maxSizeBytes: f.maxSizeBytes ?? undefined,
        minRowCount: f.minRowCount ?? undefined,
        maxRowCount: f.maxRowCount ?? undefined
      }).catch(() => ({ items: [] as Dataset[] }))
      datasets.value = ds.items
    } finally {
      datasetLoading.value = false
    }
  }

  /** 重置数据集筛选并重载。 */
  function resetDatasetFilters(): void {
    datasetFilters.value = { keyword: '', modality: '', taskType: '', format: '', source: '', minSizeBytes: null, maxSizeBytes: null, minRowCount: null, maxRowCount: null }
    void loadDatasets()
  }

  /** 物化训练版本（默认 80/10/10），完成后自动选中并填入 split。 */
  async function materializeTrainingVersion(
    subsets?: Record<string, string>
  ): Promise<void> {
    if (!form.value.datasetId || materializing.value) return
    materializing.value = true
    materializeHint.value = tt('trainingWizard.materializeSubmitted', '已提交物化任务，等待 dataset-transformer…')
    try {
      if (subsets && Object.keys(subsets).length) {
        await apiMaterializeTrainingVersionFromSubsets(form.value.datasetId, subsets)
      } else {
        await apiMaterializeTrainingVersion(form.value.datasetId)
      }
      for (let i = 0; i < 60; i++) {
        await new Promise((r) => setTimeout(r, 2000))
        const task = await getLatestDatasetTransformTask(form.value.datasetId).catch(() => null)
        if (!task) continue
        if (task.status === 'failed') {
          materializeHint.value = task.errorMessage || tt('trainingWizard.materializeFailed', '物化失败')
          return
        }
        if (task.derivedDatasetId && (task.status === 'succeeded' || task.status === 'completed')) {
          const ds = await getDataset(task.derivedDatasetId)
          if (!datasets.value.some((d) => d.id === ds.id)) datasets.value.unshift(ds)
          form.value.datasetId = String(ds.id)
          form.value.trainSplit = 'train'
          form.value.validationSplit = 'val'
          form.value.testSplit = 'test'
          form.value.trainSubsetId = ''
          form.value.validationDatasetId = ''
          form.value.testDatasetId = ''
          form.value.validationSubsetId = ''
          form.value.testSubsetId = ''
          materializeHint.value = tt('trainingWizard.materializeVersionDone', '已物化训练版本：{name}', { name: ds.name })
          return
        }
      }
      materializeHint.value = tt('trainingWizard.materializeRunning', '物化任务仍在运行，可稍后刷新数据集列表')
    } catch {
      materializeHint.value = tt('trainingWizard.materializeSubmitFailed', '物化任务提交失败')
    } finally {
      materializing.value = false
    }
  }

  /** 按当前数据集的 train/val/test 子集配方物化。 */
  async function materializeTrainingVersionFromSubsets(): Promise<void> {
    const recipe: Record<string, string> = {}
    if (form.value.trainSubsetId) {
      recipe.train = form.value.trainSubsetId
    } else {
      const train = subsets.value.find((s) => s.kind === 'train')
      if (train) recipe.train = train.id
    }
    for (const kind of ['val', 'test']) {
      if (!recipe[kind]) {
        const subset = subsets.value.find((s) => s.kind === kind)
        if (subset) recipe[kind] = subset.id
      }
    }
    if (!recipe.train) {
      materializeHint.value = tt('trainingWizard.materializeNeedSubset', '请先选择或创建训练子集配方')
      return
    }
    await materializeTrainingVersion(recipe)
  }

  /** 加载训练版本摘要（integrity/split rowCount/配方）。 */
  async function loadTrainingVersionSummary(): Promise<void> {
    const id = form.value.datasetId
    if (!id || selectedDataset.value?.purpose !== 'training') {
      trainingVersionSummary.value = null
      return
    }
    trainingVersionSummaryLoading.value = true
    try {
      trainingVersionSummary.value = await getTrainingVersionSummary(id)
    } catch {
      trainingVersionSummary.value = null
    } finally {
      trainingVersionSummaryLoading.value = false
    }
  }

  /** 加载主数据集子集。 */
  async function loadSubsets(): Promise<void> {
    subsets.value = form.value.datasetId
      ? await listDatasetSubsets(form.value.datasetId).catch(() => []) : []
  }

  /** 加载验证集子集。 */
  async function loadValSubsets(): Promise<void> {
    valSubsets.value = form.value.validationDatasetId
      ? await listDatasetSubsets(form.value.validationDatasetId).catch(() => []) : []
  }

  /** 加载测试集子集。 */
  async function loadTestSubsets(): Promise<void> {
    testSubsets.value = form.value.testDatasetId
      ? await listDatasetSubsets(form.value.testDatasetId).catch(() => []) : []
  }

  async function loadOptions(): Promise<void> {
    optionsLoading.value = true
    try {
      const tr = await getTrainerRecipes().catch(() => [] as TrainerRecipe[])
      recipes.value = tr
      await Promise.all([loadBaseModels(), loadDatasets()])
      nodes.value = await listNodes({ status: 'online' }).catch(() => [])
      applyHyperparamDefaults()
      void resolveImage()
    } finally {
      optionsLoading.value = false
    }
  }

  async function loadVariants(): Promise<void> {
    if (!form.value.baseModelId) { variants.value = []; return }
    variantsLoading.value = true
    try {
      variants.value = await listModelVariants(form.value.baseModelId).catch(() => [])
    } finally {
      variantsLoading.value = false
    }
  }

  function setMethod(method: TrainingMethod): void {
    form.value.method = method
    applyHyperparamDefaults()
    normalizePrecision()
  }

  function setTrainer(trainerId: string): void {
    form.value.trainerId = trainerId
    applyHyperparamDefaults()
    normalizePrecision()
  }

  /** 精度不在配方可选集合时回落 auto。 */
  function normalizePrecision(): void {
    if (!precisionOptions.value.includes(form.value.precision)) {
      form.value.precision = 'auto'
    }
  }

  /** 组装提交体（仅包含非空/非默认字段）。 */
  function buildBody(): CreateTrainingJobBody {
    const f = form.value
    const hyperparams: Record<string, unknown> = { ...f.hyperparams, backend: f.backend }
    if (f.precision && f.precision !== 'auto') hyperparams.precision = f.precision
    const splitSampling = (mode: string, ratio: number, count: number, strategy: string, seed: number) => ({
      enabled: true, mode, ratio: mode === 'ratio' ? ratio : 1, count: mode === 'count' ? count : 0, strategy, seed
    })
    const sampling: Record<string, unknown> = {}
    if (f.samplingEnabled) sampling.train = { ...splitSampling(f.samplingMode, f.samplingRatio, f.samplingCount, f.samplingStrategy, f.samplingSeed), materialize: f.trainMaterialize }
    if (f.valSamplingEnabled) sampling.validation = { ...splitSampling(f.valSamplingMode, f.valSamplingRatio, f.valSamplingCount, 'random', 42), materialize: f.valMaterialize }
    if (f.testSamplingEnabled) sampling.test = { ...splitSampling(f.testSamplingMode, f.testSamplingRatio, f.testSamplingCount, 'random', 42), materialize: f.testMaterialize }
    if (Object.keys(sampling).length) hyperparams.sampling = sampling
    if (f.checkpointEnabled) {
      hyperparams.checkpoint = {
        everySteps: f.checkpointSteps,
        everyEpochs: f.checkpointEpochs,
        keep: f.checkpointKeep,
        saveOptimizer: f.checkpointSaveOptimizer
      }
    }
    hyperparams.backend = f.platform === 'cpu' ? 'cpu' : f.platform === 'auto' ? 'auto' : 'gpu'
    const vendor = f.gpuType
      || (f.platform === 'cuda' ? 'nvidia' : f.platform === 'rocm' ? 'amd' : f.platform === 'cann' ? 'huawei' : '')
    const body: CreateTrainingJobBody = {
      name: f.name.trim(),
      baseModelId: f.baseModelId,
      datasetId: f.datasetId,
      method: f.method,
      hyperparams,
      gpuCount: f.gpuCount ?? undefined,
      nodeCount: f.nodeCount || undefined,
      priority: f.priority ?? undefined,
      gpuType: vendor || undefined,
      resourcePool: f.resourcePool || undefined,
      trainerId: f.trainerId || undefined,
      autoRetry: f.autoRetry,
      maxRetries: f.maxRetries ?? undefined,
      heartbeatSeconds: f.heartbeatSeconds ?? undefined,
      nodeId: f.nodeId || undefined,
      resumeFrom: f.resumeFrom || undefined,
      imageOverride: f.imageOverride || runtimeImageSel.value || undefined,
      description: f.description || undefined,
      tags: f.tags.length ? f.tags : undefined,
      baseModelVariant: f.baseModelVariant || undefined,
      validationDatasetId: f.validationDatasetId || undefined,
      testDatasetId: f.testDatasetId || undefined,
      trainSubsetId: f.trainSubsetId || undefined,
      validationSubsetId: f.validationSubsetId || undefined,
      testSubsetId: f.testSubsetId || undefined,
      trainSplit: f.trainSplit || undefined,
      validationSplit: f.validationSplit || undefined,
      testSplit: f.testSplit || undefined,
      outputName: f.outputName || undefined,
      outputPath: f.outputPath || undefined
    }
    return body
  }

  /** 解析任务 configJson 中的超参。 */
  function parseHyperparams(cfg?: string): Record<string, unknown> {
    if (!cfg) return {}
    try {
      const v = JSON.parse(cfg)
      return v && typeof v === 'object' ? (v as Record<string, unknown>) : {}
    } catch {
      return {}
    }
  }

  /** 由任务预填表单（编辑/克隆）。 */
  function prefillFromJob(job: TrainingJob): void {
    const f = defaults()
    const hp = parseHyperparams(job.configJson)
    f.name = job.name
    f.description = job.description || ''
    f.tags = job.tags || []
    f.baseModelId = String(job.baseModelId ?? '')
    f.baseModelVariant = job.baseModelVariant || ''
    f.datasetId = String(job.datasetId ?? '')
    f.validationDatasetId = job.validationDatasetId ? String(job.validationDatasetId) : ''
    f.testDatasetId = job.testDatasetId ? String(job.testDatasetId) : ''
    f.trainSubsetId = job.trainSubsetId ? String(job.trainSubsetId) : ''
    f.validationSubsetId = job.validationSubsetId ? String(job.validationSubsetId) : ''
    f.testSubsetId = job.testSubsetId ? String(job.testSubsetId) : ''
    f.trainSplit = job.trainSplit || ''
    f.validationSplit = job.validationSplit || ''
    f.testSplit = job.testSplit || ''
    f.method = job.method
    f.trainerId = job.trainerId || ''
    f.gpuCount = job.gpuCount ?? 1
    f.nodeCount = job.nodeCount ?? 1
    f.gpuType = job.gpuType || ''
    f.resourcePool = job.resourcePool || ''
    f.priority = job.priority ?? null
    f.autoRetry = job.autoRetry ?? true
    f.maxRetries = job.maxRetries ?? null
    f.heartbeatSeconds = job.heartbeatSeconds ?? null
    f.nodeId = job.targetNodeId || ''
    f.resumeFrom = job.checkpointPath || ''
    f.imageOverride = job.imageOverride || ''
    f.outputName = job.outputName || ''
    f.outputPath = job.outputPath || ''
    const rest: Record<string, unknown> = { ...hp }
    f.backend = typeof rest.backend === 'string' ? rest.backend : 'auto'
    const vendor = job.gpuType || ''
    f.platform = f.backend === 'cpu' ? 'cpu'
      : vendor === 'nvidia' ? 'cuda' : vendor === 'amd' ? 'rocm' : vendor === 'huawei' ? 'cann' : 'auto'
    f.precision = typeof rest.precision === 'string' ? rest.precision : 'auto'
    delete rest.backend
    delete rest.precision
    const sampling = rest.sampling as Record<string, unknown> | undefined
    if (sampling && typeof sampling === 'object') {
      const pick = (s: Record<string, unknown> | undefined) => ({
        enabled: s?.enabled !== false,
        mode: s?.mode === 'count' ? 'count' as const : 'ratio' as const,
        ratio: Number(s?.ratio) || 0.1,
        count: Number(s?.count) || 1000,
        strategy: s?.strategy === 'stratified' ? 'stratified' as const : 'random' as const,
        seed: Number(s?.seed) || 42
      })
      // 兼容：嵌套 {train,validation,test} 或旧扁平（视为 train）
      const nested = 'train' in sampling || 'validation' in sampling || 'test' in sampling
      const train = { ...pick(nested ? (sampling.train as Record<string, unknown>) : sampling), materialize: (nested ? (sampling.train as Record<string, unknown>) : sampling)?.materialize === true }
      f.trainMaterialize = train.materialize
      f.samplingEnabled = train.enabled
      f.samplingMode = train.mode
      f.samplingRatio = train.ratio
      f.samplingCount = train.count
      f.samplingStrategy = train.strategy
      f.samplingSeed = train.seed
      if (nested) {
        const val = pick(sampling.validation as Record<string, unknown> | undefined)
        f.valSamplingEnabled = val.enabled
        f.valSamplingMode = val.mode
        f.valSamplingRatio = val.ratio
        f.valSamplingCount = val.count
        f.valMaterialize = (sampling.validation as Record<string, unknown> | undefined)?.materialize === true
        const test = pick(sampling.test as Record<string, unknown> | undefined)
        f.testSamplingEnabled = test.enabled
        f.testSamplingMode = test.mode
        f.testSamplingRatio = test.ratio
        f.testSamplingCount = test.count
        f.testMaterialize = (sampling.test as Record<string, unknown> | undefined)?.materialize === true
      }
      delete rest.sampling
    }
    const ckpt = rest.checkpoint as Record<string, unknown> | undefined
    if (ckpt && typeof ckpt === 'object') {
      f.checkpointEnabled = true
      f.checkpointSteps = Number(ckpt.everySteps) || 0
      f.checkpointEpochs = Number(ckpt.everyEpochs) || 0
      f.checkpointKeep = Number(ckpt.keep) || 3
      f.checkpointSaveOptimizer = ckpt.saveOptimizer !== false
      delete rest.checkpoint
    }
    f.hyperparams = rest
    form.value = f
  }

  /** 进入编辑模式（在加载选项前调用，避免选项加载写入草稿）。 */
  function beginEdit(id: string): void {
    editJobId.value = id
    viewJobId.value = ''
    cloneMode.value = false
    step.value = 0
  }

  /** 进入只读查看模式（在加载选项前调用）。 */
  function beginView(id: string): void {
    viewJobId.value = id
    editJobId.value = ''
    cloneMode.value = false
    step.value = 0
  }

  /** 进入克隆模式（在加载选项前调用）。 */
  function beginClone(): void {
    cloneMode.value = true
    editJobId.value = ''
    viewJobId.value = ''
    step.value = 0
  }

  /** 载入任务进入编辑模式（预填 + 记录原始提交体用于 diff）。 */
  async function loadJob(id: string): Promise<void> {
    const job = await getTrainingJob(id)
    editJobId.value = id
    viewJobId.value = ''
    cloneMode.value = false
    original.value = job
    prefillFromJob(job)
    originalBody.value = buildBody()
    await loadVariants()
    void resolveImage()
  }

  /** 载入任务进入只读查看模式（预填，不提交）。 */
  async function loadView(id: string): Promise<void> {
    const job = await getTrainingJob(id)
    viewJobId.value = id
    editJobId.value = ''
    cloneMode.value = false
    original.value = job
    originalBody.value = null
    prefillFromJob(job)
    await loadVariants()
    void resolveImage()
  }

  /** 以既有任务为基础克隆（创建模式，预填并改建议名）。 */
  async function loadClone(id: string): Promise<void> {
    const job = await getTrainingJob(id)
    editJobId.value = ''
    viewJobId.value = ''
    cloneMode.value = true
    original.value = null
    originalBody.value = null
    prefillFromJob(job)
    form.value.name = `${job.name}-copy`
    await loadVariants()
    void resolveImage()
  }

  /** 恢复草稿；返回是否存在草稿。 */
  async function restoreDraft(): Promise<boolean> {
    const d = await getTrainingDraft().catch(() => ({ payload: null as Record<string, unknown> | null }))
    if (!d.payload) {
      restoredFromDraft.value = false
      return false
    }
    form.value = { ...defaults(), ...(d.payload as Partial<WizardForm>) }
    restoredFromDraft.value = true
    return true
  }

  /** 显式保存草稿到服务端（跨端同步）。 */
  async function saveDraft(): Promise<void> {
    await saveTrainingDraft(form.value as unknown as Record<string, unknown>)
  }

  /** 放弃草稿并重置为空白新建。 */
  function discardDraft(): void {
    void deleteTrainingDraft().catch(() => {})
    restoredFromDraft.value = false
    form.value = defaults()
    variants.value = []
    step.value = 0
  }

  /** 编辑态 diff：仅提交发生变化/新增的字段（未改字段不覆盖）。 */
  function diffBody(): Partial<CreateTrainingJobBody> {
    const full = buildBody() as unknown as Record<string, unknown>
    const orig = (originalBody.value ?? {}) as unknown as Record<string, unknown>
    const out: Record<string, unknown> = {}
    for (const key of Object.keys(full)) {
      if (JSON.stringify(full[key] ?? null) !== JSON.stringify(orig[key] ?? null)) {
        out[key] = full[key]
      }
    }
    return out as Partial<CreateTrainingJobBody>
  }

  async function submit(): Promise<string> {
    submitting.value = true
    try {
      if (editMode.value) {
        const diff = diffBody()
        const job = Object.keys(diff).length
          ? await updateTrainingJob(editJobId.value, diff)
          : (original.value as TrainingJob)
        return String(job.id)
      }
      const job = await createTrainingJob(buildBody())
      void deleteTrainingDraft().catch(() => {})
      return String(job.id)
    } finally {
      submitting.value = false
    }
  }

  function reset(): void {
    form.value = defaults()
    variants.value = []
    step.value = 0
    editJobId.value = ''
    viewJobId.value = ''
    cloneMode.value = false
    original.value = null
    originalBody.value = null
    restoredFromDraft.value = false
  }

  /** 任务名建议：{模型短名}-{method}-{yyyyMMdd}。 */
  function suggestName(): string {
    const model = selectedModel.value?.name?.split('/').pop() || 'model'
    return `${model}-${form.value.method}-${new Date().toISOString().slice(0, 10).replace(/-/g, '')}`
  }

  /** 解析运行时镜像（按配方/方法/节点）；自动模式按首个在线候选节点预估。 */
  async function resolveImage(): Promise<void> {
    const explicit = form.value.nodeId
    const candidate = explicit || nodes.value[0]?.nodeId || ''
    const candidateNode = nodes.value.find((n) => n.nodeId === candidate)
    resolvedNodeHint.value = !explicit && candidateNode
      ? (candidateNode.hostname || candidateNode.nodeId) : ''
    resolvingImage.value = true
    try {
      const r = await resolveTrainingImage({
        trainerId: form.value.trainerId || undefined,
        method: form.value.method,
        nodeId: candidate || undefined
      })
      resolvedImage.value = r.image || ''
      resolvedVendor.value = r.vendor || ''
    } catch {
      resolvedImage.value = ''
      resolvedVendor.value = ''
    } finally {
      resolvingImage.value = false
    }
  }

  /** 评估所选模型在目标节点的适配性。 */
  async function loadNodeFit(): Promise<void> {
    const nodeId = form.value.nodeId
    const modelId = form.value.baseModelId
    if (!nodeId || !modelId) {
      nodeFit.value = null
      return
    }
    fitLoading.value = true
    try {
      nodeFit.value = await getNodeFit(nodeId, {
        modelId: String(modelId),
        contextLength: Number(form.value.hyperparams.max_seq_len) || undefined,
        batch: Number(form.value.hyperparams.per_device_batch_size) || undefined
      })
    } catch {
      nodeFit.value = null
    } finally {
      fitLoading.value = false
    }
  }

  // 配方/方法/节点变化 → 重解析镜像；节点/模型/序列/batch 变化 → 重评估适配
  watch(() => [form.value.trainerId, form.value.method, form.value.nodeId], () => { void resolveImage() })
  watch(() => form.value.datasetId, () => { void loadTrainingVersionSummary() })
  watch(precisionOptions, () => normalizePrecision())
  watch(() => form.value.platform, () => { void loadRuntimeImages() })
  watch(
    () => [form.value.nodeId, form.value.baseModelId, form.value.hyperparams.max_seq_len,
      form.value.hyperparams.per_device_batch_size],
    () => { void loadNodeFit() }
  )

  return {
    step, form, baseModels, datasets, recipes, nodes, variants,
    optionsLoading, variantsLoading, submitting,
    selectedModel, selectedDataset, selectedNode, selectedRecipe, hyperparamsSchema, precisionOptions,
    resolvedImage, resolvedVendor, resolvedNodeHint, resolvingImage, nodeFit, fitLoading,
    editJobId, original, editMode, editStatus, canEditDataModel, canEditOutput, canEditScheduling, canEditLight,
    viewJobId, viewMode, cloneMode, restoredFromDraft,
    hyperparamApplicable, applyHyperparamDefaults,
    loadOptions, loadBaseModels, loadVariants, setMethod, setTrainer, buildBody, diffBody, submit, suggestName, reset,
    modelFilters, modelLoading, resetModelFilters,
    runtimeImages, runtimeImageSel, runtimeImageResolved, builtImage, loadRuntimeImages, startRuntimeImageBuild, stopBuildPolling, buildDetail, buildLogs,
    datasetFilters, datasetLoading, loadDatasets, resetDatasetFilters,
    materializing, materializeHint, materializeTrainingVersion, materializeTrainingVersionFromSubsets,
    trainingVersionSummary, trainingVersionSummaryLoading, loadTrainingVersionSummary,
    subsets, valSubsets, testSubsets, loadSubsets, loadValSubsets, loadTestSubsets,
    loadJob, loadView, loadClone, beginEdit, beginView, beginClone,
    resolveImage, loadNodeFit,
    restoreDraft, discardDraft, saveDraft,
  }
})
