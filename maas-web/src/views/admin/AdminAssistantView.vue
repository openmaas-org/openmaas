<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AdminAssistantView 助手模型配置（代理 assistant-service）+ 连通性测试。
 */
import { onMounted, ref } from 'vue'
import {
  getAdminAssistantConfig, testAdminAssistantConfig, updateAdminAssistantConfig
} from '@/api/admin'
import { useToast } from '@/composables/useToast'
import { isPlatformAdmin } from '@/utils/authRole'
import { tt } from '@/utils/i18nText'

const toast = useToast()
const tenantId = ref('0')
const baseUrl = ref('')
const apiKey = ref('')
const model = ref('')
const temperature = ref(0.7)
const maxTokens = ref(2048)
const masked = ref('')
const source = ref('')
const secretConfigured = ref(true)
const loading = ref(false)
const saving = ref(false)
const testing = ref(false)

async function load(): Promise<void> {
  loading.value = true
  try {
    const cfg = await getAdminAssistantConfig(tenantId.value)
    baseUrl.value = cfg.baseUrl
    model.value = cfg.model
    temperature.value = cfg.temperature ?? 0.7
    maxTokens.value = cfg.maxTokens ?? 2048
    masked.value = cfg.apiKeyMasked
    source.value = cfg.source
    secretConfigured.value = cfg.secretConfigured !== false
    apiKey.value = ''
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

async function save(): Promise<void> {
  saving.value = true
  try {
    await updateAdminAssistantConfig(tenantId.value, {
      baseUrl: baseUrl.value.trim(),
      apiKey: apiKey.value.trim() || undefined,
      model: model.value.trim(),
      temperature: temperature.value,
      maxTokens: maxTokens.value
    })
    toast.success(tt('admin.assistant.saved', '已保存'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}

async function test(): Promise<void> {
  testing.value = true
  try {
    const res = await testAdminAssistantConfig(tenantId.value)
    if (res.ok) {
      toast.success(`${tt('admin.assistant.testOk', '连通正常')} · ${res.model} · ${res.latencyMs}ms`)
    } else {
      toast.error(`${tt('admin.assistant.testFail', '连通失败')}: ${res.message ?? ''}`)
    }
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    testing.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="form">
    <label v-if="isPlatformAdmin()" class="field">
      <span>{{ tt('admin.assistant.tenantId', '租户 ID') }}</span>
      <input v-model="tenantId" class="control" @change="load" />
    </label>
    <p class="hint">{{ tt('admin.assistant.source', '来源') }}: {{ source || '—' }} · {{ masked || '—' }}</p>
    <p v-if="!secretConfigured" class="warn">
      {{ tt('assistant.settings.secretMissing', '未配置加密密钥（MAAS_ASSISTANT_SECRET），无法保存 API Key；请在部署环境配置后重启 assistant-service。') }}
    </p>
    <label class="field"><span>{{ tt('admin.assistant.baseUrl', 'API Base URL') }}</span><input v-model="baseUrl" class="control" /></label>
    <label class="field"><span>{{ tt('admin.assistant.apiKey', 'API Key') }}</span><input v-model="apiKey" type="password" class="control" :placeholder="masked" /></label>
    <label class="field"><span>{{ tt('admin.assistant.model', '模型') }}</span><input v-model="model" class="control" /></label>
    <div class="grid2">
      <label class="field"><span>{{ tt('admin.assistant.temperature', '温度') }}</span><input v-model.number="temperature" type="number" step="0.1" min="0" max="2" class="control" /></label>
      <label class="field"><span>{{ tt('admin.assistant.maxTokens', '最大 Token 数') }}</span><input v-model.number="maxTokens" type="number" min="1" class="control" /></label>
    </div>
    <div class="actions">
      <button class="btn" type="button" :disabled="testing" @click="test">{{ tt('admin.assistant.test', '连通性测试') }}</button>
      <button class="btn btn--primary" type="button" :disabled="saving || loading" @click="save">{{ tt('common.save', '保存') }}</button>
    </div>
  </div>
</template>

<style scoped>
.form { display: flex; flex-direction: column; gap: var(--space-4); max-width: 520px; }
.field { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-4); }
.hint { margin: 0; font-size: var(--fs-caption); color: var(--text-tertiary); }
.warn { margin: 0; padding: var(--space-2); border-radius: var(--radius-sm); background: rgba(234, 179, 8, 0.12); color: var(--color-warning); font-size: var(--fs-caption); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.actions { display: flex; gap: var(--space-3); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
</style>
