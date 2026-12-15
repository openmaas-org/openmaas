<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * ArtifactDetailView 制品详情 —— 对照制品模块 第 3 步
 *
 * 信息卡 + 评测摘要（解析 evalSummaryJson）+ 晋级 + 血缘关系（父制品/来源任务）。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import {
  PhArrowLeft, PhArrowUp, PhChartLine, PhFileText, PhFloppyDisk, PhPencilSimple,
  PhScales, PhUploadSimple, PhX
} from '@phosphor-icons/vue'
import { ConfirmDialog, EmptyState, ErrorState, FilePreviewDialog, PageHeader, StatusTag } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { draftModelCard, getArtifact, listArtifactAudits, promoteArtifact, saveModelCard, listArtifactFiles, type Artifact, type ArtifactAudit, type ArtifactStage, type ModelCard } from '@/api/artifacts'
import { artifactFileLoader, artifactFileUrlLoader, artifactArchiveLoader, artifactParquetLoader } from '@/api/filePreview'
import { createFileBundle, fileBundleAvailable, getFileBundle } from '@/api/fileBundles'
import { getBaseModel } from '@/api/baseModels'
import CreateEvalTaskDialog from '@/views/eval/CreateEvalTaskDialog.vue'
import ModelCardField from '@/components/artifacts/ModelCardField.vue'
import ModelCardLicenseControl from '@/components/artifacts/ModelCardLicenseControl.vue'
import PublicModelCardDialog from '@/components/artifacts/PublicModelCardDialog.vue'
import { MODEL_CARD_FIELDS, REQUIRED_MODEL_CARD_FIELDS, isCardFieldComplete, isExampleCardText, isPlaceholderCardText, type ModelCardFieldKey } from '@/views/artifacts/modelCardGuidance'
import { MODEL_CARD_TEMPLATES, defaultTemplateKey, type ModelCardTemplateKey } from '@/views/artifacts/modelCardTemplates'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatBytes, formatDate } = useLocale()
const bundleLoading = ref(false)
const quickEvalVisible = ref(false)
const publicDialogVisible = ref(false)
const isLargeArtifact = computed(() => (artifact.value?.sizeBytes ?? 0) > 500 * 1024 * 1024)
const filesMissing = computed(() => !filesLoading.value && previewFiles.value.length === 0 && (artifact.value?.sizeBytes ?? 0) > 0)

const id = computed(() => String(route.params.id))
const artifact = ref<Artifact | null>(null)
const audits = ref<ArtifactAudit[]>([])
const baseModelName = ref('')
const baseModelLabel = computed(() => baseModelName.value
  || (artifact.value?.baseModelId ? tt('artifactDetail.baseModelUnregistered', '未登记（ID: {id}）', { id: artifact.value.baseModelId }) : '—'))
const baseModelMissing = computed(() => Boolean(artifact.value?.baseModelId) && !baseModelName.value)
const loading = ref(true)
const failed = ref(false)
const confirmVisible = ref(false)
const cardEditing = ref(false)
const cardSaving = ref(false)
const cardError = ref('')
const cardValidationVisible = ref(false)
const cardDirty = ref(false)
let suppressCardDirty = false
const cardMode = ref<'form' | 'json'>('form')
const advancedJson = ref('')
const selectedTemplate = ref<ModelCardTemplateKey>('lora')
const modelCard = ref<ModelCard>(emptyCard())

function emptyCard(): ModelCard {
  return {
    schemaVersion: 1,
    intendedUse: '',
    outOfScope: '',
    trainingData: '',
    limitations: '',
    license: 'Internal-Only',
    ethicalConsiderations: '',
    contact: ''
  }
}

function parseCard(raw?: string): ModelCard {
  if (!raw) return emptyCard()
  try {
    return { ...emptyCard(), ...(JSON.parse(raw) as Partial<ModelCard>), schemaVersion: 1 }
  } catch {
    return emptyCard()
  }
}

/** 评测摘要解析；无/非法返回 null。 */
const evalSummary = computed<Record<string, unknown> | null>(() => {
  const raw = artifact.value?.evalSummaryJson
  if (!raw) return null
  try {
    const parsed = JSON.parse(raw)
    return parsed && typeof parsed === 'object' ? (parsed as Record<string, unknown>) : null
  } catch {
    return null
  }
})
const evalPassed = computed(() => Boolean(evalSummary.value?.gatePassed))
const cardComplete = computed(() => Boolean(artifact.value?.modelCardComplete))
const releaseBlockers = computed(() => artifact.value?.releaseBlockers ?? [])
const promotionBlocked = computed(() => nextStage.value === 'PROD' && !artifact.value?.releaseReady)
const missingEvaluation = computed(() => !evalSummary.value || !evalPassed.value)
const cardMissing = computed(() => !cardComplete.value)

watch([modelCard, advancedJson], () => {
  if (cardEditing.value && !suppressCardDirty) cardDirty.value = true
}, { deep: true })

/** 未保存离开保护。 */
function confirmDiscardCard(): boolean {
  if (!cardEditing.value || !cardDirty.value) return true
  return window.confirm(tt('modelCard.unsavedLeave', 'Model Card 有未保存修改，确定离开？'))
}

onBeforeRouteLeave(() => confirmDiscardCard())

function beforeUnloadHandler(event: BeforeUnloadEvent): void {
  if (!cardEditing.value || !cardDirty.value) return
  event.preventDefault()
  event.returnValue = ''
}

