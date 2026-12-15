<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * InferenceFormDialog 推理服务表单（创建 / 编辑双模式）
 *
 * - create：POST /inference-endpoints，字段全部可填
 * - edit：PATCH /inference-endpoints/{id}；基座模型/LoRA 制品不可改（置灰+提示）；
 *   后端/精度/设备/LoRA/显存/上下文等“需重载”字段变更时二次确认（运行中后端会要求先停止）
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { PhCaretRight } from '@phosphor-icons/vue'
import { listArtifacts, type Artifact } from '@/api/artifacts'
import { listBaseModels } from '@/api/baseModels'
import { createInference, getInferenceCapabilities, startInference, updateInference, type InferenceCapabilities, type InferenceEngineCapability } from '@/api/inference'
import { FormDialog, InfoHint } from '@/components/common'
import ConfirmDialog from '@/components/common/ConfirmDialog.vue'
import InferenceApiKeyDialog from './InferenceApiKeyDialog.vue'
import { useToast } from '@/composables/useToast'
import { parseInferenceConfig, type BaseModel, type InferenceEngine, type InferenceInstance } from '@/api/types'
import { tt } from '@/utils/i18nText'

const props = withDefaults(
  defineProps<{
    visible: boolean
    /** 模式：create / edit */
    mode?: 'create' | 'edit'
    /** 编辑模式下的初始实例 */
    initialData?: InferenceInstance | null
  }>(),
  { mode: 'create', initialData: null }
)

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'success', id: string): void
}>()

const toast = useToast()
const isEdit = computed(() => props.mode === 'edit')
const title = computed(() =>
  isEdit.value ? tt('inference.edit.title', '编辑推理服务') : tt('createInference.title', '创建推理服务')
)

const name = ref('')
const baseModelId = ref('')
const artifactId = ref('')
const engine = ref<InferenceEngine>('vllm')
const precision = ref('fp32')
const device = ref('auto')
const maxLoras = ref(1)
const maxLoraRank = ref(16)
const deploymentType = ref('process')
const replicas = ref(1)
const gpuCount = ref(1)
const advancedOpen = ref(false)
const maxTokens = ref(8192)
const temperature = ref(0.7)
const topP = ref(0.9)
/** 显存利用率（仅 vLLM 生效）；auto=true 时不传参，交由 vLLM 自动预算。 */
const gpuMemoryAuto = ref(true)
const gpuMemoryUtil = ref(0.9)
const gpuMemoryPercent = computed(() => Math.round(gpuMemoryUtil.value * 100))
/** 最大上下文长度（0=模型默认）；调低可显著减少 KV cache 显存。 */
const maxModelLen = ref(16384)
/** Ollama 端点显存预算（MiB）；0=运行时默认。 */
const gpuMemoryMb = ref(0)
/** 空闲卸载覆盖（秒）；空=继承 GPU 策略，0=禁用，>0=端点覆盖。 */
const idleTtlSeconds = ref<number | ''>('')
const submitting = ref(false)
const touched = ref(false)
const confirmVisible = ref(false)
/** 保存后询问是否立即启动（编辑且原实例已停止）。 */
const restartVisible = ref(false)
/** 上次保存是否触发了需重载的字段变更。 */
const reloadChanged = ref(false)
/** 创建成功后的一次性 API Key 弹窗。 */
const keyDialogVisible = ref(false)
const createdApiKey = ref('')
const createdEndpointId = ref('')

/** 编辑初始快照（用于判断“需重载”字段是否变更）。 */
const snapshot = ref('')

const artifacts = ref<Artifact[]>([])
const baseModels = ref<BaseModel[]>([])
const optionsLoading = ref(false)
/** 后端能力快照；加载失败时回退到 vllm/llama-cpp。 */
const capabilities = ref<InferenceCapabilities>({
  engines: [
    { engine: 'vllm', enabled: true, artifactTypes: ['base', 'adapter', 'merged', 'quantized', 'pruned'], formats: ['safetensors'], streaming: 'segmented' },
    { engine: 'llama-cpp', enabled: true, artifactTypes: ['gguf'], formats: ['gguf'], streaming: 'none' },
    { engine: 'ollama', enabled: true, artifactTypes: ['base', 'merged', 'quantized', 'gguf'], formats: ['safetensors', 'gguf'], streaming: 'segmented' }
  ],
  constraints: { replicas: 1, deploymentTypes: ['process'] }
})

