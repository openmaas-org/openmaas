<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 线性压缩方案向导：模板 → 源/参数 → Review，创建 draft CompressionPlan。
 */
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhArrowRight, PhCheck, PhCircleNotch } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { listArtifacts, type Artifact } from '@/api/artifacts'
import { listBaseModels } from '@/api/baseModels'
import { listDatasets } from '@/api/datasets'
import { listEvalSets } from '@/api/eval'
import { listInferences } from '@/api/inference'
import { runCompressionPlan, type CreateCompressionPlanBody } from '@/api/compressionPlan'
import type { BaseModel, Dataset, EvalSet, InferenceInstance } from '@/api/types'
import { tt } from '@/utils/i18nText'
import { createPlanWithIdempotency, newIdempotencyKey, savePlanUpgrade, takePlanUpgrade, useCompressionPlanPreflight } from '@/composables/useCompressionPlanCreate'
import SourceSelector, { type SourceValue } from '@/components/compress/SourceSelector.vue'
import PreflightSummary from '@/components/compress/PreflightSummary.vue'

interface TemplateDef {
  key: string
  label: string
  description: string
  method: string
  steps: string[]
}

const route = useRoute()
const router = useRouter()
const toast = useToast()
const idempotencyKey = ref(newIdempotencyKey())
const { issues: preflightIssues, valid: preflightValid, checking: preflightChecking, checked: preflightChecked, check: checkPreflight, reset: resetPreflight } = useCompressionPlanPreflight()

const stepIndex = ref(0)
const submitting = ref(false)
const name = ref('')
const templateKey = ref('gptq')
const sourceType = ref<'artifact' | 'model'>('artifact')
const sourceArtifactId = ref('')
const sourceModelId = ref('')
const calibrationDatasetId = ref('')
const numCalibrationSamples = ref(512)
const maxSeqLength = ref(512)
const sparsityRatio = ref(0.5)
const evalTaskId = ref('')
const evalSetId = ref('')
const inferenceInstanceId = ref('')
const gateMinScore = ref(0.8)
const maxAttempts = ref(1)
const evalTimeoutSeconds = ref(1800)

const artifacts = ref<Artifact[]>([])
const baseModels = ref<BaseModel[]>([])
const datasets = ref<Dataset[]>([])
const evalSets = ref<EvalSet[]>([])
const inferences = ref<InferenceInstance[]>([])
const loadingOptions = ref(false)

const templates: TemplateDef[] = [
  { key: 'gptq', label: 'GPTQ 单步', description: 'W4A16，推荐；需要校准集', method: 'gptq', steps: ['gptq'] },
  { key: 'awq', label: 'AWQ 单步', description: 'W4A16，需要校准集', method: 'awq', steps: ['awq'] },
  { key: 'gguf', label: 'GGUF 转换', description: 'Q4_K_M，llama.cpp / Ollama', method: 'gguf', steps: ['gguf'] },
  { key: 'prune-awq', label: '剪枝 + AWQ', description: 'SparseGPT 2:4 → W4A16；实验性', method: 'prune', steps: ['prune', 'awq'] },
  { key: 'prune-branch', label: '剪枝 → AWQ / GGUF 分支', description: 'DAG 分支：同一剪枝产物生成 AWQ 与 GGUF', method: 'prune', steps: ['prune', 'awq', 'gguf'] },
  { key: 'prune-awq-eval-gate', label: '剪枝 + AWQ + 评测门禁', description: 'EVALUATE → GATE → REGISTER；需已有评测任务', method: 'prune', steps: ['prune', 'awq', 'evaluate', 'gate', 'register'] }
]

const currentTemplate = computed(() => templates.find((t) => t.key === templateKey.value) || templates[0])
const needsCalibration = computed(() => currentTemplate.value.steps.some((s) => s !== 'gguf'))
const needsEval = computed(() => currentTemplate.value.steps.includes('evaluate'))
const stepLabels = [
  tt('compressPlanWizard.step.source', '源与模板'),
  tt('compressPlanWizard.step.params', '参数'),
  tt('compressPlanWizard.step.review', '确认')
]

