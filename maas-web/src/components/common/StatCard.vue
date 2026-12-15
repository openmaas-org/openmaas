<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * StatCard 概览卡片 —— 对照规划文档 §2.1 仪表盘卡片
 */
import type { Component } from 'vue'

withDefaults(
  defineProps<{
    label: string
    value: string | number
    sub?: string
    icon?: Component
    hint?: string
    /** 占比（0~），用于底部进度条；null/undefined 不显示 */
    progress?: number | null
    /** 是否超配（进度条/数值标红） */
    over?: boolean
  }>(),
  { sub: '', hint: '', progress: null, over: false }
)
</script>

<template>
  <div class="stat-card" :title="hint">
    <div class="stat-card__top">
      <span class="stat-card__label">
        {{ label }}
        <slot name="label-suffix" />
      </span>
      <component :is="icon" v-if="icon" :size="18" class="stat-card__icon" />
    </div>
    <div class="stat-card__value" :class="{ 'is-over': over }">{{ value }}</div>
    <div v-if="progress != null" class="stat-card__progress">
      <span class="stat-card__bar">
        <span class="stat-card__bar-fill" :class="{ 'is-over': over }" :style="{ width: Math.min(progress, 100) + '%' }" />
      </span>
      <span class="stat-card__percent" :class="{ 'is-over': over }">{{ Math.round(progress * 10) / 10 }}%</span>
    </div>
    <div v-if="sub" class="stat-card__sub">{{ sub }}</div>
    <div v-if="$slots.default" class="stat-card__extra">
      <slot />
    </div>
  </div>
</template>

<style scoped>
.stat-card {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-5);
  box-shadow: var(--shadow-sm);
}
.stat-card__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.stat-card__label {
  font-size: var(--fs-small);
  color: var(--text-tertiary);
}
.stat-card__icon {
  color: var(--color-primary);
}
.stat-card__value {
  margin-top: var(--space-2);
  font-size: 28px;
  line-height: 36px;
  font-weight: var(--fw-semibold);
  color: var(--text-primary);
}
.stat-card__value.is-over {
  color: var(--color-danger);
}
.stat-card__progress {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-2);
}
.stat-card__bar {
  flex: 1;
  height: 6px;
  border-radius: 3px;
  background: var(--bg-hover);
  overflow: hidden;
}
.stat-card__bar-fill {
  display: block;
  height: 100%;
  background: var(--color-primary);
}
.stat-card__bar-fill.is-over {
  background: var(--color-danger);
}
.stat-card__percent {
  font-size: var(--fs-caption);
  color: var(--text-tertiary);
}
.stat-card__percent.is-over {
  color: var(--color-danger);
}
.stat-card__sub {
  margin-top: var(--space-1);
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.stat-card__extra {
  margin-top: var(--space-3);
}
</style>
