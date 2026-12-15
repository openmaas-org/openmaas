<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * CreateCompressionDialog 创建压缩任务。
 *
 * 入口优化：支持从 artifact/dataset 深链预填；源优先选制品；方法/量化按真实能力收敛；
 * 校准样本数/序列长度可配置；提交前展示 source/method/calibration 预检。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { PhCaretRight } from '@phosphor-icons/vue'
import { FormDialog } from '@/components/common'
import { listArtifacts, type Artifact } from '@/api/artifacts'
import { listBaseModels } from '@/api/baseModels'
import { listDatasets } from '@/api/datasets'
import { runCompressionPlan, type CreateCompressionPlanBody } from '@/api/compressionPlan'
import { listCompressRuntimeNodes } from '@/api/nodes'
import { useToast } from '@/composables/useToast'
import type { BaseModel, CompressMethod, Dataset, RuntimeNode } from '@/api/types'
import { tt } from '@/utils/i18nText'
import { createPlanWithIdempotency, newIdempotencyKey, readCreateDefaults, rememberCreateDefaults, savePlanUpgrade, useCompressionPlanPreflight } from '@/composables/useCompressionPlanCreate'
import SourceSelector, { type SourceValue } from '@/components/compress/SourceSelector.vue'
import PreflightSummary from '@/components/compress/PreflightSummary.vue'
import { useDraftFields } from '@/composables/useDraftForm'

const props = defineProps<{
  visible: boolean
  initialSourceArtifactId?: string
  initialCalibrationDatasetId?: string
  initialMethod?: string
}>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'success'): void
}>()

const router = useRouter()
const toast = useToast()
const preflight = useCompressionPlanPreflight()

const name = ref('')
const sourceArtifactId = ref('')
const sourceModelId = ref('')
const method = ref<CompressMethod>('gptq')
const calibrationDatasetId = ref('')
const numCalibrationSamples = ref(512)
const maxSeqLength = ref(512)
const sparsityRatio = ref(0.5)
const advancedOpen = ref(false)
const submitting = ref(false)
const idempotencyKey = ref(newIdempotencyKey())
let preflightTimer: ReturnType<typeof setTimeout> | null = null
const touched = ref(false)
const runtimeNodes = ref<RuntimeNode[]>([])
const workersLoaded = ref(false)

const artifacts = ref<Artifact[]>([])
const baseModels = ref<BaseModel[]>([])
const datasets = ref<Dataset[]>([])
const loadingOptions = ref(false)
const draft = useDraftFields('create-compression', {
  name, sourceArtifactId, sourceModelId, method, calibrationDatasetId,
  numCalibrationSamples, maxSeqLength, sparsityRatio
})

const methods: CompressMethod[] = ['gptq', 'awq', 'gguf', 'prune']
const methodHints: Record<string, string> = {
  gptq: tt('createCompress.methodHint.gptq', '推荐；W4A16，需要校准集'),
  awq: tt('createCompress.methodHint.awq', 'W4A16，需要校准集'),
  gguf: tt('createCompress.methodHint.gguf', 'Q4_K_M；llama.cpp / Ollama 使用'),
  prune: tt('createCompress.methodHint.prune', 'SparseGPT 2:4；实验性，质量未生产达标')
}

/** AWQ/GPTQ 需要校准集。 */
const isQuantMethod = computed(() => method.value === 'gptq' || method.value === 'awq')
/** GGUF 不需要校准集。 */
const isGguf = computed(() => method.value === 'gguf')
/** AWQ/GPTQ/prune 需要校准集。 */
const needsCalibration = computed(() => isQuantMethod.value || method.value === 'prune')
/** 当前方法可用的在线 compressor。 */
const compatibleWorkers = computed(() => runtimeNodes.value.filter((node) =>
  node.online && node.runtimeType === 'compressor'
  && (node.backends.length === 0 || node.backends.some((b) => b.toLowerCase() === method.value))))
