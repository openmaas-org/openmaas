<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 逻辑模型别名创建/编辑对话框。
 *
 * 目标对象从端点/路由列表选择，避免手工输入雪花 ID；别名创建后不可修改。
 */
import { computed, ref, watch } from 'vue'
import { Modal } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { listInferences } from '@/api/inference'
import { listInferenceRoutes } from '@/api/inferenceRoutes'
import {
  createInferenceModelAlias,
  updateInferenceModelAlias,
  type InferenceModelAlias,
  type InferenceModelAliasTargetType
} from '@/api/inferenceOpenAi'
import type { InferenceInstance } from '@/api/types'
import type { InferenceRoute } from '@/api/inferenceRoutes'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  visible: boolean
  alias?: InferenceModelAlias | null
}>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'success'): void }>()

const toast = useToast()
const loading = ref(false)
const saving = ref(false)
const endpoints = ref<InferenceInstance[]>([])
const routes = ref<InferenceRoute[]>([])
const aliasValue = ref('')
const targetType = ref<InferenceModelAliasTargetType>('endpoint')
const targetId = ref('')
const description = ref('')
const enabled = ref(true)

const editing = computed(() => !!props.alias?.id)
const title = computed(() => editing.value
  ? tt('inferenceOpenAi.aliasEdit', '编辑模型别名')
  : tt('inferenceOpenAi.aliasCreate', '创建模型别名'))
const aliasValid = computed(() => /^[A-Za-z0-9][A-Za-z0-9._:/-]{0,127}$/.test(aliasValue.value.trim()))
const targetOptions = computed(() => targetType.value === 'endpoint'
  ? endpoints.value.map((item) => ({ id: String(item.id), label: `${item.name} · ${item.status}` }))
  : routes.value.map((item) => ({ id: String(item.id), label: `${item.name} · ${item.status}` })))
const canSubmit = computed(() => aliasValid.value && !!targetType.value && !!targetId.value)

watch(
  () => props.visible,
  (open) => {
    if (!open) return
    reset()
    void loadTargets()
  }
)

/** 重置表单。 */
function reset(): void {
  const current = props.alias
  aliasValue.value = current?.alias ?? ''
  targetType.value = current?.targetType ?? 'endpoint'
  targetId.value = current?.targetId ?? ''
  description.value = current?.description ?? ''
  enabled.value = current?.enabled ?? true
}

/** 加载端点/路由选项。 */
async function loadTargets(): Promise<void> {
  loading.value = true
  try {
    const [endpointPage, routeRows] = await Promise.all([
      listInferences({ page: 1, size: 200 }),
      listInferenceRoutes()
    ])
    endpoints.value = endpointPage.items
    routes.value = routeRows
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 切换目标类型时清空目标。 */
function onTargetTypeChange(): void {
  targetId.value = ''
}

/** 提交保存。 */
async function submit(): Promise<void> {
  if (!canSubmit.value) return
  saving.value = true
  try {
    if (editing.value && props.alias) {
      await updateInferenceModelAlias(props.alias.id, {
        targetType: targetType.value,
        targetId: targetId.value,
        description: description.value.trim(),
        enabled: enabled.value
      })
      toast.success(tt('inferenceOpenAi.saveSuccess', '模型别名已保存'))
    } else {
      await createInferenceModelAlias({
        alias: aliasValue.value.trim(),
        targetType: targetType.value,
        targetId: targetId.value,
        description: description.value.trim() || undefined
      })
      toast.success(tt('inferenceOpenAi.created', '模型别名已创建'))
    }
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
  <Modal :visible="visible" :title="title" size="md" @close="emit('close')">
    <div class="form">
      <label class="field">
        <span class="field__label">{{ tt('inferenceOpenAi.alias', '模型别名') }} *</span>
        <input
          v-model="aliasValue"
          class="field__control"
          maxlength="128"
          :disabled="editing"
          :placeholder="tt('inferenceOpenAi.aliasPlaceholder', '例如 qwen2.5-0.5b-chat')"
        >
        <span class="field__hint">
          {{ editing ? tt('inferenceOpenAi.aliasImmutable', '别名创建后不可修改') : tt('inferenceOpenAi.aliasHint', '客户端请求中的 model 字段值；创建后不可修改') }}
        </span>
        <span v-if="aliasValue && !aliasValid" class="field__error">
          {{ tt('inferenceOpenAi.aliasInvalid', '需以字母或数字开头，仅允许字母/数字/._:/-，最长 128') }}
        </span>
      </label>

      <label class="field">
        <span class="field__label">{{ tt('inferenceOpenAi.targetType', '目标类型') }} *</span>
        <select v-model="targetType" class="field__control" :disabled="loading || saving" @change="onTargetTypeChange">
          <option value="endpoint">{{ tt('inferenceOpenAi.targetEndpoint', '推理端点') }}</option>
          <option value="route">{{ tt('inferenceOpenAi.targetRoute', '推理路由') }}</option>
        </select>
      </label>

      <label class="field">
        <span class="field__label">{{ tt('inferenceOpenAi.target', '目标对象') }} *</span>
        <select v-model="targetId" class="field__control" :disabled="loading || saving">
          <option value="">{{ tt('inferenceOpenAi.targetSelect', '选择目标') }}</option>
          <option v-for="item in targetOptions" :key="item.id" :value="item.id">{{ item.label }}</option>
        </select>
        <span class="field__hint">{{ tt('inferenceOpenAi.targetHint', '别名解析到该端点/路由后转发推理请求') }}</span>
      </label>

      <label class="field">
        <span class="field__label">{{ tt('inferenceOpenAi.description', '说明') }}</span>
        <textarea
          v-model="description"
          class="field__control field__textarea"
          rows="3"
          maxlength="512"
          :placeholder="tt('inferenceOpenAi.descriptionPlaceholder', '可选：说明别名用途')"
        />
      </label>

      <label v-if="editing" class="check">
        <input v-model="enabled" type="checkbox" :disabled="saving">
        <span>{{ tt('inferenceOpenAi.enabled', '启用') }}</span>
      </label>
    </div>

    <template #footer>
      <button class="btn" type="button" :disabled="saving" @click="emit('close')">
        {{ tt('common.cancel', '取消') }}
      </button>
      <button class="btn btn--primary" type="button" :disabled="!canSubmit || loading || saving" @click="submit">
        {{ saving ? tt('common.loading', '加载中...') : tt('common.save', '保存') }}
      </button>
    </template>
  </Modal>
</template>

<style scoped>
.form { display: flex; flex-direction: column; gap: var(--space-4); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.field__control:disabled { opacity: 0.65; cursor: not-allowed; }
.field__textarea { height: auto; padding: var(--space-3); resize: vertical; font: inherit; }
.field__hint { color: var(--text-tertiary); font-size: var(--fs-caption); line-height: 1.5; }
.field__error { color: var(--color-danger); font-size: var(--fs-caption); }
.check { display: inline-flex; align-items: center; gap: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); cursor: pointer; }
.btn { display: inline-flex; align-items: center; justify-content: center; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
</style>