onMounted(() => window.addEventListener('beforeunload', beforeUnloadHandler))
onBeforeUnmount(() => window.removeEventListener('beforeunload', beforeUnloadHandler))
const completedRequired = computed(() =>
  REQUIRED_MODEL_CARD_FIELDS.filter((field) => isCardFieldComplete(modelCard.value[field.key])).length
)
const missingRequiredFields = computed(() =>
  REQUIRED_MODEL_CARD_FIELDS.filter((field) => !isCardFieldComplete(modelCard.value[field.key]))
)
const exampleRequiredFields = computed(() =>
  REQUIRED_MODEL_CARD_FIELDS.filter((field) => isExampleCardText(field.key, modelCard.value[field.key]))
)
const cardPreviewFields = computed(() => MODEL_CARD_FIELDS.map((field) => ({
  key: field.key,
  label: tt(field.labelKey, field.label),
  value: (modelCard.value[field.key] || '').trim() || '—'
})))

/** 单字段校验文案；空串表示通过。 */
function fieldError(key: ModelCardFieldKey): string {
  const field = MODEL_CARD_FIELDS.find((item) => item.key === key)
  if (!field) return ''
  const value = modelCard.value[key]
  if (!value?.trim()) return tt('modelCard.errorRequired', '该字段必填')
  if (key !== 'license' && isPlaceholderCardText(value)) {
    return tt('modelCard.errorPlaceholder', '请填写具体信息，不能使用“无/待补充/测试”等占位内容')
  }
  if (isExampleCardText(key, value)) {
    return tt('modelCard.errorExample', '当前为示例内容，请替换为真实信息')
  }
  if (value.length > 4000) return tt('modelCard.errorTooLong', '不能超过 4000 个字符')
  return ''
}

/** 填入字段示例。 */
function fillExample(key: ModelCardFieldKey): void {
  const field = MODEL_CARD_FIELDS.find((item) => item.key === key)
  if (!field) return
  modelCard.value[key] = tt(`modelCardGuide.${key}.example`, field.example)
  cardError.value = ''
  cardValidationVisible.value = false
}

// 文件预览
const previewVisible = ref(false)
const previewIndex = ref(0)
const artifactFiles = ref<Array<{ name: string; size: number }>>([])
const filesLoading = ref(false)
const previewFiles = computed<Array<{ name: string; size?: number }>>(() =>
  artifactFiles.value.length
    ? artifactFiles.value.map((f) => ({ name: f.name, size: f.size }))
    : (artifact.value?.files ?? []).map((name) => ({ name }))
)
const artifactLoader = computed(() => artifactFileLoader(id.value))
const artifactUrlLoader = computed(() => artifactFileUrlLoader(id.value))
const artifactArchiveLoaderRef = computed(() => artifactArchiveLoader(id.value))
const artifactParquetLoaderRef = computed(() => artifactParquetLoader(id.value))

async function loadFiles(): Promise<void> {
  filesLoading.value = true
  try {
    artifactFiles.value = await listArtifactFiles(id.value)
  } catch {
    artifactFiles.value = []
  } finally {
    filesLoading.value = false
  }
}

