<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** FormSection 折叠分组：统一创建/编辑表单的分组标题样式与行为。 */
import { PhCaretRight } from '@phosphor-icons/vue'
import { ref, watch } from 'vue'

const props = withDefaults(defineProps<{ title: string; open?: boolean }>(), { open: false })
const emit = defineEmits<{ (e: 'update:open', v: boolean): void }>()

const el = ref<HTMLDetailsElement | null>(null)

/** 用户展开/折叠时同步（v-model:open）。 */
function onToggle(e: Event): void {
  emit('update:open', (e.target as HTMLDetailsElement).open)
}

/** 外部 open 变化时强制同步 DOM，避免与手动切换状态失步。 */
watch(() => props.open, (v) => {
  if (el.value && el.value.open !== v) el.value.open = v
})
</script>

<template>
  <details ref="el" class="form-section" :open="open" @toggle="onToggle">
    <summary class="form-section__summary">
      <PhCaretRight :size="13" class="form-section__chevron" />
      {{ title }}
    </summary>
    <div class="form-section__body">
      <slot />
    </div>
  </details>
</template>

<style scoped>
.form-section {
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  margin-bottom: var(--space-2);
}
.form-section__summary {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: var(--space-2) var(--space-3);
  cursor: pointer;
  list-style: none;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--text-primary);
}
.form-section__summary::-webkit-details-marker {
  display: none;
}
.form-section__chevron {
  transition: transform 0.15s ease;
}
.form-section[open] .form-section__chevron {
  transform: rotate(90deg);
}
.form-section__body {
  padding: 0 var(--space-3) var(--space-3);
}
</style>