const sourceSelection = computed<SourceValue>(() => ({
  type: sourceType.value,
  artifactId: sourceArtifactId.value,
  modelId: sourceModelId.value
}))

/** 更新共享源选择。 */
function updateSource(value: SourceValue): void {
  sourceType.value = value.type
  sourceArtifactId.value = value.artifactId
  sourceModelId.value = value.modelId
}

const sourceLabel = computed(() => {
  if (sourceType.value === 'artifact') {
    return artifacts.value.find((a) => String(a.id) === sourceArtifactId.value)?.name || ''
  }
  return baseModels.value.find((m) => String(m.id) === sourceModelId.value)?.name || ''
})
const calibrationLabel = computed(() =>
  datasets.value.find((d) => String(d.id) === calibrationDatasetId.value)?.name || '—')

function generatedName(): string {
  const source = sourceLabel.value || 'compress'
  const base = source.replace(/[^a-zA-Z0-9_-]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 36)
  return `${base || 'compress'}-${templateKey.value}`.slice(0, 64)
}

const sourceValid = computed(() => sourceType.value === 'artifact'
  ? !!sourceArtifactId.value
  : !!sourceModelId.value)
const paramsValid = computed(() => numCalibrationSamples.value >= 1
  && numCalibrationSamples.value <= 4096
  && maxSeqLength.value >= 128
  && maxSeqLength.value <= 4096
  && maxAttempts.value >= 1 && maxAttempts.value <= 5
  && (!needsEval.value || ((!!evalTaskId.value.trim()
    || (!!evalSetId.value && !!inferenceInstanceId.value))
    && gateMinScore.value >= 0 && gateMinScore.value <= 1
    && evalTimeoutSeconds.value >= 10)))
const stepValid = computed(() => {
  if (stepIndex.value === 0) return sourceValid.value && (!needsCalibration.value || !!calibrationDatasetId.value)
  if (stepIndex.value === 1) return paramsValid.value
  return !!name.value.trim()
})

const builtEdges = computed(() => templateKey.value === 'prune-branch'
  ? [
      { fromStepKey: 'prune', toStepKey: 'awq', condition: 'always' },
      { fromStepKey: 'prune', toStepKey: 'gguf', condition: 'always' }
    ]
  : [])

const builtSteps = computed(() => {
  if (templateKey.value === 'prune-awq' || templateKey.value === 'prune-branch'
      || templateKey.value === 'prune-awq-eval-gate') {
    return [
      {
        stepKey: 'prune', stepType: 'TRANSFORM', subtype: 'prune',
        displayName: tt('compressPlanWizard.step.prune', 'SparseGPT 剪枝'),
        params: { numCalibrationSamples: numCalibrationSamples.value, maxSeqLength: maxSeqLength.value, sparsityRatio: sparsityRatio.value, maskStructure: '2:4', maxAttempts: maxAttempts.value }
      },
      {
        stepKey: 'awq', stepType: 'TRANSFORM', subtype: 'awq',
        displayName: tt('compressPlanWizard.step.awq', 'AWQ 量化'),
        params: { numCalibrationSamples: numCalibrationSamples.value, maxSeqLength: maxSeqLength.value, maxAttempts: maxAttempts.value }
      },
      ...(templateKey.value === 'prune-branch' ? [{
        stepKey: 'gguf', stepType: 'TRANSFORM', subtype: 'gguf',
        displayName: tt('compressPlanWizard.step.gguf', 'GGUF Q4_K_M'),
        params: { quantType: 'q4_k_m', maxAttempts: maxAttempts.value }
      }] : []),
      ...(templateKey.value === 'prune-awq-eval-gate' ? [
        {
          stepKey: 'evaluate', stepType: 'EVALUATE',
          displayName: tt('compressPlanWizard.step.evaluate', '质量评测'),
          params: evalTaskId.value.trim()
            ? { evalTaskId: evalTaskId.value.trim(), maxAttempts: maxAttempts.value, evalTimeoutSeconds: evalTimeoutSeconds.value }
            : { evalSetId: evalSetId.value, inferenceInstanceId: inferenceInstanceId.value,
                method: 'contains', threshold: 0,
                maxAttempts: maxAttempts.value, evalTimeoutSeconds: evalTimeoutSeconds.value }
        },
        {
          stepKey: 'gate', stepType: 'GATE',
          displayName: tt('compressPlanWizard.step.gate', '质量门禁'),
          params: { metric: 'score', min: gateMinScore.value, requireGatePassed: true, maxAttempts: maxAttempts.value }
        },
        {
          stepKey: 'register', stepType: 'REGISTER',
          displayName: tt('compressPlanWizard.step.register', '登记产物'),
          params: { maxAttempts: maxAttempts.value }
        }
      ] : [])
    ]
  }
  const method = currentTemplate.value.method
  return [{
    stepKey: method, stepType: 'TRANSFORM', subtype: method,
    displayName: currentTemplate.value.label,
    params: method === 'gguf'
      ? { quantType: 'q4_k_m' }
      : { numCalibrationSamples: numCalibrationSamples.value, maxSeqLength: maxSeqLength.value, maxAttempts: maxAttempts.value }
  }]
})

