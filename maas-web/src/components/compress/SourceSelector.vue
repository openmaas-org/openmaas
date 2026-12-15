<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 共享源选择器：源制品/基模二选一，支持名称过滤。 */
import { computed, ref } from 'vue'
import type { Artifact } from '@/api/artifacts'
import type { BaseModel } from '@/api/types'
import { tt } from '@/utils/i18nText'

export interface SourceValue {
  type: 'artifact' | 'model'
  artifactId: string
  modelId: string
}

const props = defineProps<{
  modelValue: SourceValue
  artifacts: Artifact[]
  baseModels: BaseModel[]
  loading?: boolean
  compact?: boolean
}>()
const emit = defineEmits<{ (e: 'update:modelValue', value: SourceValue): void }>()

const search = ref('')
const options = computed(() => props.modelValue.type === 'artifact' ? props.artifacts : props.baseModels)
const filtered = computed(() => {
  const q = search.value.trim().toLowerCase()
  if (!q) return options.value
  return options.value.filter((item) => item.name?.toLowerCase().includes(q))
})

function switchType(type: 'artifact' | 'model'): void {
  emit('update:modelValue', { type, artifactId: '', modelId: '' })
}

function select(id: string): void {
  emit('update:modelValue', props.modelValue.type === 'artifact'
    ? { type: 'artifact', artifactId: id, modelId: '' }
    : { type: 'model', artifactId: '', modelId: id })
}
</script>

<template>
  <div class="source-selector" :class="{ 'is-compact': compact }">
    <div class="source-selector__tabs">
      <button type="button" :class="{ 'is-active': modelValue.type === 'artifact' }" @click="switchType('artifact')">
        {{ tt('compressPlanWizard.sourceArtifact', '源制品') }}
      </button>
      <button type="button" :class="{ 'is-active': modelValue.type === 'model' }" @click="switchType('model')">
        {{ tt('compressPlanWizard.sourceModel', '基模') }}
      </button>
    </div>
    <input v-model="search" class="source-selector__search" :placeholder="tt('compressSource.search', '搜索名称')">
    <select class="source-selector__select" :disabled="loading"
      :value="modelValue.type === 'artifact' ? modelValue.artifactId : modelValue.modelId"
      @change="select(($event.target as HTMLSelectElement).value)">
      <option value="">{{ loading ? '…' : tt('compressSource.select', '请选择源') }}</option>
      <option v-for="item in filtered" :key="item.id" :value="String(item.id)">{{ item.name }}</option>
    </select>
  </div>
</template>

<style scoped>
.source-selector { display: flex; flex-direction: column; gap: 6px; }
.source-selector__tabs { display: inline-flex; gap: 2px; padding: 2px; border: 1px solid var(--border); border-radius: var(--radius-md); width: fit-content; }
.source-selector__tabs button { border: 0; background: transparent; padding: 3px 8px; border-radius: var(--radius-sm); color: var(--text-secondary); cursor: pointer; }
.source-selector__tabs button.is-active { background: var(--bg-surface); color: var(--color-primary); box-shadow: var(--shadow-sm); }
.source-selector__search, .source-selector__select { height: var(--control-height); padding: 0 8px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.source-selector.is-compact .source-selector__search { height: 28px; }
</style>