const precisions = ['fp32', 'bf16', 'fp16']
const devices = ['auto', 'cpu', 'cuda', 'rocm', 'dry-run']

/** 可创建引擎；编辑历史端点时保留当前引擎用于展示。 */
const engines = computed<InferenceEngine[]>(() => {
  const enabled = capabilities.value.engines.filter((e) => e.enabled).map((e) => e.engine)
  if (isEdit.value && engine.value && !enabled.includes(engine.value)) return [engine.value, ...enabled]
  return enabled
})
/** 当前引擎能力。 */
const currentCapability = computed<InferenceEngineCapability | undefined>(() =>
  capabilities.value.engines.find((e) => e.engine === engine.value)
)
/** 支持的部署类型；M0 默认仅 process。 */
const deploymentTypes = computed(() => capabilities.value.constraints.deploymentTypes.length
  ? capabilities.value.constraints.deploymentTypes : ['process'])

/** 制品是否兼容当前引擎。 */
function supportsArtifact(cap: InferenceEngineCapability | undefined, artifact: Artifact): boolean {
  if (!cap) return true
  if (cap.engine === 'ollama'
      && (artifact.artifactType === 'adapter' || artifact.artifactType === 'pruned')) return false
  const fmt = (artifact.format ?? '').toLowerCase()
  return !!fmt && cap.formats.some((f) => f.toLowerCase() === fmt)
}

/** 展示基座模型下的全部制品；选择后自动切换到兼容引擎。 */
const loraArtifacts = computed(() =>
  artifacts.value.filter((a) => !baseModelId.value || a.baseModelId === baseModelId.value)
)

const nameError = computed(() => {
  if (!touched.value) return ''
  const n = name.value.trim()
  if (!n) return tt('createInference.nameRequired', '请输入名称')
  if (n.length < 3 || n.length > 64) return tt('createInference.nameRule', '3-64 位字母、数字或下划线')
  if (!/^[a-zA-Z0-9_-]+$/.test(n)) return tt('createInference.nameRule', '3-64 位字母、数字或下划线')
  return ''
})
const engineSelectable = computed(() =>
  isEdit.value || capabilities.value.engines.some((e) => e.enabled && e.engine === engine.value))
const artifactSelectable = computed(() => {
  if (!artifactId.value) return true
  const artifact = artifacts.value.find((a) => a.id === artifactId.value)
  return !artifact || supportsArtifact(currentCapability.value, artifact)
})
const llamaNeedsGguf = computed(() => engine.value === 'llama-cpp' && !artifactId.value)
const valid = computed(() => name.value.trim().length > 0 && !nameError.value
  && !!baseModelId.value && engineSelectable.value && artifactSelectable.value && !llamaNeedsGguf.value)

/** 当前 configJson。 */
function buildConfigJson(): string {
  return JSON.stringify({
    max_tokens: maxTokens.value,
    temperature: temperature.value,
    top_p: topP.value,
    ...(gpuMemoryAuto.value ? {} : { gpu_memory_util: gpuMemoryUtil.value }),
    ...(engine.value === 'ollama' && gpuMemoryMb.value > 0 ? { gpu_memory_mb: gpuMemoryMb.value } : {}),
    ...(typeof idleTtlSeconds.value === 'number'
      && Number.isFinite(idleTtlSeconds.value)
      ? { idle_ttl_seconds: idleTtlSeconds.value } : {}),
    ...(maxModelLen.value > 0 ? { max_model_len: maxModelLen.value } : {})
  })
}

async function loadOptions(): Promise<void> {
  optionsLoading.value = true
  try {
    const [bases, arts, caps] = await Promise.all([
      listBaseModels({ page: 1, size: 200 }),
      listArtifacts({ page: 1, size: 200, status: 'available' }),
      getInferenceCapabilities().catch(() => null)
    ])
    baseModels.value = bases.items
    artifacts.value = arts.items
    if (caps) {
      capabilities.value = caps
    } else {
      toast.error(tt('inference.capabilityLoadFailed', '引擎能力加载失败，已回退到 vLLM/llama.cpp'))
    }
    if (!isEdit.value) {
      if (!engines.value.includes(engine.value)) engine.value = engines.value[0] ?? 'vllm'
      if (!deploymentTypes.value.includes(deploymentType.value)) {
        deploymentType.value = deploymentTypes.value[0] ?? 'process'
      }
      replicas.value = Math.min(replicas.value, capabilities.value.constraints.replicas || 1)
      if (capabilities.value.constraints.replicas <= 1) replicas.value = 1
      gpuCount.value = 1
    }
  } catch {
    baseModels.value = []
    artifacts.value = []
  } finally {
    optionsLoading.value = false
  }
}

