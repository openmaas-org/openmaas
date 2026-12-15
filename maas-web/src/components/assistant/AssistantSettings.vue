<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AssistantSettings 智伴模型配置弹窗（OpenAI 兼容）。
 *
 * 读取生效配置并保存到当前租户（tenant=0 即系统默认）；API Key 只回掩码，留空表示不修改。
 */
import { onMounted, ref } from 'vue'
import { PhX } from '@phosphor-icons/vue'
import { getModelConfig, updateModelConfig, type AssistantModelConfig } from '@/api/assistant'
import { useToast } from '@/composables/useToast'
import { getTenant } from '@/utils/token'
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{ embedded?: boolean }>(), { embedded: false })
const emit = defineEmits<{ (e: 'close'): void; (e: 'saved'): void }>()

const toast = useToast()
const loading = ref(true)
const saving = ref(false)
const config = ref<AssistantModelConfig | null>(null)

const baseUrl = ref('')
const apiKey = ref('')
const model = ref('')
const temperature = ref(0.7)
const maxTokens = ref(2048)

const isSystemScope = getTenant() === '0'

/** 加载生效配置。 */
async function load(): Promise<void> {
  loading.value = true
  try {
    const cfg = await getModelConfig()
    config.value = cfg
    baseUrl.value = cfg.baseUrl
    model.value = cfg.model
    temperature.value = cfg.temperature ?? 0.7
    maxTokens.value = cfg.maxTokens ?? 2048
    apiKey.value = ''
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

onMounted(load)

async function save(): Promise<void> {
  if (!baseUrl.value.trim() || !model.value.trim()) {
    toast.error(tt('assistant.settings.required', '请填写 Base URL 与模型'))
    return
  }
  saving.value = true
  try {
    const cfg = await updateModelConfig({
      baseUrl: baseUrl.value.trim(),
      apiKey: apiKey.value.trim() || undefined,
      model: model.value.trim(),
      temperature: Math.min(2, Math.max(0, temperature.value)),
      maxTokens: Math.max(1, Math.floor(maxTokens.value))
    })
    config.value = cfg
    apiKey.value = ''
    toast.success(tt('assistant.settings.saved', '已保存'))
    emit('saved')
    emit('close')
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div class="settings" :class="{ 'settings--embedded': props.embedded }">
    <header class="settings__header">
      <h4 class="settings__title">{{ tt('assistant.settings.title', '模型配置') }}</h4>
      <span class="settings__scope">
        {{ isSystemScope ? tt('assistant.settings.scopeSystem', '系统默认') : tt('assistant.settings.scopeTenant', '租户覆盖') }}
      </span>
      <button v-if="!props.embedded" class="settings__close" type="button" @click="emit('close')">
        <PhX :size="14" weight="bold" />
      </button>
    </header>

    <div class="settings__body">
      <p v-if="loading" class="muted">{{ tt('assistant.loading', '加载中...') }}</p>
      <template v-else>
        <p v-if="config && config.secretConfigured === false" class="warn">
          {{ tt('assistant.settings.secretMissing', '未配置加密密钥（MAAS_ASSISTANT_SECRET），无法保存 API Key；请在部署环境配置后重启 assistant-service。') }}
        </p>
        <label class="field">
          <span class="field__label">{{ tt('assistant.settings.baseUrl', 'API Base URL') }}</span>
          <input v-model="baseUrl" class="field__control" placeholder="https://api.deepseek.com/v1" />
        </label>
        <label class="field">
          <span class="field__label">{{ tt('assistant.settings.apiKey', 'API Key') }}</span>
          <input
            v-model="apiKey"
            class="field__control"
            type="password"
            :placeholder="config?.hasApiKey ? config.apiKeyMasked : ''"
          />
        </label>
        <label class="field">
          <span class="field__label">{{ tt('assistant.settings.model', '模型') }}</span>
          <input v-model="model" class="field__control" placeholder="deepseek-chat" />
        </label>
        <div class="grid2">
          <label class="field">
            <span class="field__label">{{ tt('assistant.settings.temperature', '温度') }}</span>
            <input v-model.number="temperature" class="field__control" type="number" min="0" max="2" step="0.1" />
          </label>
          <label class="field">
            <span class="field__label">{{ tt('assistant.settings.maxTokens', '最大 Token 数') }}</span>
            <input v-model.number="maxTokens" class="field__control" type="number" min="1" />
          </label>
        </div>
      </template>
    </div>

    <footer class="settings__footer">
      <button v-if="!props.embedded" class="btn" type="button" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
      <button class="btn btn--primary" type="button" :disabled="loading || saving" @click="save">
        {{ saving ? tt('assistant.loading', '加载中...') : tt('assistant.settings.save', '保存') }}
      </button>
    </footer>
  </div>
</template>

<style scoped>
.settings {
  display: flex;
  flex-direction: column;
  border-top: 1px solid var(--border);
  background: var(--bg-elevated);
}
.settings--embedded {
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
}
.settings--embedded .settings__body {
  max-height: none;
}
.settings__header {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
}
.settings__title {
  margin: 0;
  font-size: var(--fs-small);
  font-weight: var(--fw-semibold);
}
.settings__scope {
  font-size: var(--fs-caption);
  color: var(--color-primary);
  border: 1px solid var(--color-primary);
  border-radius: var(--radius-sm);
  padding: 0 4px;
}
.settings__close {
  margin-left: auto;
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
}
.settings__body {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0 var(--space-3) var(--space-2);
  max-height: 320px;
  overflow-y: auto;
}
.grid2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-2);
}
.field {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.field__label {
  font-size: var(--fs-caption);
  color: var(--text-secondary);
}
.field__control {
  height: var(--control-height);
  padding: 0 var(--space-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-small);
}
.settings__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-top: 1px solid var(--border);
}
.btn {
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-small);
  cursor: pointer;
}
.btn--primary {
  background: var(--color-primary);
  border-color: var(--color-primary);
  color: var(--color-text-inverse);
}
.btn--primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.muted {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.warn {
  margin: 0;
  padding: var(--space-2);
  border-radius: var(--radius-sm);
  background: var(--color-warning-soft, rgba(234, 179, 8, 0.12));
  color: var(--color-warning);
  font-size: var(--fs-caption);
}
</style>