/** 大产物异步打包并轮询下载。 */
async function asyncBundle(): Promise<void> {
  if (!artifact.value) return
  bundleLoading.value = true
  try {
    const created = await createFileBundle('artifact', artifact.value.id)
    toast.info(tt('artifactDetail.bundleQueued', '已提交异步打包，完成后自动下载'))
    const deadline = Date.now() + 10 * 60_000
    while (Date.now() < deadline) {
      await new Promise((resolve) => setTimeout(resolve, 3000))
      const job = await getFileBundle(created.id)
      if (job.status === 'failed') {
        throw new Error(job.message || tt('artifactDetail.bundleFailed', '打包失败'))
      }
      if (job.status === 'succeeded' && job.downloadUrl) {
        const a = document.createElement('a')
        a.href = job.downloadUrl
        a.download = `${artifact.value.name}.zip`
        a.rel = 'noopener'
        a.click()
        toast.success(tt('artifactDetail.bundleReady', '打包完成，开始下载'))
        return
      }
    }
    toast.error(tt('artifactDetail.bundleTimeout', '打包超时，请稍后重试'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    bundleLoading.value = false
  }
}

/** 快速评测：在制品详情内直接创建评测任务。 */
function quickEvaluate(): void {
  quickEvalVisible.value = true
}

/** 评测任务创建后跳到详情观察进度。 */
function onQuickEvalSuccess(taskId?: string): void {
  quickEvalVisible.value = false
  void router.push(taskId ? `/eval/${taskId}` : '/eval')
}

/** 从元数据生成确定性草稿，滚动到 Model Card 供人工补全。 */
async function fillModelCard(): Promise<void> {
  try {
    const draft = await draftModelCard(id.value)
    modelCard.value = parseCard(draft.modelCardJson)
    if (!modelCard.value.license) modelCard.value.license = 'Internal-Only'
    cardEditing.value = true
    cardMode.value = 'form'
    selectedTemplate.value = defaultTemplateKey(artifact.value?.artifactType)
    cardValidationVisible.value = false
    cardError.value = draft.missingFields.length
      ? tt('modelCard.draftMissing', '已生成草稿，仍需补全：{fields}', {
        fields: draft.missingFields.join('；')
      }) : ''
    document.getElementById('artifact-model-card')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 下载文件：使用后端 5–15 分钟预签名直链。 */
async function downloadFile(file: { name: string; size?: number }): Promise<void> {
  try {
    const res = await artifactUrlLoader.value(file)
    const a = document.createElement('a')
    a.href = res.url
    a.download = file.name
    a.target = '_blank'
    a.rel = 'noopener'
    a.click()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function openPreview(i: number): void {
  previewIndex.value = i
  previewVisible.value = true
}

/** 评测摘要解析为键值对；空返回 []。 */
const evalEntries = computed<Array<{ key: string; value: string }>>(() => {
  const raw = artifact.value?.evalSummaryJson
  if (!raw) return []
  try {
    const obj = JSON.parse(raw) as Record<string, unknown>
    return Object.entries(obj).map(([k, v]) => ({
      key: tt(`artifactEval.${k}`, k),
      value: typeof v === 'object' ? JSON.stringify(v) : String(v)
    }))
  } catch {
    return []
  }
})

const nextStage = computed<ArtifactStage | null>(() => {
  const s = artifact.value?.stage
  if (s === 'DEV') return 'STAGING'
  if (s === 'STAGING') return 'PROD'
  return null
})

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

async function loadAudits(): Promise<void> {
  try {
    audits.value = await listArtifactAudits(id.value)
  } catch {
    audits.value = []
  }
}

/** 审计动作 → 展示文案。 */
function auditLabel(action: string): string {
  const map: Record<string, string> = {
    PROMOTE: tt('audit.promote', '阶段晋级'),
    MODEL_CARD_UPDATE: tt('audit.modelCard', '更新 Model Card'),
    EVAL_SUMMARY_UPDATE: tt('audit.evalSummary', '回写评测摘要')
  }
  return map[action] ?? action
}

/** 审计阶段/状态变化 → 展示文案。 */
function auditTransition(audit: ArtifactAudit): string {
  if (audit.fromStage && audit.toStage && audit.fromStage !== audit.toStage) {
    return `${audit.fromStage} → ${audit.toStage}`
  }
  if (audit.fromStatus && audit.toStatus && audit.fromStatus !== audit.toStatus) {
    return `${audit.fromStatus} → ${audit.toStatus}`
  }
  return ''
}

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    const a = await getArtifact(id.value)
    artifact.value = a
    suppressCardDirty = true
    modelCard.value = parseCard(a.modelCardJson)
    void nextTick(() => { cardDirty.value = false; suppressCardDirty = false })
    baseModelName.value = a.baseModelId
      ? await getBaseModel(a.baseModelId).then((m) => m.name).catch(() => '')
      : ''
  } catch (e) {
    failed.value = true
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
  await loadAudits()
}

onMounted(() => {
  void load()
  void loadFiles()
})

/** 套用制品类型模板：只填充空白字段，避免覆盖已填写内容。 */
function applyTemplate(): void {
  const template = MODEL_CARD_TEMPLATES.find((item) => item.key === selectedTemplate.value)
  if (!template) return
  let filled = 0
  for (const [key, value] of Object.entries(template.fields) as Array<[ModelCardFieldKey, string]>) {
    if (!modelCard.value[key]?.trim()) {
      modelCard.value[key] = tt(`modelCardTemplate.${template.key}.${key}`, value)
      filled += 1
    }
  }
  cardValidationVisible.value = false
  cardError.value = ''
  if (filled) {
    toast.success(tt('modelCard.templateApplied', '已套用模板并填充 {count} 个空白字段', { count: filled }))
  } else {
    toast.info(tt('modelCard.templateNoEmpty', '没有空白字段可填充，已保留现有内容'))
  }
}

/** 进入高级 JSON 模式。 */
function enterJsonMode(): void {
  advancedJson.value = JSON.stringify({ ...emptyCard(), ...modelCard.value }, null, 2)
  cardMode.value = 'json'
  cardValidationVisible.value = false
  cardError.value = ''
}

/** 解析高级 JSON 到表单模型；失败保留 JSON 模式。 */
function parseAdvancedJson(): boolean {
  try {
    const parsed = JSON.parse(advancedJson.value) as Record<string, unknown>
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      throw new Error('JSON 必须是对象')
    }
    modelCard.value = { ...emptyCard(), ...parsed, schemaVersion: 1 } as ModelCard
    cardError.value = ''
    return true
  } catch (e) {
    cardError.value = tt('modelCard.jsonInvalid', 'JSON 格式错误：{message}', { message: (e as Error).message })
    return false
  }
}

/** 应用 JSON 并回到表单模式。 */
function showFormMode(): void {
  if (parseAdvancedJson()) cardMode.value = 'form'
}

function startCardEdit(): void {
  cardEditing.value = true
  cardMode.value = 'form'
  selectedTemplate.value = defaultTemplateKey(artifact.value?.artifactType)
  cardError.value = ''
  cardValidationVisible.value = false
  if (!modelCard.value.license) {
    suppressCardDirty = true
    modelCard.value.license = 'Internal-Only'
    void nextTick(() => {
      cardDirty.value = false
      suppressCardDirty = false
    })
  } else {
    cardDirty.value = false
  }
}

function cancelCardEdit(): void {
  if (!confirmDiscardCard()) return
  cardEditing.value = false
  cardMode.value = 'form'
  cardError.value = ''
  cardValidationVisible.value = false
  cardDirty.value = false
  modelCard.value = parseCard(artifact.value?.modelCardJson)
}

async function saveCard(): Promise<void> {
  if (cardMode.value === 'json' && !parseAdvancedJson()) return
  cardValidationVisible.value = true
  const errors = REQUIRED_MODEL_CARD_FIELDS
    .map((field) => fieldError(field.key))
    .filter(Boolean)
  if (errors.length) {
    cardError.value = tt('modelCard.validationSummary', '请先修正 {count} 个必填字段', { count: errors.length })
    await nextTick()
    document.querySelector('.field--error')?.scrollIntoView({ behavior: 'smooth', block: 'center' })
    return
  }
  cardSaving.value = true
  cardError.value = ''
  try {
    await saveModelCard(id.value, modelCard.value)
    toast.success(tt('modelCard.saved', 'Model Card 已保存'))
    cardEditing.value = false
    cardDirty.value = false
    cardValidationVisible.value = false
    await load()
  } catch (e) {
    cardError.value = (e as Error).message
  } finally {
    cardSaving.value = false
  }
}

async function doPromote(): Promise<void> {
  const target = nextStage.value
  if (!target) return
  try {
    await promoteArtifact(id.value, target)
    toast.success(tt('artifacts.promoteSuccess', '已晋级至 {stage}', { stage: target }))
    confirmVisible.value = false
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

</script>

<template>
  <div>
    <ErrorState v-if="failed && !loading" @retry="load" />

    <template v-else>
      <PageHeader
        :title="artifact?.name || '...'"
        :breadcrumb="[
          { label: tt('nav.artifacts', '模型制品'), to: '/artifacts' },
          { label: artifact?.name || '' }
        ]"
      >
        <template #actions>
          <button class="btn" type="button" @click="router.push({ path: '/pipeline/new', query: { path: 'DEPLOY_ARTIFACT', artifactId: artifact?.id } })">
            {{ tt('artifactDetail.deployPipeline', '部署为服务') }}
          </button>
          <StatusTag v-if="artifact" :status="artifact.stage" type="stage" />
          <StatusTag v-if="artifact" :status="artifact.status" type="artifact" />
          <button v-if="artifact?.status === 'available' && artifact?.artifactType !== 'adapter' && (artifact?.format || '').toLowerCase() !== 'gguf'" class="btn" type="button"
            @click="router.push({ path: '/compress', query: { sourceArtifactId: artifact.id } })">
            <PhScales :size="15" /> {{ tt('compressQuality.startCompress', '用于压缩') }}
          </button>
          <button class="btn" type="button" @click="publicDialogVisible = true">
            <PhUploadSimple :size="15" /> {{ tt('publicCard.manage', '公开发布') }}
          </button>
          <button
            v-if="nextStage"
            class="btn btn--primary"
            type="button"
            :disabled="promotionBlocked"
            :title="promotionBlocked ? releaseBlockers.join('；') : ''"
            @click="confirmVisible = true"
          >
            <PhArrowUp :size="15" />{{ nextStage === 'STAGING' ? tt('artifacts.promoteToStaging', '晋级 STAGING') : tt('artifacts.promoteToProd', '晋级 PROD') }}
          </button>
          <span v-else class="muted">{{ tt('artifactDetail.alreadyHighest', '已处于最高阶段') }}</span>
          <button class="btn" type="button" @click="router.push('/artifacts')">
            <PhArrowLeft :size="15" />
            {{ tt('artifactDetail.backToList', '返回列表') }}
          </button>
        </template>
      </PageHeader>

      <div v-if="loading" class="panel skeleton" />

      <!-- 信息卡 -->
      <section v-if="artifact" class="panel governance-panel"
        :class="{ 'is-ready': artifact.releaseReady }">
        <div class="governance-panel__head">
          <strong>{{ artifact.releaseReady ? tt('governance.readyTitle', '已满足治理门禁') : tt('governance.pendingTitle', '治理待补') }}</strong>
          <span class="muted">{{ tt('governance.stage', '当前阶段') }} {{ artifact.stage }}</span>
        </div>
        <div class="governance-checks">
          <span :class="['governance-chip', evalPassed ? 'is-ok' : 'is-missing']">
            {{ tt('governance.eval', '评测') }}：{{ evalPassed ? tt('governance.present', '已有') : tt('governance.missing', '缺失/未通过') }}
          </span>
          <span :class="['governance-chip', cardComplete ? 'is-ok' : 'is-missing']">
            {{ tt('governance.card', '模型卡') }}：{{ cardComplete ? tt('releaseGate.complete', '完整') : tt('releaseGate.incomplete', '待补') }}
          </span>
        </div>
        <ul v-if="releaseBlockers.length" class="governance-blockers">
          <li v-for="b in releaseBlockers" :key="b">{{ b }}</li>
        </ul>
        <div class="governance-actions">
          <button v-if="missingEvaluation" class="btn" type="button" @click="quickEvaluate"><PhChartLine :size="14" />{{ tt('governance.quickEval', '快速评测') }}</button>
          <button v-if="cardMissing" class="btn" type="button" @click="fillModelCard"><PhFileText :size="14" />{{ tt('governance.fillCard', '补全模型卡') }}</button>
          <button v-if="nextStage" class="btn btn--primary" type="button" :disabled="promotionBlocked"
            @click="confirmVisible = true">{{ nextStage === 'STAGING' ? tt('artifacts.promoteToStaging', '晋级 STAGING') : tt('artifacts.promoteToProd', '晋级 PROD') }}</button>
        </div>
      </section>

      <section v-if="artifact" class="panel">
        <h3 class="panel__title">{{ tt('artifactDetail.infoCard', '制品信息') }}</h3>
        <dl class="kv">
          <div><dt>{{ tt('artifact.type', '类型') }}</dt><dd>{{ artifact ? tt(`artifactType.${artifact.artifactType}`, artifact.artifactType) : '-' }}</dd></div>
          <div><dt>{{ tt('artifact.sourceType', '来源') }}</dt><dd>{{ artifact?.sourceType ? tt(`artifactSource.${artifact.sourceType}`, artifact.sourceType) : '—' }}</dd></div>
          <div><dt>{{ tt('training.baseModel', '基座模型') }}</dt><dd :class="{ 'text-warning': baseModelMissing }">{{ baseModelLabel }}</dd></div>
          <div><dt>{{ tt('artifactDetail.registeredSize', '登记大小') }}</dt><dd>{{ formatBytes(artifact?.sizeBytes) }}</dd></div>
          <div><dt>{{ tt('artifactDetail.format', '格式') }}</dt><dd>{{ artifact?.format || '—' }}</dd></div>
          <div v-if="artifact?.mode"><dt>{{ tt('artifactDetail.mode', '运行模式') }}</dt><dd>{{ modeLabel(artifact.mode) }}</dd></div>
          <div v-if="artifact?.precision"><dt>{{ tt('artifactDetail.precision', '精度') }}</dt><dd>{{ artifact.precision }}</dd></div>
          <div><dt>{{ tt('training.createdAt', '创建时间') }}</dt><dd>{{ formatDate(artifact?.createdAt, { withSeconds: true }) }}</dd></div>
          <div class="kv--full"><dt>{{ tt('artifactDetail.description', '描述') }}</dt><dd>{{ artifact?.description || tt('artifactDetail.noDescription', '无描述') }}</dd></div>
        </dl>
      </section>

      <!-- 评测摘要 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('artifactDetail.evaluation', '评测摘要') }}</h3>
        <ul v-if="evalEntries.length" class="metrics">
          <li v-for="e in evalEntries" :key="e.key">
            <span class="metrics__key">{{ e.key }}</span>
            <span class="metrics__value">{{ e.value }}</span>
          </li>
        </ul>
        <EmptyState v-else :title="tt('artifactDetail.noEvaluation', '暂无评测数据')" />
      </section>

      <!-- Model Card -->
      <section id="artifact-model-card" class="panel">
        <div class="panel__head">
          <h3 class="panel__title">{{ tt('modelCard.title', 'Model Card') }}</h3>
          <div class="panel__actions">
            <button v-if="!cardEditing && artifact?.stage !== 'PROD'" class="btn btn--small" type="button" @click="startCardEdit">
              <PhPencilSimple :size="13" />{{ tt('modelCard.edit', '编辑') }}
            </button>
          </div>
        </div>

        <div v-if="cardEditing" class="card-editor">
          <div class="card-editor__main">
            <div class="card-toolbar">
              <template v-if="cardMode === 'form'">
                <label class="template-picker">
                  <span>{{ tt('modelCard.template', '制品类型模板') }}</span>
                  <select v-model="selectedTemplate" class="control" data-testid="model-card-template">
                    <option v-for="template in MODEL_CARD_TEMPLATES" :key="template.key" :value="template.key">
                      {{ tt(`modelCardTemplate.${template.key}.label`, template.label) }}
                    </option>
                  </select>
                </label>
                <button class="btn btn--small" type="button" @click="applyTemplate">
                  {{ tt('modelCard.applyTemplate', '套用模板') }}
                </button>
                <span class="field__hint">{{ tt('modelCard.applyTemplateHint', '仅填充空白项，不覆盖已填写内容') }}</span>
              </template>
              <button v-if="cardMode === 'form'" class="link card-mode" type="button" @click="enterJsonMode">
                {{ tt('modelCard.advancedJson', '高级 JSON') }}
              </button>
              <button v-else class="link card-mode" type="button" @click="showFormMode">
                {{ tt('modelCard.formMode', '表单模式') }}
              </button>
            </div>

            <div v-if="cardMode === 'form'" class="card-form">
              <div class="card-progress field--full">
                <strong>{{ tt('modelCard.progress', '必填完成度 {done}/{total}', { done: completedRequired, total: REQUIRED_MODEL_CARD_FIELDS.length }) }}</strong>
                <span v-if="missingRequiredFields.length" class="card-progress__warn">
                  {{ tt('modelCard.missingFields', '待填写：{fields}', { fields: missingRequiredFields.map((field) => tt(field.labelKey, field.label)).join('、') }) }}
                </span>
                <span v-if="exampleRequiredFields.length" class="card-progress__warn">
                  {{ tt('modelCard.exampleFields', '示例待替换：{fields}', { fields: exampleRequiredFields.map((field) => tt(field.labelKey, field.label)).join('、') }) }}
                </span>
              </div>
              <template v-for="field in MODEL_CARD_FIELDS" :key="field.key">
                <ModelCardField
                  v-if="field.key === 'license'"
                  :model-value="modelCard.license"
                  :label="tt(field.labelKey, field.label)"
                  :hint="tt(`modelCardGuide.${field.key}.hint`, field.hint)"
                  :points="field.points.map((point, i) => tt(`modelCardGuide.${field.key}.point${i}`, point))"
                  :example="tt(`modelCardGuide.${field.key}.example`, field.example)"
                  :required="field.required"
                  :error="cardValidationVisible ? fieldError(field.key) : ''"
                  :example-active="isExampleCardText(field.key, modelCard.license)"
                  @fill-example="fillExample(field.key)"
                >
                  <ModelCardLicenseControl v-model="modelCard.license" />
                </ModelCardField>
                <ModelCardField
                  v-else
                  v-model="modelCard[field.key]"
                  :label="tt(field.labelKey, field.label)"
                  :hint="tt(`modelCardGuide.${field.key}.hint`, field.hint)"
                  :points="field.points.map((point, i) => tt(`modelCardGuide.${field.key}.point${i}`, point))"
                  :example="tt(`modelCardGuide.${field.key}.example`, field.example)"
                  :required="field.required"
                  :textarea="field.textarea"
                  :error="cardValidationVisible ? fieldError(field.key) : ''"
                  :example-active="isExampleCardText(field.key, modelCard[field.key])"
                  @update:model-value="cardError = ''"
                  @fill-example="fillExample(field.key)"
                />
              </template>
            </div>

            <div v-else class="card-json">
              <p class="field__hint">{{ tt('modelCard.jsonHint', '直接编辑 JSON；保存时自动校验格式与必填字段。') }}</p>
              <textarea v-model="advancedJson" class="control json-editor" rows="22" spellcheck="false" />
              <button class="btn btn--small" type="button" @click="showFormMode">
                {{ tt('modelCard.applyJson', '应用 JSON 并返回表单') }}
              </button>
            </div>

            <div class="card-actions">
              <p v-if="cardError" class="form-error">{{ cardError }}</p>
              <div class="form-actions">
                <button class="btn" type="button" :disabled="cardSaving" @click="cancelCardEdit">
                  <PhX :size="14" />{{ tt('modelCard.cancel', '取消') }}
                </button>
                <button class="btn btn--primary" type="button" :disabled="cardSaving" @click="saveCard">
                  <PhFloppyDisk :size="14" />{{ cardSaving ? tt('modelCard.saving', '保存中…') : tt('modelCard.save', '保存 Model Card') }}
                </button>
              </div>
            </div>
          </div>

          <aside class="card-preview" data-testid="model-card-preview">
            <h4>{{ tt('modelCard.preview', '实时预览') }}</h4>
            <dl class="kv kv--reading">
              <div v-for="item in cardPreviewFields" :key="item.key">
                <dt>{{ item.label }}</dt>
                <dd>{{ item.value }}</dd>
              </div>
            </dl>
          </aside>
        </div>

        <dl v-else-if="artifact?.modelCardJson" class="kv kv--reading">
          <div><dt>{{ tt('modelCard.intendedUse', '预期用途') }}</dt><dd>{{ modelCard.intendedUse || '—' }}</dd></div>
          <div><dt>{{ tt('modelCard.outOfScope', '不适用范围') }}</dt><dd>{{ modelCard.outOfScope || '—' }}</dd></div>
          <div><dt>{{ tt('modelCard.trainingData', '训练数据') }}</dt><dd>{{ modelCard.trainingData || '—' }}</dd></div>
          <div><dt>{{ tt('modelCard.limitations', '限制与风险') }}</dt><dd>{{ modelCard.limitations || '—' }}</dd></div>
          <div><dt>{{ tt('modelCard.license', '许可') }}</dt><dd>{{ modelCard.license || '—' }}</dd></div>
          <div v-if="modelCard.ethicalConsiderations"><dt>{{ tt('modelCard.ethicalConsiderations', '伦理与合规说明') }}</dt><dd>{{ modelCard.ethicalConsiderations }}</dd></div>
          <div v-if="modelCard.contact"><dt>{{ tt('modelCard.contact', '联系人') }}</dt><dd>{{ modelCard.contact }}</dd></div>
        </dl>
        <EmptyState v-else :title="tt('modelCard.empty', '尚未填写 Model Card')" />
      </section>

      <!-- 发布门禁 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('releaseGate.title', '发布门禁') }}</h3>
        <ul class="gate">
          <li>
            <span>{{ tt('releaseGate.evaluation', '评测') }}</span>
            <strong v-if="evalSummary?.score != null">{{ evalSummary.score }} · {{ evalPassed ? tt('releaseGate.passed', '通过') : tt('releaseGate.failed', '未通过') }}</strong>
            <strong v-else class="gate__bad">{{ tt('releaseGate.missing', '缺失') }}</strong>
          </li>
          <li>
            <span>{{ tt('modelCard.title', 'Model Card') }}</span>
            <strong :class="{ 'gate__bad': !cardComplete }">{{ cardComplete ? tt('releaseGate.complete', '完整') : tt('releaseGate.incomplete', '不完整') }}</strong>
          </li>
        </ul>
        <p v-if="artifact?.releaseReady" class="gate__ok">{{ tt('releaseGate.ready', '已满足发布门禁') }}</p>
        <ul v-else-if="releaseBlockers.length" class="gate gate--blockers">
          <li v-for="b in releaseBlockers" :key="b">{{ b }}</li>
        </ul>
      </section>

      <!-- 公开发布 -->
      <section class="panel">
        <div class="panel-head">
          <h3 class="panel__title">{{ tt('publicCard.title', '公开发布') }}</h3>
        </div>
        <p class="field__hint">
          {{ tt('publicCard.panelHint', '公开卡是内部卡的去敏投影；支持公开预检、敏感信息扫描与 Hugging Face / ModelScope 导出。') }}
        </p>
        <p v-if="artifact?.stage !== 'PROD'" class="field__hint">
          {{ tt('publicCard.prodOnly', '仅 PROD 制品可导出公开包。') }}
        </p>
      </section>

      <!-- 操作审计 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('artifactDetail.audit', '操作记录') }}</h3>
        <ul v-if="audits.length" class="audit">
          <li v-for="a in audits" :key="a.id">
            <strong>{{ auditLabel(a.action) }}</strong>
            <span v-if="auditTransition(a)" class="audit__transition">{{ auditTransition(a) }}</span>
            <span class="muted">{{ a.actor || 'system' }}</span>
            <time class="muted">{{ formatDate(a.createdAt, { withSeconds: true }) }}</time>
          </li>
        </ul>
        <EmptyState v-else :title="tt('artifactDetail.noAudit', '暂无操作记录')" />
      </section>

      <!-- 产物文件清单 -->
      <section v-if="artifact" class="panel">
        <div class="panel-head">
          <h3 class="panel__title">{{ tt('artifactDetail.files', '文件列表') }}</h3>
          <div class="panel__actions">
            <button class="btn btn--small" type="button" :disabled="filesLoading" @click="loadFiles">{{ tt('artifactDetail.verifyStorage', '校验存储') }}</button>
            <button v-if="fileBundleAvailable && isLargeArtifact" class="btn btn--small" type="button" :disabled="bundleLoading" @click="asyncBundle">
              {{ bundleLoading ? tt('artifactDetail.bundling', '打包中...') : tt('artifactDetail.asyncBundle', '异步打包下载') }}
            </button>
          </div>
        </div>
        <div v-if="filesLoading" class="skeleton files-skeleton" />
        <ul v-else-if="previewFiles.length" class="files">
          <li v-for="(f, i) in previewFiles" :key="f.name">
            <button class="link" type="button" @click="openPreview(i)"><code>{{ f.name }}</code></button>
            <span class="muted">{{ f.size == null ? '' : formatBytes(f.size) }}</span>
            <button class="link" type="button" @click="downloadFile(f)">{{ tt('artifactDetail.download', '下载') }}</button>
          </li>
        </ul>
        <div v-else class="files-empty">
          <strong>{{ filesMissing ? tt('artifactDetail.filesMissing', '未发现制品文件') : tt('artifactDetail.noFiles', '暂无文件记录') }}</strong>
          <p v-if="filesMissing">
            {{ tt('artifactDetail.filesMissingHint', '登记大小为 {size}，但对象存储中未找到对应文件。可能为测试制品、上传未完成或对象已清理。', { size: formatBytes(artifact.sizeBytes) }) }}
          </p>
        </div>
      </section>

      <!-- 血缘关系 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('artifactDetail.lineage', '血缘关系') }}</h3>
        <dl class="kv">
          <div>
            <dt>{{ tt('artifactDetail.parentArtifact', '父制品') }}</dt>
            <dd>
              <button
                v-if="artifact?.parentArtifactId"
                class="link"
                type="button"
                @click="router.push(`/artifacts/${artifact.parentArtifactId}`)"
              >
                {{ artifact.parentArtifactId }}
              </button>
              <span v-else-if="artifact?.sourceType === 'training' && artifact?.sourceJobId">
                {{ tt('artifactDetail.sourceTraining', '训练任务') }}:
                <button class="link" type="button" @click="router.push(`/training/${artifact.sourceJobId}`)">
                  {{ artifact.sourceJobId }}
                </button>
              </span>
              <span v-else>{{ tt('artifactDetail.independentImport', '独立导入') }}</span>
            </dd>
          </div>
          <div><dt>{{ tt('artifactDetail.childArtifacts', '子制品') }}</dt><dd>{{ tt('artifactDetail.noChildren', '无') }}</dd></div>
        </dl>
        <p class="lineage-sub">{{ tt('artifactDetail.promotionHistory', '晋级记录') }}</p>
        <p class="muted">{{ tt('artifactDetail.noPromotions', '暂无晋级记录') }}</p>
      </section>
    </template>

    <FilePreviewDialog
      v-model:visible="previewVisible"
      :files="previewFiles"
      :loader="artifactLoader"
      :url-loader="artifactUrlLoader"
      :archive-loader="artifactArchiveLoaderRef"
      :parquet-loader="artifactParquetLoaderRef"
      :start-index="previewIndex"
    />

    <PublicModelCardDialog
      :visible="publicDialogVisible"
      :artifact-id="id"
      :artifact-stage="artifact?.stage"
      @close="publicDialogVisible = false"
    />

    <CreateEvalTaskDialog
      :visible="quickEvalVisible"
      :initial-artifact-id="id"
      lock-artifact
      @close="quickEvalVisible = false"
      @success="onQuickEvalSuccess"
    />

    <ConfirmDialog
      v-model:visible="confirmVisible"
      :title="tt('artifacts.promoteTitle', '晋级制品')"
      :message="tt('artifacts.promoteConfirm', '确定将「{name}」从 {from} 晋级至 {to}？', { name: artifact?.name || '', from: artifact?.stage || '', to: nextStage || '' })"
      @confirm="doPromote"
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
.panel__title {
  margin: 0 0 var(--space-3);
  font-size: var(--fs-h3);
}
.panel__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}
.panel__head .panel__title {
  margin: 0 0 var(--space-3);
}
.governance-panel { border-left: 4px solid var(--color-warning); }
.governance-panel.is-ready { border-left-color: var(--color-success); }
.governance-panel__head { display: flex; justify-content: space-between; gap: 8px; align-items: center; }
.governance-checks { display: flex; flex-wrap: wrap; gap: 8px; margin: 10px 0; }
.governance-chip { padding: 3px 8px; border-radius: var(--radius-sm); font-size: var(--fs-small); background: var(--bg-hover); color: var(--text-secondary); }
.governance-chip.is-ok { color: var(--color-success); background: var(--color-success-soft); }
.governance-chip.is-missing { color: var(--color-warning); background: var(--color-warning-soft); }
.governance-blockers { margin: 0 0 10px; color: var(--color-warning); font-size: var(--fs-small); }
.governance-actions { display: flex; flex-wrap: wrap; gap: 8px; }
.panel__actions {
  display: flex;
  gap: var(--space-2);
}
.card-editor {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: var(--space-4);
  align-items: start;
}
.card-editor__main {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}
.card-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}
.template-picker {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--text-secondary);
  font-size: var(--fs-small);
}
.template-picker .control { width: 180px; }
.card-mode { margin-left: auto; }
.card-form {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-3);
}
.card-json {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.json-editor {
  width: 100%;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-small);
  resize: vertical;
}
.card-preview {
  position: sticky;
  top: 16px;
  max-height: calc(100vh - 32px);
  overflow: auto;
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-hover);
}
.card-preview h4 { margin: 0 0 var(--space-2); font-size: var(--fs-h3); }
.card-preview .kv { margin: 0; }
@media (max-width: 960px) {
  .card-editor { grid-template-columns: 1fr; }
  .card-preview { position: static; max-height: none; }
}
.card-progress {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-hover);
  color: var(--text-secondary);
  font-size: var(--fs-small);
}
.card-progress__warn { color: var(--color-warning); }
.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-size: var(--fs-small);
  color: var(--text-tertiary);
}
.field--full {
  grid-column: 1 / -1;
}
.control {
  height: var(--control-height);
  padding: 0 var(--space-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
}
textarea.control {
  height: auto;
  padding: var(--space-2);
  resize: vertical;
}
.card-actions {
  position: sticky;
  bottom: 12px;
  z-index: 5;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-elevated);
  box-shadow: var(--shadow-md);
}
.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
}
.form-error {
  grid-column: 1 / -1;
  color: var(--color-danger, #dc2626);
  margin: 0;
}
.gate {
  list-style: none;
  margin: 0;
  padding: 0;
}
.gate li {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-2) 0;
  border-bottom: 1px dashed var(--border);
}
.gate--blockers {
  margin-top: var(--space-2);
  color: var(--color-danger, #dc2626);
}
.gate__bad {
  color: var(--color-danger, #dc2626);
}
.gate__ok {
  margin: var(--space-2) 0 0;
  color: var(--color-success, #16a34a);
}
.btn--small {
  height: 30px;
  padding: 0 var(--space-3);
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
.kv--full {
  grid-column: 1 / -1;
}
.kv dt {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.kv dd {
  margin: 0;
  color: var(--text-primary);
}
.kv--reading {
  grid-template-columns: 1fr;
  gap: var(--space-3);
}
.kv--reading div {
  display: block;
  padding-bottom: var(--space-2);
}
.kv--reading dt {
  margin-bottom: 4px;
  color: var(--text-secondary);
  font-weight: 600;
}
.kv--reading dd {
  text-align: left;
  line-height: 1.6;
  max-width: 72ch;
  white-space: pre-wrap;
}
.text-warning { color: var(--color-warning) !important; }
.files-empty {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: var(--space-4);
  border: 1px dashed var(--border);
  border-radius: var(--radius-md);
  color: var(--text-secondary);
}
.files-empty strong { color: var(--text-primary); }
.files-empty p { margin: 0; color: var(--color-warning); font-size: var(--fs-small); line-height: 1.5; }
.files-skeleton { height: 72px; }
.metrics {
  list-style: none;
  margin: 0;
  padding: 0;
}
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
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.files {
  list-style: none;
  margin: 0;
  padding: 0;
}
.files li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-2) 0;
  border-bottom: 1px dashed var(--border);
}
.files code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--text-primary);
}
.lineage-sub {
  margin: var(--space-4) 0 var(--space-1);
  color: var(--text-secondary);
  font-size: var(--fs-small);
}
.muted {
  color: var(--text-tertiary);
}
.link {
  border: none;
  background: none;
  color: var(--color-primary);
  cursor: pointer;
  padding: 0;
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
.audit {
  list-style: none;
  margin: 0;
  padding: 0;
}
.audit li {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) 0;
  border-bottom: 1px dashed var(--border);
}
.audit time { margin-left: auto; font-size: var(--fs-small); }
.audit__transition {
  color: var(--color-primary);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.skeleton {
  height: 120px;
  background: var(--bg-skeleton);
}
</style>