function resetToDefaults(): void {
  name.value = ''
  baseModelId.value = ''
  artifactId.value = ''
  engine.value = 'vllm'
  precision.value = 'fp32'
  device.value = 'auto'
  maxLoras.value = 1
  maxLoraRank.value = 16
  gpuMemoryAuto.value = true
  gpuMemoryUtil.value = 0.9
  maxModelLen.value = 16384
  gpuMemoryMb.value = 0
  idleTtlSeconds.value = ''
  deploymentType.value = 'process'
  replicas.value = 1
  gpuCount.value = 1
  advancedOpen.value = false
  maxTokens.value = 8192
  temperature.value = 0.7
  topP.value = 0.9
}

const DRAFT_KEY = 'maas.draft.inference'
function draftState(): Record<string, unknown> {
  return {
    name: name.value, baseModelId: baseModelId.value, artifactId: artifactId.value,
    engine: engine.value, precision: precision.value, device: device.value,
    maxLoras: maxLoras.value, maxLoraRank: maxLoraRank.value,
    gpuMemoryAuto: gpuMemoryAuto.value, gpuMemoryUtil: gpuMemoryUtil.value,
    gpuMemoryMb: gpuMemoryMb.value, idleTtlSeconds: idleTtlSeconds.value, maxModelLen: maxModelLen.value,
    deploymentType: deploymentType.value, replicas: replicas.value, gpuCount: gpuCount.value,
    maxTokens: maxTokens.value, temperature: temperature.value, topP: topP.value
  }
}
function applyDraft(d: Record<string, unknown> | null): void {
  if (!d) return
  if (d.name != null) name.value = String(d.name)
  if (d.baseModelId != null) baseModelId.value = String(d.baseModelId)
  if (d.artifactId != null) artifactId.value = String(d.artifactId)
  if (d.engine != null) engine.value = String(d.engine) as InferenceEngine
  if (d.precision != null) precision.value = String(d.precision)
  if (d.device != null) device.value = String(d.device)
  if (d.maxLoras != null) maxLoras.value = Number(d.maxLoras)
  if (d.maxLoraRank != null) maxLoraRank.value = Number(d.maxLoraRank)
  if (d.gpuMemoryAuto != null) gpuMemoryAuto.value = Boolean(d.gpuMemoryAuto)
  if (d.gpuMemoryUtil != null) gpuMemoryUtil.value = Number(d.gpuMemoryUtil)
  if (d.gpuMemoryMb != null) gpuMemoryMb.value = Number(d.gpuMemoryMb)
  if (d.idleTtlSeconds != null) {
    idleTtlSeconds.value = d.idleTtlSeconds === '' ? '' : Number(d.idleTtlSeconds)
  }
  if (d.maxModelLen != null) maxModelLen.value = Number(d.maxModelLen)
  if (d.deploymentType != null) deploymentType.value = String(d.deploymentType)
  if (d.replicas != null) replicas.value = Number(d.replicas)
  if (d.gpuCount != null) gpuCount.value = Number(d.gpuCount)
  if (d.maxTokens != null) maxTokens.value = Number(d.maxTokens)
  if (d.temperature != null) temperature.value = Number(d.temperature)
  if (d.topP != null) topP.value = Number(d.topP)
}
function saveDraft(): void { try { sessionStorage.setItem(DRAFT_KEY, JSON.stringify(draftState())) } catch { /* ignore */ } }
function clearDraft(): void { try { sessionStorage.removeItem(DRAFT_KEY) } catch { /* ignore */ } }
watch(() => JSON.stringify(draftState()), saveDraft)

