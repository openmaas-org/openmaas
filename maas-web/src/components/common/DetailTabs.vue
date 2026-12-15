<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 详情页 Tab 导航（通用，分段胶囊式）。
 *
 * - 受控 `v-model`；支持图标与徽标；`role=tablist`/`aria-*`；左右方向键切换（循环）。
 * - 分段胶囊：浅底容器 + 激活项实底抬升，激活态可感知；可选吸顶（`sticky`）。
 * - 窄屏横向滚动（激活项自动滚入），宽屏完整展示。
 */
import { nextTick, watch, type Component } from 'vue'

export interface DetailTab {
  key: string
  label: string
  /** 可选图标组件（如 @phosphor-icons/vue） */
  icon?: Component
  /** 徽标数字（0/undefined 不显示） */
  badge?: number | null
}

const props = withDefaults(
  defineProps<{ tabs: DetailTab[]; modelValue: string; sticky?: boolean }>(),
  { sticky: false }
)
const emit = defineEmits<{ (e: 'update:modelValue', value: string): void }>()

function select(key: string): void {
  emit('update:modelValue', key)
}
function move(current: string, delta: number): void {
  const i = props.tabs.findIndex((t) => t.key === current)
  if (i < 0 || props.tabs.length === 0) return
  const next = props.tabs[(i + delta + props.tabs.length) % props.tabs.length]
  emit('update:modelValue', next.key)
}

/** 激活项滚入视口（仅横向滚动 Tab 轨道，避免 scrollIntoView 连带整页滚动）。 */
function scrollActiveIntoView(): void {
  nextTick(() => {
    const el = document.getElementById(`tab-${props.modelValue}`)
    const track = el?.closest('.detail-tabs__track') as HTMLElement | null
    if (!el || !track) return
    const left = el.offsetLeft
    const right = left + el.offsetWidth
    if (left < track.scrollLeft) {
      track.scrollTo({ left, behavior: 'smooth' })
    } else if (right > track.scrollLeft + track.clientWidth) {
      track.scrollTo({ left: right - track.clientWidth, behavior: 'smooth' })
    }
  })
}
watch(() => props.modelValue, scrollActiveIntoView)
</script>

<template>
  <nav class="detail-tabs" :class="{ 'is-sticky': sticky }" role="tablist">
    <div class="detail-tabs__track">
      <button
        v-for="t in tabs"
        :id="`tab-${t.key}`"
        :key="t.key"
        class="detail-tabs__item"
        role="tab"
        type="button"
        :aria-selected="modelValue === t.key"
        :aria-controls="`tabpanel-${t.key}`"
        :tabindex="modelValue === t.key ? 0 : -1"
        :class="{ 'is-active': modelValue === t.key }"
        @click="select(t.key)"
        @keydown.left.prevent="move(t.key, -1)"
        @keydown.right.prevent="move(t.key, 1)"
      >
        <component :is="t.icon" v-if="t.icon" class="detail-tabs__icon" :size="16" aria-hidden="true" />
        <span class="detail-tabs__label">{{ t.label }}</span>
        <span v-if="t.badge" class="detail-tabs__badge">{{ t.badge }}</span>
      </button>
    </div>
  </nav>
</template>

<style scoped>
.detail-tabs {
  margin-bottom: var(--space-4);
}
.detail-tabs.is-sticky {
  position: sticky;
  top: 0;
  z-index: 20;
  background: var(--bg-page);
  padding-block: var(--space-2);
}
.detail-tabs__track {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  max-width: 100%;
  padding: var(--space-1);
  background: var(--bg-muted);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  overflow-x: auto;
  scrollbar-width: none;
}
.detail-tabs__track::-webkit-scrollbar { display: none; }
.detail-tabs__item {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  flex: none;
  height: 34px;
  padding: 0 var(--space-4);
  border: none;
  border-radius: var(--radius-md);
  background: transparent;
  color: var(--text-secondary);
  font-size: var(--fs-body);
  white-space: nowrap;
  cursor: pointer;
  transition: background var(--transition-fast), color var(--transition-fast);
}
.detail-tabs__item:hover { color: var(--text-primary); background: var(--bg-hover); }
.detail-tabs__item:focus-visible { outline: 2px solid var(--focus-ring); outline-offset: 1px; }
.detail-tabs__item.is-active {
  background: var(--bg-surface);
  color: var(--color-primary);
  font-weight: var(--fw-medium);
  box-shadow: var(--shadow-sm);
}
.detail-tabs__icon { display: inline-flex; }
.detail-tabs__badge {
  min-width: 18px;
  height: 18px;
  padding: 0 6px;
  border-radius: var(--radius-full);
  background: var(--color-warning);
  color: var(--color-text-inverse);
  font-size: 11px;
  line-height: 18px;
  text-align: center;
  font-weight: var(--fw-medium);
}
.detail-tabs__item.is-active .detail-tabs__badge { background: var(--color-primary); }

@media (max-width: 720px) {
  .detail-tabs__track { display: flex; width: 100%; }
}
</style>