watch(templateKey, () => {
  if (needsCalibration.value && !calibrationDatasetId.value) return
})

async function loadOptions(): Promise<void> {
  loadingOptions.value = true
  try {
    const [a, m, d, es, inf] = await Promise.all([
      listArtifacts({ page: 1, size: 200, status: 'available' }).catch(() => ({ items: [] as Artifact[] })),
      listBaseModels({ page: 1, size: 200, status: 'available' }).catch(() => ({ items: [] as BaseModel[] })),
      listDatasets({ page: 1, size: 200, status: 'ready' }).catch(() => ({ items: [] as Dataset[] })),
      listEvalSets({ page: 1, size: 100 }).catch(() => ({ items: [] as EvalSet[] })),
      listInferences({ page: 1, size: 100, status: 'running' }).catch(() => ({ items: [] as InferenceInstance[] }))
    ])
    artifacts.value = a.items.filter((item) => (item.format || '').toLowerCase() !== 'gguf'
      && item.artifactType !== 'adapter')
    baseModels.value = m.items
    datasets.value = d.items
    evalSets.value = es.items
    inferences.value = inf.items.filter((item) => item.status === 'running')
  } finally {
    loadingOptions.value = false
  }
}

function next(): void {
  if (!stepValid.value) return
  if (stepIndex.value === 0 && !name.value.trim()) name.value = generatedName()
  stepIndex.value = Math.min(2, stepIndex.value + 1)
}

function prev(): void {
  stepIndex.value = Math.max(0, stepIndex.value - 1)
}

/** 组装向导 Plan 请求。 */
function buildBody(): CreateCompressionPlanBody {
  return {
    name: name.value.trim(),
    templateId: currentTemplate.value.key,
    sourceArtifactId: sourceType.value === 'artifact' ? sourceArtifactId.value : undefined,
    sourceModelId: sourceType.value === 'model' ? sourceModelId.value : undefined,
    calibrationDatasetId: needsCalibration.value ? calibrationDatasetId.value : undefined,
    steps: builtSteps.value,
    edges: builtEdges.value.length ? builtEdges.value : undefined
  }
}

/** 转为高级画布，保留当前步骤与边。 */
function upgradeToCanvas(): void {
  if (!name.value.trim()) name.value = generatedName()
  const body = buildBody()
  savePlanUpgrade({
    name: body.name,
    sourceType: sourceType.value,
    sourceArtifactId: sourceArtifactId.value,
    sourceModelId: sourceModelId.value,
    calibrationDatasetId: calibrationDatasetId.value,
    templateId: currentTemplate.value.key,
    steps: body.steps,
    edges: body.edges
  })
  void router.push('/compress/plans/canvas?from=wizard')
}