/** 用已有实例预填（编辑模式）。 */
function prefill(instance: InferenceInstance): void {
  name.value = instance.name
  baseModelId.value = instance.baseModelId ? String(instance.baseModelId) : ''
  artifactId.value = instance.artifactId ? String(instance.artifactId) : ''
  engine.value = instance.engine
  precision.value = instance.precision || 'fp32'
  device.value = instance.device || 'auto'
  maxLoras.value = instance.maxLoras ?? 1
  maxLoraRank.value = instance.maxLoraRank ?? 16
  deploymentType.value = instance.deploymentType || 'process'
  replicas.value = instance.replicas ?? 1
  gpuCount.value = instance.gpuCount ?? 1
  const cfg = parseInferenceConfig(instance.configJson)
  maxTokens.value = Number(cfg.max_tokens ?? 8192)
  temperature.value = Number(cfg.temperature ?? 0.7)
  topP.value = Number(cfg.top_p ?? 0.9)
  gpuMemoryAuto.value = cfg.gpu_memory_util == null
  gpuMemoryUtil.value = Number(cfg.gpu_memory_util ?? 0.9)
  gpuMemoryMb.value = Number(cfg.gpu_memory_mb ?? 0)
  const rawIdle = cfg.idle_ttl_seconds ?? cfg.idleTtlSeconds
  idleTtlSeconds.value = rawIdle == null ? '' : Number(rawIdle)
  maxModelLen.value = Number(cfg.max_model_len ?? 16384)
  advancedOpen.value = true
}

/** 手动切换引擎时清理不兼容制品。 */
watch(engine, () => {
  if (isEdit.value || !artifactId.value) return
  const artifact = artifacts.value.find((a) => a.id === artifactId.value)
  if (artifact && !supportsArtifact(currentCapability.value, artifact)) {
    artifactId.value = ''
    toast.info(tt('inference.engineIncompatible', '当前引擎与所选制品不兼容'))
  }
})

/** 选择制品后自动切换到兼容引擎。 */
watch(artifactId, (id) => {
  if (isEdit.value || !id) return
  const artifact = artifacts.value.find((a) => a.id === id)
  if (!artifact) return
  const compatible = capabilities.value.engines
    .filter((e) => e.enabled && supportsArtifact(e, artifact))
  if (!compatible.length) {
    artifactId.value = ''
    toast.error(tt('inference.noCompatibleArtifacts', '暂无与当前引擎兼容的制品'))
    return
  }
  if (!compatible.some((e) => e.engine === engine.value)) {
    engine.value = compatible[0].engine
    toast.info(tt('inference.artifactAutoSwitched', '已自动切换到兼容引擎：{engine}', { engine: engine.value }))
  }
})

watch(
  () => props.visible,
  (open) => {
    if (open) {
      touched.value = false
      submitting.value = false
      confirmVisible.value = false
      restartVisible.value = false
      reloadChanged.value = false
      keyDialogVisible.value = false
      createdApiKey.value = ''
      createdEndpointId.value = ''
      if (isEdit.value && props.initialData) prefill(props.initialData)
      else {
        resetToDefaults()
        try { const raw = sessionStorage.getItem(DRAFT_KEY); if (raw) applyDraft(JSON.parse(raw)) } catch { /* ignore */ }
      }
      snapshot.value = snapshotOf()
      void loadOptions()
      window.addEventListener('keydown', onKey)
    } else {
      window.removeEventListener('keydown', onKey)
    }
  }
)

/** 需重载字段的快照（编辑模式用于变更检测）。 */
function snapshotOf(): string {
  return JSON.stringify({
    engine: engine.value,
    precision: precision.value,
    device: device.value,
    maxLoras: maxLoras.value,
    maxLoraRank: maxLoraRank.value,
    gpuAuto: gpuMemoryAuto.value,
    gpu: gpuMemoryUtil.value,
    gpuMb: gpuMemoryMb.value,
    idleTtl: idleTtlSeconds.value,
    len: maxModelLen.value
  })
}

function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape' && !confirmVisible.value) emit('close')
}
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))