const noCompatibleWorker = computed(() => workersLoaded.value && compatibleWorkers.value.length === 0)
const workerHint = computed(() => {
  if (!noCompatibleWorker.value) return ''
  if (isGguf.value) {
    return tt('createCompress.noGgufWorker', '当前无在线 GGUF worker；任务会保持 pending。请先启用 model-compressor-gguf。')
  }
  return tt('createCompress.noCompatibleWorker', '当前无兼容压缩 worker；任务会保持 pending。')
})
const fixedQuantLabel = computed(() => isGguf.value ? 'Q4_K_M' : isQuantMethod.value ? 'W4A16 / INT4' : '2:4 稀疏')
const methodHint = computed(() => methodHints[method.value] || '')
const sourceSelection = computed<SourceValue>(() => ({
  type: sourceArtifactId.value ? 'artifact' : sourceModelId.value ? 'model' : 'artifact',
  artifactId: sourceArtifactId.value,
  modelId: sourceModelId.value
}))

/** 更新共享源选择。 */
function updateSource(value: SourceValue): void {
  sourceArtifactId.value = value.artifactId
  sourceModelId.value = value.modelId
  touched.value = true
}

watch(method, () => { touched.value = true })
watch(sourceArtifactId, (id) => { if (id) sourceModelId.value = '' })
watch(sourceModelId, (id) => { if (id) sourceArtifactId.value = '' })

const nameError = computed(() => {
  if (!touched.value) return ''
  const n = name.value.trim()
  if (!n) return tt('createCompress.nameRequired', '请输入名称')
  if (n.length < 3 || n.length > 64) return tt('createCompress.nameRule', '3-64 位字母、数字或下划线')
  if (!/^[a-zA-Z0-9_-]+$/.test(n)) return tt('createCompress.nameRule', '3-64 位字母、数字或下划线')
  return ''
})
const sourceError = computed(() => {
  if (!touched.value) return ''
  return sourceArtifactId.value || sourceModelId.value ? '' : tt('createCompress.sourceHint', '请选择源制品或基模')
})
const calibrationError = computed(() => {
  if (!touched.value || !needsCalibration.value) return ''
  return calibrationDatasetId.value ? '' : tt('createCompress.calibrationRequired', '该压缩方法需要校准数据集')
})
const valid = computed(() => !!name.value.trim()
  && !nameError.value
  && !sourceError.value
  && !calibrationError.value
  && numCalibrationSamples.value >= 1
  && numCalibrationSamples.value <= 4096
  && maxSeqLength.value >= 128
  && maxSeqLength.value <= 4096)

const sourceLabel = computed(() => {
  if (sourceArtifactId.value) {
    return artifacts.value.find((a) => String(a.id) === sourceArtifactId.value)?.name || sourceArtifactId.value
  }
  if (sourceModelId.value) {
    return baseModels.value.find((m) => String(m.id) === sourceModelId.value)?.name || sourceModelId.value
  }
  return tt('createCompress.notSelected', '未选择')
})
const calibrationLabel = computed(() => {
  if (!needsCalibration.value) return tt('createCompress.notNeeded', '不需要')
  return datasets.value.find((d) => String(d.id) === calibrationDatasetId.value)?.name
    || tt('createCompress.notSelected', '未选择')
})

async function loadOptions(): Promise<void> {
  loadingOptions.value = true
  try {
    const [a, m, d, workers] = await Promise.all([
      listArtifacts({ page: 1, size: 200, status: 'available' }).catch(() => ({ items: [] as Artifact[] })),
      listBaseModels({ page: 1, size: 200, status: 'available' }).catch(() => ({ items: [] as BaseModel[] })),
      listDatasets({ page: 1, size: 200, status: 'ready' }).catch(() => ({ items: [] as Dataset[] })),
      listCompressRuntimeNodes().catch(() => [] as RuntimeNode[])
    ])
    artifacts.value = a.items.filter((item) => (item.format || '').toLowerCase() !== 'gguf'
      && item.artifactType !== 'adapter')
    baseModels.value = m.items
    datasets.value = d.items
    runtimeNodes.value = workers
    workersLoaded.value = true
  } finally {
    loadingOptions.value = false
  }
}

