<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * Timeline 时间线 —— 对照规划文档 §2.5（任务时间线）
 *
 * orientation：`vertical`（默认，竖排）| `horizontal`（横排，窄屏自动换行堆叠）。
 */
import type { TimelineItem } from '@/types/ui'

withDefaults(defineProps<{ items: TimelineItem[]; orientation?: 'vertical' | 'horizontal' }>(), {
  orientation: 'vertical'
})
</script>

<template>
  <ol class="timeline" :class="`is-${orientation}`">
    <li v-for="(item, i) in items" :key="i" class="timeline__item" :class="`is-${item.status}`">
      <span class="timeline__dot" />
      <div class="timeline__body">
        <span class="timeline__label">{{ item.label }}</span>
        <span class="timeline__time">{{ item.time || '--' }}</span>
      </div>
    </li>
  </ol>
</template>

<style scoped>
.timeline {
  list-style: none;
  margin: 0;
  padding: 0;
}
.timeline__item {
  position: relative;
  display: flex;
  gap: var(--space-3);
  padding-bottom: var(--space-5);
}
.timeline__item:not(:last-child)::before {
  content: '';
  position: absolute;
  inset-inline-start: 5px;
  top: 14px;
  bottom: 0;
  width: 2px;
  background: var(--border);
}
.timeline__dot {
  flex: none;
  width: 12px;
  height: 12px;
  margin-top: 4px;
  border-radius: var(--radius-full);
  background: var(--color-neutral);
}
.is-done .timeline__dot {
  background: var(--color-success);
}
.is-active .timeline__dot {
  background: var(--color-primary);
  animation: timeline-pulse 1.2s ease-in-out infinite;
}
.is-pending .timeline__dot {
  background: var(--bg-skeleton);
}
.timeline__body {
  display: flex;
  flex-direction: column;
}
.timeline__label {
  color: var(--text-primary);
  font-size: var(--fs-body);
}
.timeline__time {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}

/* 横排：步骤左→右，节点连线；窄屏自动换行堆叠 */
.timeline.is-horizontal {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4) 0;
}
.timeline.is-horizontal .timeline__item {
  flex: 1 1 180px;
  min-width: 180px;
  flex-direction: column;
  gap: var(--space-1);
  padding-bottom: 0;
  padding-inline-end: var(--space-4);
}
.timeline.is-horizontal .timeline__item:not(:last-child)::before {
  inset-inline-start: 14px;
  inset-inline-end: 0;
  top: 5px;
  bottom: auto;
  width: auto;
  height: 2px;
}
.timeline.is-horizontal .timeline__dot {
  margin-top: 0;
  z-index: 1;
}
@media (max-width: 700px) {
  .timeline.is-horizontal .timeline__item {
    flex-basis: 100%;
  }
  .timeline.is-horizontal .timeline__item:not(:last-child)::before {
    display: none;
  }
}

@keyframes timeline-pulse {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0.35;
  }
}
@media (prefers-reduced-motion: reduce) {
  .is-active .timeline__dot {
    animation: none;
  }
}
</style>