async function submit(runAfter = false): Promise<void> {
  if (!name.value.trim() || !sourceValid.value) return
  submitting.value = true
  try {
    const body = buildBody()
    const check = await checkPreflight(body)
    if (!check.valid) {
      toast.error(tt('compressPlanWizard.preflightBlocked', '预检未通过，请先处理阻断项'))
      return
    }
    const created = await createPlanWithIdempotency(body, idempotencyKey.value)
    if (runAfter) {
      try {
        await runCompressionPlan(created.plan.id)
        toast.success(tt('compressPlanWizard.createdStarted', '压缩方案已创建并启动'))
      } catch (runError) {
        toast.error(tt('compressPlanWizard.runFailed', '方案已创建，但启动失败：{message}',
          { message: (runError as Error).message }))
      }
    } else {
      toast.success(tt('compressPlanWizard.created', '压缩方案已创建（草稿）'))
    }
    void router.push(`/compress/plans/${created.plan.id}`)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    submitting.value = false
  }
}

/** 应用快速对话框升级载荷。 */
function applyUpgrade(): void {
  if (route.query.from !== 'quick') return
  const upgrade = takePlanUpgrade()
  if (!upgrade) return
  name.value = upgrade.name || name.value
  sourceType.value = upgrade.sourceType || 'artifact'
  sourceArtifactId.value = upgrade.sourceArtifactId || ''
  sourceModelId.value = upgrade.sourceModelId || ''
  calibrationDatasetId.value = upgrade.calibrationDatasetId || ''
  const method = upgrade.steps[0]?.subtype || ''
  templateKey.value = method === 'prune' ? 'prune-awq' : (method || templateKey.value)
  if (!templates.some((t) => t.key === templateKey.value)) templateKey.value = 'gptq'
}

watch([stepIndex, name, sourceArtifactId, sourceModelId, calibrationDatasetId, numCalibrationSamples,
  maxSeqLength, maxAttempts, evalTaskId, evalSetId, inferenceInstanceId, gateMinScore,
  evalTimeoutSeconds, sparsityRatio], () => {
  if (stepIndex.value === 2 && name.value.trim() && sourceValid.value) {
    void checkPreflight(buildBody()).catch(() => undefined)
  }
})

onMounted(async () => {
  await loadOptions()
  applyUpgrade()
  resetPreflight()
  if (stepIndex.value === 2 && name.value.trim() && sourceValid.value) {
    void checkPreflight(buildBody()).catch(() => undefined)
  }
})
</script>