/** 应用入口预填。 */
function applyInitial(): void {
  if (props.initialSourceArtifactId) sourceArtifactId.value = String(props.initialSourceArtifactId)
  if (props.initialCalibrationDatasetId) calibrationDatasetId.value = String(props.initialCalibrationDatasetId)
  const initialMethod = props.initialMethod as CompressMethod | undefined
  if (initialMethod && methods.includes(initialMethod)) method.value = initialMethod
}

/** 无深链预填时使用最近一次创建默认值。 */
function applyRecentDefaults(): void {
  const recent = readCreateDefaults()
  if (!sourceArtifactId.value && !sourceModelId.value) {
    sourceArtifactId.value = recent.sourceArtifactId || ''
    sourceModelId.value = recent.sourceModelId || ''
  }
  if (!calibrationDatasetId.value && recent.calibrationDatasetId) {
    calibrationDatasetId.value = recent.calibrationDatasetId
  }
  if (!props.initialMethod && recent.method && methods.includes(recent.method as CompressMethod)) {
    method.value = recent.method as CompressMethod
  }
}

/** 组装快速压缩 Plan 请求。 */
function buildPlanBody(): CreateCompressionPlanBody {
  return {
    name: name.value.trim() || 'quick-compress',
    templateId: 'quick',
    sourceArtifactId: sourceArtifactId.value || undefined,
    sourceModelId: sourceModelId.value || undefined,
    calibrationDatasetId: needsCalibration.value ? calibrationDatasetId.value || undefined : undefined,
    steps: [{
      stepKey: method.value,
      stepType: 'TRANSFORM',
      subtype: method.value,
      displayName: tt(`compressMethod.${method.value}`, method.value),
      params: buildConfig()
    }]
  }
}

/** 延迟预检，避免每次输入都请求。 */
function schedulePreflight(): void {
  if (preflightTimer) clearTimeout(preflightTimer)
  if (!props.visible || !name.value.trim() || !valid.value) return
  preflightTimer = setTimeout(() => {
    void preflight.check(buildPlanBody()).catch(() => undefined)
  }, 450)
}

watch([sourceArtifactId, sourceModelId, method, calibrationDatasetId, numCalibrationSamples,
  maxSeqLength, sparsityRatio], schedulePreflight)

watch(
  () => props.visible,
  (open) => {
    if (open) {
      name.value = ''
      sourceArtifactId.value = ''
      sourceModelId.value = ''
      method.value = 'gptq'
      calibrationDatasetId.value = ''
      workersLoaded.value = false
      runtimeNodes.value = []
      numCalibrationSamples.value = 512
      maxSeqLength.value = 512
      sparsityRatio.value = 0.5
      advancedOpen.value = false
      touched.value = false
      submitting.value = false
      idempotencyKey.value = newIdempotencyKey()
      preflight.reset()
      void loadOptions()
      draft.restore()
      applyInitial()
      applyRecentDefaults()
      schedulePreflight()
      window.addEventListener('keydown', onKey)
    } else {
      window.removeEventListener('keydown', onKey)
    }
  },
  { immediate: true }
)

function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape') emit('close')
}
onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKey)
  if (preflightTimer) clearTimeout(preflightTimer)
})

/** 按真实运行时能力组装 config；未实现的参数不再透传。 */
function buildConfig(): Record<string, unknown> {
  if (isQuantMethod.value) {
    return { numCalibrationSamples: numCalibrationSamples.value, maxSeqLength: maxSeqLength.value }
  }
  if (isGguf.value) return { quantType: 'q4_k_m' }
  return {
    numCalibrationSamples: numCalibrationSamples.value,
    maxSeqLength: maxSeqLength.value,
    sparsityRatio: sparsityRatio.value,
    maskStructure: '2:4'
  }
}

