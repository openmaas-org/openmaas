<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * SearchInput 搜索输入框 —— 对照规划文档 §2 各列表页“搜索框”、§8 组件清单
 *
 * 内置 300ms 防抖；清空按钮点击后立即触发更新。Enter 立即触发。
 */
import { onBeforeUnmount, ref, watch } from 'vue'
import { PhMagnifyingGlass, PhX } from '@phosphor-icons/vue'

const props = withDefaults(
  defineProps<{
    modelValue: string
    placeholder?: string
    debounceMs?: number
  }>(),
  { placeholder: '', debounceMs: 300 }
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
}>()

const inner = ref(props.modelValue)
let timer: number | undefined

watch(
  () => props.modelValue,
  (v) => {
    // 外部重置（如“重置筛选”/切换标签）时：取消待触发的防抖，避免旧关键字“复活”
    if (timer) { window.clearTimeout(timer); timer = undefined }
    if (v !== inner.value) inner.value = v
  }
)

/** 防抖后提交。 */
function schedule(value: string): void {
  if (timer) window.clearTimeout(timer)
  timer = window.setTimeout(() => emit('update:modelValue', value), props.debounceMs)
}

/** 立即提交（Enter / 清空）。 */
function flush(value: string): void {
  if (timer) window.clearTimeout(timer)
  emit('update:modelValue', value)
}

function onInput(): void {
  schedule(inner.value)
}

function onClear(): void {
  inner.value = ''
  flush('')
}

onBeforeUnmount(() => {
  if (timer) window.clearTimeout(timer)
})
</script>

<template>
  <div class="search-input">
    <PhMagnifyingGlass :size="16" class="search-input__icon" />
    <input
      v-model="inner"
      class="search-input__field"
      type="text"
      :placeholder="placeholder"
      @input="onInput"
      @keyup.enter="flush(inner)"
    />
    <button
      v-if="inner"
      class="search-input__clear"
      type="button"
      aria-label="clear"
      @click="onClear"
    >
      <PhX :size="14" weight="bold" />
    </button>
  </div>
</template>

<style scoped>
.search-input {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  height: var(--control-height);
  padding: 0 var(--space-2) 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  transition: border-color var(--transition-fast), box-shadow var(--transition-fast);
}
.search-input:focus-within {
  border-color: var(--color-primary);
  box-shadow: 0 0 0 3px var(--focus-ring);
}
.search-input__icon {
  flex: none;
  color: var(--text-tertiary);
}
.search-input__field {
  flex: 1;
  min-width: 120px;
  height: 100%;
  border: none;
  outline: none;
  background: transparent;
  color: var(--text-primary);
  font-size: var(--fs-body);
}
.search-input__field::placeholder {
  color: var(--text-tertiary);
}
.search-input__clear {
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  border: none;
  border-radius: var(--radius-full);
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
  transition: background-color var(--transition-fast);
}
.search-input__clear:hover {
  background: var(--bg-hover);
  color: var(--text-primary);
}
</style>