<template>
  <div>
    <PageHeader :title="tt('compressPlanWizard.title', '创建压缩方案')"
      :subtitle="tt('compressPlanWizard.subtitle', '模板化线性 Plan；创建后可在方案详情运行')"
      :breadcrumb="[{ label: tt('compress.title', '压缩任务'), to: '/compress' }, { label: tt('compressPlanWizard.title', '创建压缩方案') }]">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/compress/plans/canvas')">
          {{ tt('compressPlanWizard.canvas', '自由画布') }}
        </button>
        <button class="btn" type="button" @click="router.push('/compress')">
          <PhArrowLeft :size="15" /> {{ tt('compressDetail.backToList', '返回列表') }}
        </button>
      </template>
    </PageHeader>

    <div class="wizard">
      <aside class="wizard__steps">
        <div v-for="(label, i) in stepLabels" :key="label" class="wizard-step"
          :class="{ 'is-active': stepIndex === i, 'is-done': stepIndex > i }">
          <span class="wizard-step__index">{{ i + 1 }}</span>
          <div>
            <strong>{{ label }}</strong>
            <span>{{ i === 0 ? currentTemplate.label : i === 1 ? currentTemplate.steps.join(' → ') : name || '—' }}</span>
          </div>
        </div>
      </aside>

      <section class="panel wizard__panel">
        <template v-if="stepIndex === 0">
          <h2>{{ tt('compressPlanWizard.chooseTemplate', '选择模板') }}</h2>
          <div class="template-grid">
            <button v-for="t in templates" :key="t.key" class="template-card"
              :class="{ 'is-active': templateKey === t.key }" type="button" @click="templateKey = t.key">
              <strong>{{ t.label }}</strong>
              <span>{{ t.description }}</span>
            </button>
          </div>

          <h2>{{ tt('compressPlanWizard.chooseSource', '选择源') }}</h2>
          <SourceSelector :model-value="sourceSelection" :artifacts="artifacts" :base-models="baseModels"
            :loading="loadingOptions" @update:model-value="updateSource" />

          <label v-if="needsCalibration" class="field">
            <span class="field__label">{{ tt('compressPlanWizard.calibration', '校准集') }} *</span>
            <select v-model="calibrationDatasetId" class="field__control" :disabled="loadingOptions">
              <option value="">{{ tt('compressPlanWizard.selectCalibration', '选择 ready 校准集') }}</option>
              <option v-for="d in datasets" :key="d.id" :value="String(d.id)">{{ d.name }}{{ d.sampleCount ? tt('compressPlanWizard.sampleCount', ' · {n} 条', { n: d.sampleCount }) : '' }}</option>
            </select>
            <span v-if="!datasets.length" class="hint hint--warning">
              {{ tt('compressPlanWizard.noCalibration', '暂无 ready 校准集。') }}
              <RouterLink to="/datasets" target="_blank">{{ tt('createCompress.prepareDataset', '去准备数据集') }}</RouterLink>
            </span>
          </label>

          <div class="preview-line">
            <strong>{{ tt('compressPlanWizard.pipeline', '流程') }}</strong>
            <span>{{ currentTemplate.steps.join(' → ') }}</span>
          </div>
        </template>

        <template v-else-if="stepIndex === 1">
          <h2>{{ tt('compressPlanWizard.parameters', '参数') }}</h2>
          <p class="hint">{{ currentTemplate.description }}</p>
          <div class="grid2">
            <label class="field">
              <span class="field__label">{{ tt('compressPlanWizard.name', '方案名称') }}</span>
              <input v-model="name" class="field__control" maxlength="64">
            </label>
            <label v-if="needsCalibration" class="field">
              <span class="field__label">{{ tt('compressPlanWizard.samples', '校准样本数') }}</span>
              <input v-model.number="numCalibrationSamples" class="field__control" type="number" min="1" max="4096">
            </label>
            <label v-if="needsCalibration" class="field">
              <span class="field__label">{{ tt('compressPlanWizard.seqLength', '最大序列长度') }}</span>
              <input v-model.number="maxSeqLength" class="field__control" type="number" min="128" max="4096">
            </label>
            <label v-if="needsEval" class="field">
              {{ tt('compressPlanWizard.evalTaskId', '评测任务 ID') }}
              <input v-model="evalTaskId" class="field__control" :placeholder="tt('compressPlanWizard.evalTaskPlaceholder', '已有 eval task ID（优先）')" />
            </label>
            <label v-if="needsEval && !evalTaskId.trim()" class="field">
              {{ tt('compressPlanWizard.evalSet', '自动评测金标集') }}
              <select v-model="evalSetId" class="field__control">
                <option value="">{{ tt('createCompress.select', '请选择') }}</option>
                <option v-for="item in evalSets" :key="item.id" :value="String(item.id)">{{ item.name }}</option>
              </select>
            </label>
            <label v-if="needsEval && !evalTaskId.trim()" class="field">
              {{ tt('compressPlanWizard.inference', '运行中推理实例') }}
              <select v-model="inferenceInstanceId" class="field__control">
                <option value="">{{ tt('createCompress.select', '请选择') }}</option>
                <option v-for="item in inferences" :key="item.id" :value="String(item.id)">{{ item.name }}</option>
              </select>
            </label>
            <p v-if="needsEval && !evalTaskId.trim() && !inferences.length" class="hint hint--warning">
              {{ tt('compressPlanWizard.noInference', '当前无 running 推理实例，自动评测需先启动实例') }}
            </p>
            <label v-if="needsEval" class="field">
              {{ tt('compressPlanWizard.gateMin', 'Gate 最低 score') }}
              <input v-model.number="gateMinScore" class="field__control" type="number" min="0" max="1" step="0.01" />
            </label>
            <label v-if="needsEval" class="field">
              {{ tt('compressPlanWizard.evalTimeout', '评测超时（秒）') }}
              <input v-model.number="evalTimeoutSeconds" class="field__control" type="number" min="10" step="10" />
            </label>
            <label class="field">
              {{ tt('compressPlanWizard.maxAttempts', '步骤最大尝试次数') }}
              <input v-model.number="maxAttempts" class="field__control" type="number" min="1" max="5" step="1" />
            </label>
            <label v-if="templateKey === 'prune-awq' || templateKey === 'prune-branch' || templateKey === 'prune-awq-eval-gate'" class="field">
              <span class="field__label">{{ tt('compressPlanWizard.sparsity', '稀疏率') }}</span>
              <input v-model.number="sparsityRatio" class="field__control" type="number" min="0" max="1" step="0.05">
            </label>
          </div>
          <p class="hint">{{ tt('compressPlanWizard.paramsHint', '推荐 512 样本 / 512 序列；GPTQ/AWQ 固定 W4A16。') }}</p>
        </template>

        <template v-else>
          <h2>{{ tt('compressPlanWizard.review', '确认方案') }}</h2>
          <dl class="review-grid">
            <div><dt>{{ tt('compressPlanWizard.name', '名称') }}</dt><dd>{{ name }}</dd></div>
            <div><dt>{{ tt('compressPlanWizard.template', '模板') }}</dt><dd>{{ currentTemplate.label }}</dd></div>
            <div><dt>{{ tt('compressPlanWizard.source', '源') }}</dt><dd>{{ sourceLabel || '—' }}</dd></div>
            <div v-if="needsCalibration"><dt>{{ tt('compressPlanWizard.calibration', '校准集') }}</dt><dd>{{ calibrationLabel }}</dd></div>
            <div v-if="needsCalibration"><dt>{{ tt('compressPlanWizard.samples', '样本/长度') }}</dt><dd>{{ numCalibrationSamples }} / {{ maxSeqLength }}</dd></div>
          </dl>
          <div class="review-flow">
            <div v-if="builtEdges.length" class="field">
              <span class="field__label">{{ tt('compressPlanWizard.edges', '依赖边') }}</span>
              <div class="edge-list">
                <span v-for="edge in builtEdges" :key="`${edge.fromStepKey}-${edge.toStepKey}`" class="edge-chip">
                  {{ edge.fromStepKey }} → {{ edge.toStepKey }}
                </span>
              </div>
            </div>
            <template v-for="(step, i) in builtSteps" :key="step.stepKey">
              <div class="review-node">
                <span>{{ step.stepType }}</span>
                <strong>{{ step.displayName }}</strong>
                <small>{{ step.subtype }}</small>
              </div>
              <span v-if="i < builtSteps.length - 1" class="review-arrow">→</span>
            </template>
          </div>
          <PreflightSummary :issues="preflightIssues" :valid="preflightValid"
            :checking="preflightChecking" :checked="preflightChecked" compact />
          <p class="hint">{{ tt('compressPlanWizard.draftHint', '将创建 draft Plan；执行器开启后可在方案详情运行。') }}</p>
        </template>

        <footer class="wizard__footer">
          <div class="footer-left">
            <button class="btn" type="button" :disabled="stepIndex === 0" @click="prev">{{ tt('common.back', '上一步') }}</button>
            <button class="btn" type="button" @click="upgradeToCanvas">{{ tt('compressPlanWizard.toCanvas', '转为高级 DAG') }}</button>
          </div>
          <button v-if="stepIndex < 2" class="btn btn--primary" type="button" :disabled="!stepValid" @click="next">
            {{ tt('common.next', '下一步') }} <PhArrowRight :size="15" />
          </button>
          <template v-else>
            <button class="btn" type="button" :disabled="!stepValid || submitting" @click="submit(false)">
              {{ tt('compressPlanWizard.createDraft', '创建草稿') }}
            </button>
            <button class="btn btn--primary" type="button" :disabled="!stepValid || submitting" @click="submit(true)">
              <PhCircleNotch v-if="submitting" :size="15" class="spin" />
              <PhCheck v-else :size="15" />
              {{ submitting ? tt('common.loading', '加载中...') : tt('compressPlanWizard.createRun', '创建并运行') }}
            </button>
          </template>
        </footer>
      </section>
    </div>
  </div>
