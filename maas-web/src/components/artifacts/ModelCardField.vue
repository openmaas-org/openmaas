<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
import { computed } from 'vue'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  modelValue?: string
  label: string
  hint: string
  points: string[]
  example: string
  required?: boolean
  textarea?: boolean
  error?: string
  exampleActive?: boolean
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
  (e: 'fill-example'): void
}>()

const value = computed({
  get: () => props.modelValue || '',
  set: (next: string) => emit('update:modelValue', next)
})
</script>

<template>
  <label class="field" :class="{ 'field--full': textarea, 'field--error': error }">
    <span class="field__head">
      <span class="field__label">
        {{ label }}
        <em v-if="required" class="field__required" aria-hidden="true">*</em>
        <em v-else class="field__optional">{{ tt('modelCard.optional', '可选') }}</em>
      </span>
      <button class="field__example-btn" type="button" @click.prevent="emit('fill-example')">
        {{ tt('modelCard.fillExample', '填入示例') }}
      </button>
    </span>
    <span class="field__hint">{{ hint }}</span>
    <details class="field__guide">
      <summary>{{ tt('modelCard.fieldGuide', '填写要点与示例') }}</summary>
      <ul>
        <li v-for="point in points" :key="point">{{ point }}</li>
      </ul>
      <blockquote>{{ example }}</blockquote>
    </details>
    <slot v-if="$slots.default" />
    <textarea v-else-if="textarea" v-model="value" class="control" rows="2" />
    <input v-else v-model="value" class="control" type="text" />
    <span v-if="exampleActive" class="field__warn">
      {{ tt('modelCard.exampleActive', '当前为示例内容，请替换为真实信息') }}
    </span>
    <span v-if="error" class="field__error">{{ error }}</span>
  </label>
</template>

<style scoped>
.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.field--full { grid-column: 1 / -1; }
.field__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}
.field__label { color: var(--text-primary); font-weight: 600; }
.field__required { color: var(--color-danger); font-style: normal; }
.field__optional { color: var(--text-tertiary); font-size: 10px; font-style: normal; font-weight: 400; }
.field__example-btn {
  border: none;
  background: none;
  padding: 0;
  color: var(--color-primary);
  cursor: pointer;
  font-size: var(--fs-small);
}
.field__hint { color: var(--text-tertiary); line-height: 1.5; }
.field__guide {
  color: var(--text-secondary);
  background: var(--bg-hover);
  border-radius: var(--radius-sm);
  padding: 6px 8px;
}
.field__guide summary { cursor: pointer; color: var(--text-primary); }
.field__guide ul { margin: 6px 0; padding-left: 18px; }
.field__guide blockquote {
  margin: 6px 0 0;
  padding-left: 8px;
  border-left: 2px solid var(--color-primary);
  color: var(--text-secondary);
  line-height: 1.5;
}
.field__warn { color: var(--color-warning); }
.field__error { color: var(--color-danger); }
.field--error .control { border-color: var(--color-danger); }
</style>
