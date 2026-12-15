<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * StatusChip 语义状态标签（浅底 + 图标 + 文本）。
 *
 * - 语义色彩统一走设计令牌（success/warning/danger/info/primary/neutral/accent）。
 * - 默认 `soft`（浅底彩字，专业不刺眼）；`solid` 用于强强调；`plain` 仅彩色文字。
 * - 可选 `icon`（@phosphor-icons/vue）；`title` 提供完整说明气泡。
 */
import type { Component } from 'vue'

export type ChipTone =
  | 'neutral'
  | 'primary'
  | 'success'
  | 'warning'
  | 'danger'
  | 'info'
  | 'accent'

withDefaults(
  defineProps<{
    label: string
    tone?: ChipTone
    icon?: Component
    /** soft=浅底彩字（默认）；solid=实底反白；plain=仅彩字 */
    variant?: 'soft' | 'solid' | 'plain'
    title?: string
  }>(),
  { tone: 'neutral', variant: 'soft' }
)
</script>

<template>
  <span class="status-chip" :class="[`tone-${tone}`, `chip--${variant}`]" :title="title || undefined">
    <component :is="icon" v-if="icon" class="status-chip__icon" :size="13" aria-hidden="true" />
    <span class="status-chip__label">{{ label }}</span>
  </span>
</template>

<style scoped>
.status-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 0 8px;
  height: 20px;
  border-radius: var(--radius-full);
  border: 1px solid transparent;
  font-size: var(--fs-small);
  line-height: 18px;
  white-space: nowrap;
}
.status-chip__icon { display: inline-flex; }
.status-chip__label { display: inline; }

/* soft：浅底彩字 */
.chip--soft.tone-neutral { background: var(--color-neutral-soft); color: var(--color-neutral); }
.chip--soft.tone-primary { background: var(--color-primary-soft); color: var(--color-primary); }
.chip--soft.tone-success { background: var(--color-success-soft); color: var(--color-success); }
.chip--soft.tone-warning { background: var(--color-warning-soft); color: var(--color-warning); }
.chip--soft.tone-danger { background: var(--color-danger-soft); color: var(--color-danger); }
.chip--soft.tone-info { background: var(--color-info-soft); color: var(--color-info); }
.chip--soft.tone-accent { background: var(--color-accent-soft); color: var(--color-accent); }

/* solid：实底反白 */
.chip--solid { color: var(--color-text-inverse); }
.chip--solid.tone-neutral { background: var(--color-neutral); }
.chip--solid.tone-primary { background: var(--color-primary); }
.chip--solid.tone-success { background: var(--color-success); }
.chip--solid.tone-warning { background: var(--color-warning); }
.chip--solid.tone-danger { background: var(--color-danger); }
.chip--solid.tone-info { background: var(--color-info); }
.chip--solid.tone-accent { background: var(--color-accent); }

/* plain：仅彩字 */
.chip--plain { background: transparent; padding: 0 2px; }
.chip--plain.tone-neutral { color: var(--color-neutral); }
.chip--plain.tone-primary { color: var(--color-primary); }
.chip--plain.tone-success { color: var(--color-success); }
.chip--plain.tone-warning { color: var(--color-warning); }
.chip--plain.tone-danger { color: var(--color-danger); }
.chip--plain.tone-info { color: var(--color-info); }
.chip--plain.tone-accent { color: var(--color-accent); }
</style>