/** 转为向导，保留当前源/方法/参数。 */
function upgradeToWizard(): void {
  const body = buildPlanBody()
  savePlanUpgrade({
    name: body.name,
    sourceType: sourceArtifactId.value ? 'artifact' : 'model',
    sourceArtifactId: sourceArtifactId.value,
    sourceModelId: sourceModelId.value,
    calibrationDatasetId: calibrationDatasetId.value,
    templateId: 'quick',
    steps: body.steps,
    edges: []
  })
  emit('close')
  void router.push('/compress/plans/new?from=quick')
}

async function submit(): Promise<void> {
  touched.value = true
  if (!valid.value) return
  submitting.value = true
  try {
    const body = buildPlanBody()
    const check = await preflight.check(body)
    if (!check.valid) {
      toast.error(tt('createCompress.preflightBlocked', '预检未通过，请先处理阻断项'))
      return
    }
    const created = await createPlanWithIdempotency(body, idempotencyKey.value)
    rememberCreateDefaults({
      method: method.value,
      sourceType: sourceArtifactId.value ? 'artifact' : 'model',
      sourceArtifactId: sourceArtifactId.value,
      sourceModelId: sourceModelId.value,
      calibrationDatasetId: calibrationDatasetId.value
    })
    draft.clear()
    try {
      await runCompressionPlan(created.plan.id)
      toast.success(tt('createCompress.success', '压缩任务已创建并启动'))
    } catch (runError) {
      toast.error(tt('createCompress.startedFailed', '方案已创建，但启动失败：{message}',
        { message: (runError as Error).message }))
    }
    emit('success')
    void router.push(`/compress/plans/${created.plan.id}`)
  } catch (e) {
    toast.error((e as Error).message || tt('createCompress.error', '创建失败'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="tt('createCompress.title', '创建压缩任务')" :subtitle="tt('createCompress.subtitle', '选择源、方法与校准集，提交后进入独占 GPU 队列')" :busy="submitting" width="680px" @close="emit('close')">
          <div class="dialog__body">
            <label class="field">
              <span class="field__label">{{ tt('createCompress.name', '任务名称') }} *</span>
              <input v-model="name" class="field__control" :class="{ 'is-error': nameError }"
                placeholder="qwen2-gptq-calib512" @blur="touched = true">
              <span v-if="nameError" class="field__error">{{ nameError }}</span>
            </label>

            <section class="step">
              <div class="step__title"><span>1</span>{{ tt('createCompress.step.source', '选择源') }}</div>
              <SourceSelector :model-value="sourceSelection" :artifacts="artifacts" :base-models="baseModels"
                :loading="loadingOptions" @update:model-value="updateSource" />
              <span v-if="sourceError" class="field__error">{{ sourceError }}</span>
              <p class="hint">{{ tt('createCompress.sourceTip', '优先选完整 HF safetensors 制品；LoRA/GGUF 已过滤。源制品与基模二选一。') }}</p>
            </section>

            <section class="step">
              <div class="step__title"><span>2</span>{{ tt('createCompress.method', '选择方法') }}</div>
              <div class="method-grid">
                <button v-for="m in methods" :key="m" class="method-card"
                  :class="{ 'is-active': method === m }" type="button" @click="method = m">
                  <strong>{{ tt(`compressMethod.${m}`, m) }}</strong>
                  <span>{{ methodHints[m] }}</span>
                </button>
              </div>
              <div class="fixed-row">
                <span class="chip">{{ fixedQuantLabel }}</span>
                <span class="hint">{{ methodHint }}</span>
              </div>
              <p v-if="workerHint" class="hint hint--warning">{{ workerHint }}</p>
            </section>

            <section v-if="needsCalibration" class="step">
              <div class="step__title"><span>3</span>{{ tt('createCompress.calibration', '选择校准集') }}</div>
              <label class="field">
                <span class="field__label">{{ tt('createCompress.calibrationDataset', '校准数据集') }} *</span>
                <select v-model="calibrationDatasetId" class="field__control" :class="{ 'is-error': calibrationError }"
                  :disabled="loadingOptions" @blur="touched = true">
                  <option value="">{{ loadingOptions ? '…' : tt('createCompress.selectCalibrationDataset', '选择 ready 数据集') }}</option>
                  <option v-for="d in datasets" :key="d.id" :value="String(d.id)">
                    {{ d.name }}{{ d.sampleCount ? ` · ${d.sampleCount} 条` : '' }}
                  </option>
                </select>
              </label>
              <span v-if="calibrationError" class="field__error">{{ calibrationError }}</span>
              <p class="hint">{{ tt('createCompress.calibrationDefault', '默认使用 512 条校准样本、512 序列长度；可在高级参数调整。') }}</p>
              <p v-if="!datasets.length" class="hint hint--warning">
                {{ tt('createCompress.noCalibration', '暂无 ready 校准集；请先准备 512 条 JSONL 并注册。') }}
                <RouterLink to="/datasets" target="_blank">{{ tt('createCompress.prepareDataset', '去准备数据集') }}</RouterLink>
              </p>
            </section>

            <div class="advanced">
              <button type="button" class="advanced__toggle" @click="advancedOpen = !advancedOpen">
                <PhCaretRight :size="14" :class="{ 'is-open': advancedOpen }" />
                {{ tt('createCompress.advancedParams', '高级参数') }}
              </button>
              <div v-if="advancedOpen" class="advanced__body">
                <div class="grid2">
                  <label v-if="needsCalibration" class="field">
                    <span class="field__label">{{ tt('createCompress.calibrationSamples', '校准样本数') }}</span>
                    <input v-model.number="numCalibrationSamples" class="field__control" type="number" min="1" max="4096">
                    <span class="hint">{{ tt('createCompress.calibrationSamplesHint', '推荐 512；默认 32 偏少') }}</span>
                  </label>
                  <label v-if="needsCalibration" class="field">
                    <span class="field__label">{{ tt('createCompress.maxSeqLength', '最大序列长度') }}</span>
                    <input v-model.number="maxSeqLength" class="field__control" type="number" min="128" max="4096">
                    <span class="hint">{{ tt('createCompress.maxSeqLengthHint', '推荐 512') }}</span>
                  </label>
                  <label v-if="method === 'prune'" class="field">
                    <span class="field__label">{{ tt('createCompress.sparsityRatio', '稀疏率') }}</span>
                    <input v-model.number="sparsityRatio" class="field__control" type="number" min="0" max="1" step="0.05">
                  </label>
                </div>
              </div>
            </div>

            <div class="preflight">
              <div><span>{{ tt('createCompress.sourceArtifact', '源') }}</span><strong>{{ sourceLabel }}</strong></div>
              <div><span>{{ tt('createCompress.method', '方法') }}</span><strong>{{ tt(`compressMethod.${method}`, method) }} · {{ fixedQuantLabel }}</strong></div>
              <div v-if="needsCalibration"><span>{{ tt('createCompress.calibrationDataset', '校准集') }}</span><strong>{{ calibrationLabel }}</strong></div>
            </div>
            <PreflightSummary :issues="preflight.issues.value" :valid="preflight.valid.value"
              :checking="preflight.checking.value" :checked="preflight.checked.value" compact />
          </div>
          <template #footer>
            <button type="button" class="btn btn--ghost" @click="upgradeToWizard">
              {{ tt('createCompress.upgrade', '转为方案（向导）') }}
            </button>
            <span class="footer-spacer"></span>
            <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
            <button type="button" class="btn btn--primary" :disabled="submitting || !valid" @click="submit">
              {{ submitting ? tt('common.loading', '加载中...') : tt('createCompress.submit', '创建并运行') }}
            </button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog { width: 680px; max-width: calc(100vw - var(--space-8)); max-height: calc(100vh - var(--space-8)); overflow: auto; background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); box-shadow: var(--shadow-lg); }
.dialog__header { display: flex; align-items: flex-start; justify-content: space-between; padding: var(--space-4) var(--space-5); border-bottom: 1px solid var(--border); }
.dialog__title { margin: 0; font-size: var(--fs-h3); font-weight: var(--fw-semibold); }
.dialog__subtitle { margin: 2px 0 0; color: var(--text-tertiary); font-size: var(--fs-small); }
.dialog__close { border: none; background: transparent; color: var(--text-tertiary); cursor: pointer; width: 28px; height: 28px; border-radius: var(--radius-sm); }
.dialog__body { padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-4); }
.step { display: flex; flex-direction: column; gap: var(--space-2); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); }
.step__title { display: flex; align-items: center; gap: var(--space-2); font-size: var(--fs-small); font-weight: var(--fw-medium); color: var(--text-secondary); }
.step__title span { display: inline-flex; align-items: center; justify-content: center; width: 20px; height: 20px; border-radius: 50%; background: var(--color-primary); color: var(--color-text-inverse); font-size: 11px; }
.grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-3); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); font-size: var(--fs-body); }
.field__control:focus { outline: none; border-color: var(--color-primary); box-shadow: 0 0 0 3px var(--focus-ring); }
.field__control.is-error { border-color: var(--color-danger); }
.field__error { color: var(--color-danger); font-size: var(--fs-small); }
.hint { margin: 0; color: var(--text-tertiary); font-size: var(--fs-small); }
.hint--warning { color: var(--color-warning); }
.checkbox { display: flex; align-items: center; gap: 6px; margin-top: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.hint a { color: var(--color-primary); text-decoration: none; }
.method-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-2); }
.method-card { display: flex; flex-direction: column; align-items: flex-start; gap: 2px; padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; text-align: left; }
.method-card strong { font-size: var(--fs-body); }
.method-card span { color: var(--text-tertiary); font-size: var(--fs-small); }
.method-card:hover { border-color: var(--color-primary); }
.method-card.is-active { border-color: var(--color-primary); background: var(--color-primary-soft); }
.fixed-row { display: flex; align-items: center; gap: var(--space-2); }
.chip { display: inline-flex; height: 24px; align-items: center; padding: 0 var(--space-2); border-radius: var(--radius-sm); background: var(--bg-hover); color: var(--text-secondary); font-size: var(--fs-small); font-family: ui-monospace, monospace; }
.advanced__toggle { display: inline-flex; align-items: center; gap: var(--space-1); border: none; background: transparent; color: var(--text-secondary); cursor: pointer; padding: 0; }
.advanced__toggle svg.is-open { transform: rotate(90deg); }
.advanced__body { margin-top: var(--space-3); }
.preflight { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--space-2); padding: var(--space-3); border-radius: var(--radius-md); background: var(--bg-hover); }
.preflight div { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.preflight span { color: var(--text-tertiary); font-size: var(--fs-caption); }
.preflight strong { font-size: var(--fs-small); font-weight: var(--fw-medium); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-3); padding: var(--space-4) var(--space-5); border-top: 1px solid var(--border); }
.footer-spacer { flex: 1; }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid transparent; border-radius: var(--radius-md); font-size: var(--fs-body); font-weight: var(--fw-medium); cursor: pointer; }
.btn--ghost { background: var(--bg-surface); border-color: var(--border); color: var(--text-primary); }
.btn--primary { background: var(--color-primary); color: var(--color-text-inverse); }
.btn--primary:disabled { opacity: 0.5; cursor: not-allowed; }
.dialog-enter-active, .dialog-leave-active { transition: opacity var(--transition-normal); }
.dialog-enter-from, .dialog-leave-to { opacity: 0; }
@media (max-width: 640px) { .grid2, .method-grid, .preflight { grid-template-columns: 1fr; } }
</style>