</template>

<style scoped>
.wizard { display: grid; grid-template-columns: 240px minmax(0, 1fr); gap: var(--space-4); align-items: start; }
.wizard__steps { display: flex; flex-direction: column; gap: var(--space-2); position: sticky; top: var(--space-4); }
.wizard-step { display: flex; gap: var(--space-3); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); }
.wizard-step__index { display: inline-flex; align-items: center; justify-content: center; width: 24px; height: 24px; border-radius: 50%; background: var(--bg-hover); color: var(--text-secondary); font-size: var(--fs-small); flex: none; }
.wizard-step strong { display: block; font-size: var(--fs-small); }
.wizard-step span { color: var(--text-tertiary); font-size: var(--fs-caption); }
.wizard-step.is-active { border-color: var(--color-primary); }
.wizard-step.is-active .wizard-step__index { background: var(--color-primary); color: var(--color-text-inverse); }
.wizard-step.is-done .wizard-step__index { background: var(--color-success); color: var(--color-text-inverse); }
.wizard__panel { padding: var(--space-5); }
.wizard__panel h2 { margin: 0 0 var(--space-3); font-size: var(--fs-h3); }
.wizard__panel h2:not(:first-child) { margin-top: var(--space-5); }
.template-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-2); }
.template-card { display: flex; flex-direction: column; align-items: flex-start; gap: 2px; padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); text-align: left; cursor: pointer; }
.template-card span { color: var(--text-tertiary); font-size: var(--fs-small); }
.template-card.is-active { border-color: var(--color-primary); background: var(--color-primary-soft); }
.edge-list { display: flex; flex-wrap: wrap; gap: 6px; }
.edge-chip { padding: 2px 8px; border: 1px solid var(--border); border-radius: var(--radius-sm); font-size: var(--fs-small); }
.source-tabs { display: inline-flex; gap: var(--space-1); padding: 3px; border: 1px solid var(--border); border-radius: var(--radius-md); margin-bottom: var(--space-3); }
.source-tabs button { border: none; background: transparent; padding: var(--space-1) var(--space-3); border-radius: var(--radius-sm); color: var(--text-secondary); cursor: pointer; }
.source-tabs button.is-active { background: var(--bg-surface); color: var(--color-primary); box-shadow: var(--shadow-sm); }
.field { display: flex; flex-direction: column; gap: var(--space-1); margin-bottom: var(--space-3); }
.field__label { color: var(--text-secondary); font-size: var(--fs-small); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.hint { color: var(--text-tertiary); font-size: var(--fs-small); margin: var(--space-2) 0; }
.hint--warning { color: var(--color-warning); }
.hint a { color: var(--color-primary); }
.preview-line { display: flex; gap: var(--space-2); align-items: center; padding: var(--space-3); border-radius: var(--radius-md); background: var(--bg-hover); color: var(--text-secondary); font-size: var(--fs-small); }
.grid2 { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-3); }
.review-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-3); margin: 0 0 var(--space-4); }
.review-grid div { display: flex; justify-content: space-between; gap: var(--space-3); border-bottom: 1px dashed var(--border); padding-bottom: var(--space-2); }
.review-grid dt { color: var(--text-tertiary); font-size: var(--fs-small); }
.review-grid dd { margin: 0; text-align: right; }
.review-flow { display: flex; align-items: center; gap: var(--space-2); overflow-x: auto; padding: var(--space-2) 0; }
.review-node { display: flex; flex-direction: column; gap: 2px; min-width: 170px; padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); }
.review-node span, .review-node small { color: var(--text-tertiary); font-size: var(--fs-caption); }
.review-arrow { color: var(--text-tertiary); font-size: 20px; }
.wizard__footer { display: flex; justify-content: space-between; gap: var(--space-3); border-top: 1px solid var(--border); padding-top: var(--space-4); margin-top: var(--space-5); }
.footer-left { display: flex; gap: var(--space-2); }
.btn { display: inline-flex; align-items: center; gap: var(--space-1); height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
.spin { animation: maas-spin 0.9s linear infinite; }
@keyframes maas-spin { from { transform: rotate(0); } to { transform: rotate(360deg); } }
@media (max-width: 800px) { .wizard { grid-template-columns: 1fr; } .wizard__steps { position: static; display: grid; grid-template-columns: repeat(3, 1fr); } .wizard-step { padding: var(--space-2); } .template-grid, .grid2, .review-grid { grid-template-columns: 1fr; } }
</style>