/** 保存后一键启动（编辑已停止端点）。 */
async function doRestart(): Promise<void> {
  restartVisible.value = false
  if (!props.initialData) return
  try {
    await startInference(props.initialData.id)
    toast.success(tt('inference.edit.startNow', '已启动'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    clearDraft(); emit('success', props.initialData.id)
  }
}

function submit(): void {
  touched.value = true
  if (!valid.value) return
  reloadChanged.value = isEdit.value && snapshotOf() !== snapshot.value
  if (reloadChanged.value) {
    confirmVisible.value = true
    return
  }
  void doSubmit()
}

async function doSubmit(): Promise<void> {
  confirmVisible.value = false
  submitting.value = true
  try {
    if (isEdit.value && props.initialData) {
      await updateInference(props.initialData.id, {
        name: name.value.trim(),
        replicas: replicas.value,
        gpuCount: gpuCount.value,
        deploymentType: deploymentType.value,
        engine: engine.value,
        precision: precision.value,
        device: device.value,
        maxLoras: maxLoras.value,
        maxLoraRank: maxLoraRank.value,
        configJson: buildConfigJson()
      })
      toast.success(tt('inference.edit.saveSuccess', '已保存'))
      if (reloadChanged.value
          && ['stopped', 'failed'].includes(String(props.initialData.status))) {
        // 需重载且原实例已停止 → 询问是否立即启动（一键滚动重启）
        restartVisible.value = true
        return
      }
      clearDraft(); emit('success', props.initialData.id)
    } else {
      const job = await createInference({
        name: name.value.trim(),
        baseModelId: baseModelId.value || undefined,
        artifactId: artifactId.value || undefined,
        engine: engine.value,
        precision: precision.value,
        device: device.value,
        maxLoras: maxLoras.value,
        maxLoraRank: maxLoraRank.value,
        deploymentType: deploymentType.value,
        replicas: replicas.value,
        gpuCount: gpuCount.value,
        configJson: buildConfigJson()
      })
      if (job.apiKeyOnce) {
        createdApiKey.value = job.apiKeyOnce
        createdEndpointId.value = job.id
        keyDialogVisible.value = true
      } else {
        toast.error(tt('inference.apiKeyMissing', '未返回 API Key，请轮换 Key 后重试'))
        toast.success(tt('createInference.success', '推理服务创建成功'))
        clearDraft(); emit('success', job.id)
      }
    }
  } catch (e) {
    toast.error((e as Error).message || tt('createInference.error', '保存失败'))
  } finally {
    submitting.value = false
  }
}

/** 用户确认已保存一次性 Key 后关闭表单并通知父组件刷新。 */
function onApiKeyAcknowledged(): void {
  const id = createdEndpointId.value
  keyDialogVisible.value = false
  createdApiKey.value = ''
  createdEndpointId.value = ''
  toast.success(tt('createInference.success', '推理服务创建成功'))
  if (id) {
    clearDraft()
    emit('success', id)
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="title" :busy="submitting" width="560px" @close="emit('close')">
          <div class="dialog__body">
            <label class="field">
              <span class="field__label">{{ tt('createInference.name', '名称') }} *</span>
              <input v-model="name" class="field__control" :class="{ 'is-error': nameError }" placeholder="finance-qa-v1" @blur="touched = true" />
              <span v-if="nameError" class="field__error">{{ nameError }}</span>
            </label>

            <label class="field">
              <span class="field__label">{{ tt('inference.baseModel', '基座模型') }} *</span>
              <select
                v-model="baseModelId"
                class="field__control"
                :disabled="isEdit"
                :title="isEdit ? tt('inference.field.disabled.recreate', '修改此项需重建服务') : undefined"
              >
                <option value="" disabled>{{ optionsLoading ? '…' : tt('inference.selectBaseModel', '请选择基座模型') }}</option>
                <option v-for="m in baseModels" :key="m.id" :value="m.id">{{ m.name }}</option>
              </select>
            </label>

            <label class="field">
              <span class="field__label">{{ tt('inference.modelArtifact', '模型制品') }}</span>
              <select
                v-model="artifactId"
                class="field__control"
                :disabled="isEdit"
                :title="isEdit ? tt('inference.field.disabled.recreate', '修改此项需重建服务') : undefined"
              >
                <option value="">{{ tt('inference.baseOnly', '仅基座模型（不加载 LoRA）') }}</option>
                <option v-for="a in loraArtifacts" :key="a.id" :value="a.id">{{ a.name }}</option>
              </select>
              <span v-if="!optionsLoading && baseModelId && loraArtifacts.length === 0" class="field__hint">{{ tt('inference.noArtifacts', '暂无可用制品（需晋级到 PROD）') }}</span>
            </label>

            <div class="grid2">
              <label class="field">
                <span class="field__label">{{ tt('inference.backend', '后端') }} *</span>
                <select v-model="engine" class="field__control">
                  <option v-for="e in engines" :key="e" :value="e">{{ tt(`inferenceEngine.${e}`, e) }}</option>
                </select>
                <span v-if="llamaNeedsGguf" class="field__hint">{{ tt('inference.engineIncompatible', '当前引擎与所选制品不兼容') }}</span>
              </label>
              <label class="field">
                <span class="field__label">{{ tt('inference.precision', '精度') }}</span>
                <select v-model="precision" class="field__control">
                  <option v-for="p in precisions" :key="p" :value="p">{{ p }}</option>
                </select>
              </label>
              <label class="field">
                <span class="field__label">{{ tt('inference.device', '设备') }}</span>
                <select v-model="device" class="field__control">
                  <option v-for="d in devices" :key="d" :value="d">{{ d }}</option>
                </select>
              </label>
              <label class="field">
                <span class="field__label">{{ tt('inference.maxLoras', '最大 LoRA 数') }}</span>
                <input v-model.number="maxLoras" class="field__control" type="number" min="1" max="8" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('inference.maxLoraRank', '最大 LoRA Rank') }}</span>
                <input v-model.number="maxLoraRank" class="field__control" type="number" min="1" max="256" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('createInference.deploymentType', '部署类型') }}</span>
                <select v-model="deploymentType" class="field__control" :disabled="deploymentTypes.length <= 1">
                  <option v-for="d in deploymentTypes" :key="d" :value="d">{{ tt(`createInference.${d}`, d) }}</option>
                </select>
                <span v-if="deploymentTypes.length <= 1" class="field__hint">{{ tt('inference.m1Only', '{field} 将在 M1 支持', { field: tt('createInference.deploymentType', '部署类型') }) }}</span>
              </label>
              <label class="field">
                <span class="field__label">{{ tt('createInference.replicas', '副本数') }}</span>
                <input v-model.number="replicas" class="field__control" type="number" min="1" max="10" disabled />
                <span class="field__hint">{{ tt('inference.m1Only', '{field} 将在 M1 支持', { field: tt('createInference.replicas', '副本数') }) }}</span>
              </label>
              <label class="field">
                <span class="field__label">{{ tt('createInference.gpuCount', 'GPU 数量') }}</span>
                <input v-model.number="gpuCount" class="field__control" type="number" min="0" max="8" disabled />
                <span class="field__hint">{{ tt('inference.m1Only', '{field} 将在 M1 支持', { field: tt('createInference.gpuCount', 'GPU 数量') }) }}</span>
              </label>
            </div>

            <div class="advanced">
              <button type="button" class="advanced__toggle" @click="advancedOpen = !advancedOpen">
                <PhCaretRight :size="14" :class="{ 'is-open': advancedOpen }" />
                {{ tt('createInference.advancedConfig', '高级配置') }}
              </button>
              <div v-if="advancedOpen" class="advanced__body">
                <div class="grid2">
                  <label class="field">
                    <span class="field__label">{{ tt('createInference.maxTokens', '最大 Token 数') }}</span>
                    <input v-model.number="maxTokens" class="field__control" type="number" min="1" />
                  </label>
                  <label class="field">
                    <span class="field__label">{{ tt('createInference.temperature', '温度') }}</span>
                    <input v-model.number="temperature" class="field__control" type="number" step="0.1" min="0" max="2" />
                  </label>
                  <label class="field">
                    <span class="field__label">{{ tt('createInference.topP', 'Top P') }}</span>
                    <input v-model.number="topP" class="field__control" type="number" step="0.05" min="0" max="1" />
                  </label>
                </div>
                <label class="field">
                  <span class="field__label">
                    {{ tt('createInference.gpuMemoryUtil', '显存利用率') }}
                    <strong class="field__value">{{ gpuMemoryAuto ? tt('createInference.gpuMemoryAutoValue', '自动') : `${gpuMemoryPercent}%` }}</strong>
                    <InfoHint :text="tt('createInference.gpuMemoryUtilHint', '自动由 vLLM 按模型与上下文分配显存；手动设置过低会导致大模型 KV cache 分配失败（仅 vLLM 生效）')" />
                  </span>
                  <label class="field__check">
                    <input v-model="gpuMemoryAuto" type="checkbox" />
                    <span>{{ tt('createInference.gpuMemoryAuto', '自动（推荐）') }}</span>
                  </label>
                  <input v-model.number="gpuMemoryUtil" class="slider" type="range" min="0.05" max="0.95" step="0.05" :disabled="gpuMemoryAuto" />
                </label>
                <div class="grid2">
                  <label v-if="engine === 'ollama'" class="field">
                    <span class="field__label">
                      {{ tt('createInference.gpuMemoryMb', '显存预算（MiB）') }}
                      <InfoHint :text="tt('createInference.gpuMemoryMbHint', '0=按模型体积自动估算；>0=手动预算（MiB）；仅 Ollama 生效')" />
                    </span>
                    <input v-model.number="gpuMemoryMb" class="field__control" type="number" min="0" step="256"
                      :placeholder="tt('createInference.gpuMemoryAutoValue', '自动')" />
                  </label>
                  <label class="field">
                    <span class="field__label">
                      {{ tt('createInference.idleTtl', '空闲卸载（秒）') }}
                      <InfoHint :text="tt('createInference.idleTtlHint', '留空继承 GPU 策略；0=禁用；>0=端点级覆盖；对所有常驻推理引擎生效')" />
                    </span>
                    <input v-model.number="idleTtlSeconds" class="field__control" type="number" min="0" step="30"
                      :placeholder="tt('createInference.idleTtlPlaceholder', '跟随全局策略')" />
                  </label>
                </div>
                <label class="field">
                  <span class="field__label">
                    {{ tt('createInference.maxModelLen', '最大上下文长度') }}
                    <InfoHint :text="tt('createInference.maxModelLenHint', '0 表示使用模型默认；调低可显著减少 KV cache 显存占用（仅 vLLM 生效）')" />
                  </span>
                  <input v-model.number="maxModelLen" class="field__control" type="number" min="0" step="128" />
                </label>
              </div>
            </div>
          </div>
          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
            <button type="button" class="btn btn--primary" :disabled="submitting || !valid" @click="submit">
              {{ submitting ? tt('common.loading', '加载中...') : (isEdit ? tt('common.save', '保存') : tt('createInference.submit', '创建')) }}
            </button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>

  <ConfirmDialog
    v-model:visible="confirmVisible"
    :title="tt('inference.edit.title', '编辑推理服务')"
    :message="tt('inference.edit.confirmReload', '修改后端/精度/设备/LoRA/显存/上下文将触发服务重新加载（运行中需先停止）。是否继续？')"
    @confirm="doSubmit"
  />

  <ConfirmDialog
    v-model:visible="restartVisible"
    :title="tt('inference.edit.title', '编辑推理服务')"
    :message="tt('inference.edit.restartPrompt', '配置已保存。是否立即启动服务以使变更生效？')"
    :confirm-text="tt('inference.edit.startNow', '立即启动')"
    @confirm="doRestart"
    @cancel="() => { if (props.initialData) { clearDraft(); emit('success', props.initialData.id) } }"
  />

  <InferenceApiKeyDialog
    :visible="keyDialogVisible"
    :api-key="createdApiKey"
    :endpoint-name="name"
    @close="onApiKeyAcknowledged"
  />
