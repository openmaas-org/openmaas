<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
import { type Component } from 'vue'

withDefaults(defineProps<{
  title: string
  icon?: Component
  tone?: 'neutral' | 'primary' | 'success' | 'warning' | 'danger' | 'info'
  fullWidth?: boolean
}>(), { tone: 'neutral', fullWidth: false })
</script>

<template>
  <section class="detail-card" :class="[`tone-${tone}`, { 'is-full': fullWidth }]">
    <header class="detail-card__head">
      <h3 class="detail-card__title">
        <component :is="icon" v-if="icon" :size="16" class="detail-card__icon" />
        <span>{{ title }}</span>
      </h3>
      <div class="detail-card__actions">
        <slot name="badge" />
        <slot name="actions" />
      </div>
    </header>
    <div class="detail-card__body">
      <slot />
    </div>
  </section>
</template>

<style scoped>
.detail-card {
  min-width: 0;
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  overflow: hidden;
}
.detail-card.is-full { grid-column: 1 / -1; }
.detail-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--border);
}
.detail-card__title {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
  margin: 0;
  font-size: var(--fs-small);
  font-weight: 600;
}
.detail-card__icon { color: var(--text-secondary); }
.detail-card__actions { display: inline-flex; align-items: center; gap: var(--space-2); flex: none; }
.detail-card__body { padding: var(--space-4); }
.detail-card.tone-primary { border-top: 2px solid var(--color-primary); }
.detail-card.tone-primary .detail-card__icon { color: var(--color-primary); }
.detail-card.tone-success { border-top: 2px solid var(--color-success); }
.detail-card.tone-success .detail-card__icon { color: var(--color-success); }
.detail-card.tone-warning { border-top: 2px solid var(--color-warning); }
.detail-card.tone-warning .detail-card__icon { color: var(--color-warning); }
.detail-card.tone-danger { border-top: 2px solid var(--color-danger); }
.detail-card.tone-danger .detail-card__icon { color: var(--color-danger); }
.detail-card.tone-info { border-top: 2px solid var(--color-info); }
.detail-card.tone-info .detail-card__icon { color: var(--color-info); }
</style>
