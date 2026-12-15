<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 向导步骤条（胶囊式；可点击，前置未完成时禁跳）。 */
import { PhCheckCircle } from '@phosphor-icons/vue'
import type { WizardStep } from '@/stores/trainingWizard'

const props = defineProps<{
  steps: WizardStep[]
  current: number
  /** 已完成步骤 key 集合 */
  done: string[]
}>()
const emit = defineEmits<{ (e: 'select', index: number): void }>()

/** 是否可跳转：目标 ≤ 当前，或其前一步已完成。 */
function canGo(i: number): boolean {
  if (i <= props.current) return true
  return props.done.includes(props.steps[i - 1]?.key)
}
function isDone(key: string): boolean {
  return props.done.includes(key)
}
</script>

<template>
  <nav class="stepper" role="tablist">
    <template v-for="(s, i) in steps" :key="s.key">
      <span v-if="i > 0" class="stepper__bar" :class="{ 'is-done': isDone(steps[i - 1].key) }" aria-hidden="true"></span>
      <button
        class="stepper__item"
        :class="{ 'is-active': i === current, 'is-done': isDone(s.key), 'is-disabled': !canGo(i) }"
        type="button"
        role="tab"
        :aria-selected="i === current"
        :disabled="!canGo(i)"
        @click="canGo(i) && emit('select', i)"
      >
        <span class="stepper__dot">
          <PhCheckCircle v-if="isDone(s.key) && i !== current" :size="15" weight="fill" />
          <template v-else>{{ i + 1 }}</template>
        </span>
        <span class="stepper__label">{{ s.label }}</span>
      </button>
    </template>
  </nav>
</template>

<style scoped>
.stepper {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}
.stepper__item {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  height: 34px;
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--fs-small);
  cursor: pointer;
}
.stepper__item.is-active { border-color: var(--color-primary); color: var(--color-primary); font-weight: var(--fw-medium); }
.stepper__item.is-done { color: var(--color-success); border-color: color-mix(in srgb, var(--color-success) 40%, var(--border)); }
.stepper__item.is-disabled { opacity: 0.55; cursor: not-allowed; }
.stepper__dot {
  display: inline-flex; align-items: center; justify-content: center;
  min-width: 18px; height: 18px; border-radius: var(--radius-full);
  background: var(--bg-muted); font-size: 11px; line-height: 18px;
}
.stepper__item.is-active .stepper__dot { background: var(--color-primary-soft); color: var(--color-primary); }
.stepper__item.is-done .stepper__dot { background: var(--color-success-soft); }
.stepper__bar { width: 18px; height: 1px; background: var(--border); }
.stepper__bar.is-done { background: var(--color-success); }
</style>
