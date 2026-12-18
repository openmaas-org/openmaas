<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 租户级推理 API Key 创建对话框。
 *
 * 默认不限制模型；关闭“全部模型”后可从当前启用的模型别名中多选。
 */
import { computed, ref, watch } from 'vue'
import { Modal } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { createInferenceTenantApiKey, type InferenceModelAlias, type InferenceTenantApiKey } from '@/api/inferenceOpenAi'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  visible: boolean
  aliases: InferenceModelAlias[]
}>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'success', key: InferenceTenantApiKey): void
}>()

const toast = useToast()
const name = ref('')
const unrestricted = ref(true)
const selectedModels = ref<string[]>([])
const expiresAtLocal = ref('')
const saving = ref(false)

const enabledAliases = computed(() => props.aliases.filter((alias) => alias.enabled))
const canSubmit = computed(() => !!name.value.trim()
  && (unrestricted.value || selectedModels.value.length > 0))

watch(
  () => props.visible,
  (open) => {
    if (!open) return
    name.value = ''
    unrestricted.value = true
    selectedModels.value = []
    expiresAtLocal.value = ''
  }
)

/** 提交创建。 */
async function submit(): Promise<void> {
  if (!canSubmit.value) return
  saving.value = true
  try {
    const key = await createInferenceTenantApiKey({
      name: name.value.trim(),
      allowedModels: unrestricted.value ? undefined : selectedModels.value,
      expiresAt: expiresAtLocal.value ? new Date(expiresAtLocal.value).toISOString() : undefined
    })
    toast.success(tt('inferenceOpenAi.keyCreated', 'API Key 已创建'))
    emit('success', key)
    emit('close')
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <Modal :visible="visible" :title="tt('inferenceOpenAi.keyCreate', '创建推理 API Key')" size="md" @close="emit('close')">
    <div class="form">
      <label class="field">
        <span class="field__label">{{ tt('inferenceOpenAi.keyName', '名称') }} *</span>
        <input
          v-model="name"
          class="field__control"
          maxlength="128"
          :placeholder="tt('inferenceOpenAi.keyNamePlaceholder', '例如 业务系统生产 Key')"
        >
      </label>

      <div class="field">
        <span class="field__label">{{ tt('inferenceOpenAi.keyAllowedModels', '允许模型') }}</span>
        <label class="check">
          <input v-model="unrestricted" type="checkbox" :disabled="saving">
          <span>{{ tt('inferenceOpenAi.keyAllModels', '全部模型') }}</span>
        </label>
        <span class="field__hint">{{ tt('inferenceOpenAi.keyAllModelsHint', '不限制可访问的模型别名') }}</span>
        <div v-if="!unrestricted" class="models">
          <p v-if="!enabledAliases.length" class="field__hint">
            {{ tt('inferenceOpenAi.keyNoAliases', '暂无可选模型别名，请先创建模型别名或选择全部模型') }}
          </p>
          <label v-for="alias in enabledAliases" :key="alias.id" class="model-option">
            <input v-model="selectedModels" type="checkbox" :value="alias.alias" :disabled="saving">
            <span class="model-name">{{ alias.alias }}</span>
            <span class="model-target">{{ alias.targetType }}</span>
          </label>
        </div>
      </div>

      <label class="field">
        <span class="field__label">{{ tt('inferenceOpenAi.keyExpiresAt', '过期时间') }}</span>
        <input v-model="expiresAtLocal" class="field__control" type="datetime-local" :disabled="saving">
        <span class="field__hint">{{ tt('inferenceOpenAi.keyExpiresHint', '留空表示永不过期') }}</span>
      </label>
    </div>

    <template #footer>
      <button class="btn" type="button" :disabled="saving" @click="emit('close')">
        {{ tt('common.cancel', '取消') }}
      </button>
      <button class="btn btn--primary" type="button" :disabled="!canSubmit || saving" @click="submit">
        {{ saving ? tt('common.loading', '加载中...') : tt('common.create', '新建') }}
      </button>
    </template>
  </Modal>
</template>

<style scoped>
.form { display: flex; flex-direction: column; gap: var(--space-4); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.field__hint { color: var(--text-tertiary); font-size: var(--fs-caption); line-height: 1.5; }
.check { display: inline-flex; align-items: center; gap: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); cursor: pointer; }
.models { display: flex; flex-direction: column; gap: var(--space-2); margin-top: var(--space-2); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-subtle); max-height: 220px; overflow: auto; }
.model-option { display: flex; align-items: center; gap: var(--space-2); font-size: var(--fs-small); cursor: pointer; }
.model-name { flex: 1; min-width: 0; overflow-wrap: anywhere; color: var(--text-primary); }
.model-target { color: var(--text-tertiary); font-size: var(--fs-caption); }
.btn { display: inline-flex; align-items: center; justify-content: center; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
</style>
