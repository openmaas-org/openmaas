<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 标签输入：回车/逗号生成标签，可删除，支持常用建议。 */
import { ref } from 'vue'
import { PhX } from '@phosphor-icons/vue'

const props = withDefaults(defineProps<{
  modelValue: string[]
  suggestions?: string[]
  placeholder?: string
}>(), { suggestions: () => [], placeholder: '' })
const emit = defineEmits<{ (e: 'update:modelValue', v: string[]): void }>()

const input = ref('')

function add(tag: string): void {
  const v = tag.trim()
  if (!v || props.modelValue.includes(v)) { input.value = ''; return }
  emit('update:modelValue', [...props.modelValue, v])
  input.value = ''
}
function remove(tag: string): void {
  emit('update:modelValue', props.modelValue.filter((t) => t !== tag))
}
function onKeydown(e: KeyboardEvent): void {
  if (e.key === 'Enter' || e.key === ',') { e.preventDefault(); add(input.value) }
  else if (e.key === 'Backspace' && !input.value && props.modelValue.length) {
    remove(props.modelValue[props.modelValue.length - 1])
  }
}
const remaining = () => props.suggestions.filter((s) => !props.modelValue.includes(s)).slice(0, 8)
</script>

<template>
  <div class="tag-input">
    <span v-for="t in modelValue" :key="t" class="tag-input__chip">
      {{ t }}<button type="button" @click="remove(t)"><PhX :size="11" weight="bold" /></button>
    </span>
    <input v-model="input" class="tag-input__field" :placeholder="placeholder" @keydown="onKeydown" @blur="add(input)" />
    <div v-if="remaining().length" class="tag-input__suggest">
      <button v-for="s in remaining()" :key="s" type="button" @click="add(s)">+ {{ s }}</button>
    </div>
  </div>
</template>

<style scoped>
.tag-input { display: flex; flex-wrap: wrap; gap: 4px; align-items: center; padding: 4px var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); min-height: var(--control-height); }
.tag-input__chip { display: inline-flex; align-items: center; gap: 2px; padding: 1px 6px; border-radius: 999px; background: var(--bg-subtle, var(--border)); font-size: var(--fs-small); }
.tag-input__chip button { border: none; background: none; cursor: pointer; color: var(--text-secondary); display: inline-flex; }
.tag-input__field { flex: 1; min-width: 80px; border: none; outline: none; background: transparent; color: var(--text-primary); font-size: var(--fs-body); }
.tag-input__suggest { flex-basis: 100%; display: flex; flex-wrap: wrap; gap: 4px; margin-top: 2px; }
.tag-input__suggest button { border: 1px dashed var(--border); background: none; border-radius: 999px; padding: 0 6px; font-size: var(--fs-small); color: var(--text-secondary); cursor: pointer; }
.tag-input__suggest button:hover { color: var(--color-primary); border-color: var(--color-primary); }
</style>
