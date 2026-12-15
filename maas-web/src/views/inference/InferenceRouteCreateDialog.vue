<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 创建推理灰度路由：stable/canary endpoint + 初始权重 + 门禁策略。
 */
import { computed, ref, watch } from 'vue'
import { Modal } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { listInferences } from '@/api/inference'
import { createInferenceRoute } from '@/api/inferenceRoutes'
import type { InferenceInstance } from '@/api/types'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'success'): void }>()

const toast = useToast()
const endpoints = ref<InferenceInstance[]>([])
const loading = ref(false)
const saving = ref(false)
const name = ref('')
const stableEndpointId = ref('')
const canaryEndpointId = ref('')
const weight = ref(0)
const gatePolicyJson = ref(defaultPolicy())

const weightOptions = [0, 1, 5, 20, 50, 100]

/** 默认门禁策略（与后端默认值一致）。 */
function defaultPolicy(): string {
  return JSON.stringify({
    autoRollback: true,
    errorRate: 5,
    p95Ratio: 1.5,
    minSamples: 20,
    cooldownSeconds: 300,
    qualitySampleRate: 0.01,
    qualityMinSamples: 5,
    qualityFailRate: 20,
    ruleMinSamples: 5,
    ruleFailRate: 20,
    rules: {
      nonEmpty: true,
      maxChars: 20000,
      forbidRefusal: false
    }
  }, null, 2)
}

const canSubmit = computed(() => !!name.value.trim()
  && !!stableEndpointId.value
  && !!canaryEndpointId.value
  && stableEndpointId.value !== canaryEndpointId.value
  && !!gatePolicyJson.value.trim())

const canaryEndpoint = computed(() => endpoints.value.find(
  (e) => String(e.id) === canaryEndpointId.value
))

watch(() => props.visible, (open) => {
  if (!open) return
  reset()
  void loadEndpoints()
})

/** 加载可选 endpoint。 */
async function loadEndpoints(): Promise<void> {
  loading.value = true
  try {
    const page = await listInferences({ page: 1, size: 200 })
    endpoints.value = page.items
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 重置表单。 */
function reset(): void {
  name.value = ''
  stableEndpointId.value = ''
  canaryEndpointId.value = ''
  weight.value = 0
  gatePolicyJson.value = defaultPolicy()
}

/** 提交创建。 */
async function submit(): Promise<void> {
  if (!canSubmit.value) return
  try {
    JSON.parse(gatePolicyJson.value)
  } catch {
    toast.error(tt('inferenceRoute.invalidPolicy', '门禁策略必须是合法 JSON'))
    return
  }
  saving.value = true
  try {
    await createInferenceRoute({
      name: name.value.trim(),
      stableEndpointId: stableEndpointId.value,
      canaryEndpointId: canaryEndpointId.value,
      canaryWeight: weight.value,
      stickyKey: 'session',
      gatePolicyJson: gatePolicyJson.value
    })
    toast.success(tt('inferenceRoute.created', '灰度路由已创建'))
    emit('success')
    emit('close')
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <Modal :visible="visible" :title="tt('inferenceRoute.createTitle', '创建灰度路由')" size="lg"
    @close="emit('close')">
    <div class="form">
      <label class="field">
        <span class="field__label">{{ tt('inferenceRoute.name', '路由名称') }} *</span>
        <input v-model="name" class="field__control" maxlength="128"
          :placeholder="tt('inferenceRoute.namePlaceholder', '例如 qwen2-awq-canary')">
      </label>

      <div class="grid2">
        <label class="field">
          <span class="field__label">{{ tt('inferenceRoute.stableEndpoint', 'stable 端点') }} *</span>
          <select v-model="stableEndpointId" class="field__control" :disabled="loading">
            <option value="">{{ tt('inferenceRoute.selectEndpoint', '选择端点') }}</option>
            <option v-for="e in endpoints" :key="e.id" :value="String(e.id)">
              {{ e.name }} · {{ e.status }}
            </option>
          </select>
        </label>
        <label class="field">
          <span class="field__label">{{ tt('inferenceRoute.canaryEndpoint', 'canary 端点') }} *</span>
          <select v-model="canaryEndpointId" class="field__control" :disabled="loading">
            <option value="">{{ tt('inferenceRoute.selectEndpoint', '选择端点') }}</option>
            <option v-for="e in endpoints" :key="e.id" :value="String(e.id)"
              :disabled="String(e.id) === stableEndpointId">
              {{ e.name }} · {{ e.status }}
            </option>
          </select>
        </label>
      </div>

      <div class="field">
        <span class="field__label">{{ tt('inferenceRoute.initialWeight', '初始 canary 权重') }}</span>
        <div class="weight-options">
          <button v-for="w in weightOptions" :key="w" class="btn weight-chip"
            :class="{ 'is-active': weight === w }" type="button" @click="weight = w">
            {{ w }}%
          </button>
        </div>
        <p v-if="canaryEndpoint && canaryEndpoint.status !== 'running'" class="field__hint">
          {{ tt('inferenceRoute.canaryNotRunning', 'canary 端点未运行；权重 >0 时会自动回退 stable。') }}
        </p>
      </div>

      <label class="field">
        <span class="field__label">{{ tt('inferenceRoute.gatePolicy', '门禁/回滚策略（JSON）') }}</span>
        <textarea v-model="gatePolicyJson" class="field__control field__textarea" rows="10" spellcheck="false" />
      </label>
    </div>

    <template #footer>
      <button class="btn" type="button" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
      <button class="btn btn--primary" type="button" :disabled="!canSubmit || saving" @click="submit">
        {{ saving ? tt('common.loading', '加载中...') : tt('common.create', '新建') }}
      </button>
    </template>
  </Modal>
</template>

<style scoped>
.form { display: flex; flex-direction: column; gap: var(--space-4); }
.grid2 { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-3); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.field__textarea { height: auto; padding: var(--space-3); font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); resize: vertical; }
.field__hint { margin: 0; color: var(--color-warning); font-size: var(--fs-small); }
.weight-options { display: flex; flex-wrap: wrap; gap: var(--space-2); }
.weight-chip { height: 30px; padding: 0 var(--space-3); }
.weight-chip.is-active { border-color: var(--color-primary); background: var(--color-primary-soft); color: var(--color-primary); }
.btn { display: inline-flex; align-items: center; justify-content: center; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
@media (max-width: 640px) { .grid2 { grid-template-columns: 1fr; } }
</style>