</template>

<style scoped>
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
  width: 560px;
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
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}
.grid2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-4);
}
.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}
.field__label {
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.field__control {
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-body);
}
.field__control:focus {
  outline: none;
  border-color: var(--color-primary);
  box-shadow: 0 0 0 3px var(--focus-ring);
}
.field__control:disabled {
  background: var(--bg-hover);
  color: var(--text-tertiary);
  cursor: not-allowed;
}
.field__control.is-error {
  border-color: var(--color-danger);
}
.field__error {
  color: var(--color-danger);
  font-size: var(--fs-small);
}
.field__hint {
  font-size: var(--fs-small);
  color: var(--text-tertiary);
}
.field__value {
  margin-left: var(--space-1);
  color: var(--color-primary);
}
.slider {
  width: 100%;
  accent-color: var(--color-primary);
}
.slider:disabled {
  opacity: 0.45;
}
.field__check {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.advanced__toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  border: none;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  padding: 0;
}
.advanced__toggle svg.is-open {
  transform: rotate(90deg);
}
.advanced__body {
  margin-top: var(--space-3);
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}
.dialog__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border);
}
.btn {
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  font-size: var(--fs-body);
  font-weight: var(--fw-medium);
  cursor: pointer;
}
.btn--ghost {
  background: var(--bg-surface);
  border-color: var(--border);
  color: var(--text-primary);
}
.btn--primary {
  background: var(--color-primary);
  color: var(--color-text-inverse);
}
.btn--primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.dialog-enter-active,
.dialog-leave-active {
  transition: opacity var(--transition-normal);
}
.dialog-enter-from,
.dialog-leave-to {
  opacity: 0;
}
</style>
