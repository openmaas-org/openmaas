<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 流水线共享资源选择器：统一标签、占位、状态提示与空态。 */
import { computed } from 'vue'

/** 选项。 */
export interface ResourceOption {
  id: string
  label: string
  hint?: string
}

const props = defineProps<{
  modelValue: string
  label: string
  placeholder: string
  options: ResourceOption[]
  hint?: string
  disabled?: boolean
}>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()

const selected = computed(() => props.options.find((item) => item.id === props.modelValue))

/** 更新选择。 */
function onChange(event: Event): void {
  emit('update:modelValue', (event.target as HTMLSelectElement).value)
}
</script>

<template>
  <label class="field">
    <span class="field__label">{{ label }}</span>
    <select class="field__control" :value="modelValue" :disabled="disabled" @change="onChange">
      <option value="">{{ placeholder }}</option>
      <option v-for="item in options" :key="item.id" :value="item.id">{{ item.label }}</option>
    </select>
    <small v-if="selected?.hint || hint" class="field__hint">{{ selected?.hint || hint }}</small>
  </label>
</template>

<style scoped>
.field { display: flex; flex-direction: column; gap: var(--space-1); min-width: 0; }
.field__label { color: var(--text-secondary); font-size: var(--fs-small); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.field__hint { color: var(--text-secondary); font-size: var(--fs-caption); }
</style>
