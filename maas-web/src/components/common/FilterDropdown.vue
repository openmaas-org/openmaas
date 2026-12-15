<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * FilterDropdown 筛选下拉 —— 对照规划文档 §2 各列表页筛选器、§8 组件清单
 *
 * 触发按钮显示当前选中项 label；点击展开浮层，选中后 emit 并关闭；点击外部关闭。
 */
import { computed, onBeforeUnmount, ref, watch, type Component } from 'vue'
import { PhCaretDown, PhCheck } from '@phosphor-icons/vue'

type OptionValue = string | number | null

const props = withDefaults(
  defineProps<{
    options: Array<{ label: string; value: OptionValue; description?: string; meta?: string; disabled?: boolean; icon?: Component; tone?: string; group?: string }>
    modelValue: OptionValue
    label?: string
    placeholder?: string
  }>(),
  { label: '', placeholder: '全部' }
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: OptionValue): void
}>()

const open = ref(false)
const root = ref<HTMLElement | null>(null)

const currentOption = computed(() => props.options.find((o) => o.value === props.modelValue))
const currentLabel = computed(() => currentOption.value?.label || props.placeholder)

function toggle(): void {
  open.value = !open.value
}

function showGroup(index: number): boolean {
  const option = props.options[index]
  return Boolean(option?.group) && (index === 0 || props.options[index - 1]?.group !== option.group)
}

function select(value: OptionValue): void {
  emit('update:modelValue', value)
  open.value = false
}

function onDocumentClick(e: MouseEvent): void {
  if (root.value && !root.value.contains(e.target as Node)) open.value = false
}

watch(open, (isOpen) => {
  if (isOpen) document.addEventListener('mousedown', onDocumentClick)
  else document.removeEventListener('mousedown', onDocumentClick)
})

onBeforeUnmount(() => document.removeEventListener('mousedown', onDocumentClick))
</script>

<template>
  <div ref="root" class="filter-dropdown">
    <span v-if="label" class="filter-dropdown__label">{{ label }}</span>
    <button type="button" class="filter-dropdown__trigger" :aria-expanded="open" @click="toggle">
      <span class="filter-dropdown__value">
        <component v-if="currentOption?.icon" :is="currentOption.icon" :size="14" class="filter-dropdown__icon" />
        {{ currentLabel }}
      </span>
      <PhCaretDown :size="14" class="filter-dropdown__caret" :class="{ 'is-open': open }" />
    </button>
    <ul v-if="open" class="filter-dropdown__panel" role="listbox">
      <template v-for="(option, index) in options" :key="String(option.value)">
        <li v-if="showGroup(index)" class="filter-dropdown__group" role="presentation">{{ option.group }}</li>
        <li
        class="filter-dropdown__option"
        :class="{ 'is-active': option.value === modelValue, 'is-disabled': option.disabled,
          [`is-tone-${option.tone}`]: option.tone }"
        role="option"
        :aria-disabled="option.disabled ? 'true' : undefined"
        @click="!option.disabled && select(option.value)"
      >
        <span class="filter-dropdown__text">
          <span class="filter-dropdown__label">
            <component v-if="option.icon" :is="option.icon" :size="14" class="filter-dropdown__icon" />
            {{ option.label }}
          </span>
          <span v-if="option.description" class="filter-dropdown__description">{{ option.description }}</span>
          <span v-if="option.meta" class="filter-dropdown__meta">{{ option.meta }}</span>
        </span>
        <PhCheck v-if="option.value === modelValue" :size="14" weight="bold" />
        </li>
      </template>
    </ul>
  </div>
</template>

<style scoped>
.filter-dropdown {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
}
.filter-dropdown__label {
  color: var(--text-secondary);
  font-size: var(--fs-body);
}
.filter-dropdown__trigger {
  display: inline-flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  min-width: 120px;
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-body);
  cursor: pointer;
  transition: border-color var(--transition-fast);
}
.filter-dropdown__trigger:hover {
  border-color: var(--border-strong);
}
.filter-dropdown__caret {
  color: var(--text-tertiary);
  transition: transform var(--transition-fast);
}
.filter-dropdown__caret.is-open {
  transform: rotate(180deg);
}
.filter-dropdown__panel {
  position: absolute;
  top: calc(100% + var(--space-1));
  inset-inline-start: 0;
  z-index: 20;
  min-width: 160px;
  margin: 0;
  padding: var(--space-1);
  list-style: none;
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-md);
}
.filter-dropdown__option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  font-size: var(--fs-body);
  color: var(--text-primary);
  cursor: pointer;
}
.filter-dropdown__option:hover {
  background: var(--bg-hover);
}
.filter-dropdown__group {
  padding: var(--space-2) var(--space-3) var(--space-1);
  color: var(--text-tertiary);
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.03em;
  text-transform: uppercase;
  pointer-events: none;
}
.filter-dropdown__option.is-active {
  color: var(--color-primary);
  background: var(--color-primary-soft);
}
.filter-dropdown__option.is-disabled {
  opacity: 0.55;
  cursor: not-allowed;
}
.filter-dropdown__text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.filter-dropdown__description,
.filter-dropdown__meta {
  color: var(--text-secondary);
  font-size: var(--fs-small);
  line-height: 1.3;
}
.filter-dropdown__meta {
  color: var(--text-tertiary);
  font-family: var(--font-mono, monospace);
  font-size: 11px;
}
.filter-dropdown__panel {
  max-height: min(420px, 60vh);
  overflow: auto;
}
.filter-dropdown__icon {
  flex: none;
  color: var(--text-secondary);
}
.filter-dropdown__option.is-tone-success .filter-dropdown__icon { color: var(--color-success); }
.filter-dropdown__option.is-tone-warning .filter-dropdown__icon { color: var(--color-warning); }
.filter-dropdown__option.is-tone-danger .filter-dropdown__icon { color: var(--color-danger); }
.filter-dropdown__option.is-tone-info .filter-dropdown__icon { color: var(--color-info); }
.filter-dropdown__option.is-tone-primary .filter-dropdown__icon { color: var(--color-primary); }
</style>
