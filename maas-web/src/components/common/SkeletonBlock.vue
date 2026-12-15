<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 骨架屏占位块：加载中展示，避免空白与布局跳动。 */
withDefaults(
  defineProps<{
    /** 行数 */
    lines?: number
    /** 单行高度（CSS 值） */
    height?: string
    /** 是否显示为卡片容器（无边框内边距） */
    bare?: boolean
  }>(),
  { lines: 3, height: '14px', bare: false }
)
</script>

<template>
  <div class="skeleton-block" :class="{ 'is-bare': bare }" aria-busy="true" aria-live="polite">
    <span
      v-for="i in Math.max(1, lines)"
      :key="i"
      class="skeleton-block__line"
      :style="{ height, width: i === lines ? '60%' : '100%' }"
    />
  </div>
</template>

<style scoped>
.skeleton-block { display: flex; flex-direction: column; gap: var(--space-2); }
.skeleton-block:not(.is-bare) { padding: var(--space-3) 0; }
.skeleton-block__line {
  display: block;
  border-radius: var(--radius-sm);
  background: var(--bg-skeleton, #e5e7eb);
  animation: skeleton-pulse 1.4s ease-in-out infinite;
}
@keyframes skeleton-pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.55; }
}
@media (prefers-reduced-motion: reduce) {
  .skeleton-block__line { animation: none; }
}
</style>
