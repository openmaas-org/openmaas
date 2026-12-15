<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * EmptyState 空状态 —— 对照规划文档 §2.0 空状态、§2.2 空状态引导
 *
 * 插画（Phosphor 图标）+ 标题 + 说明 + 主操作按钮（可选）。
 */
import type { Component } from 'vue'
import { PhFolderOpen } from '@phosphor-icons/vue'

withDefaults(
  defineProps<{
    title: string
    description?: string
    actionText?: string
    /** 插画图标，默认 PhFolderOpen */
    icon?: Component
    /** 主操作按钮前缀图标 */
    actionIcon?: Component
  }>(),
  { description: '', actionText: '', icon: () => PhFolderOpen }
)

const emit = defineEmits<{ (e: 'action'): void }>()
</script>

<template>
  <div class="empty-state">
    <component :is="icon" :size="64" class="empty-state__icon" />
    <p class="empty-state__title">{{ title }}</p>
    <p v-if="description" class="empty-state__desc">{{ description }}</p>
    <div v-if="actionText || $slots.actions" class="empty-state__actions">
      <button v-if="actionText" type="button" class="empty-state__btn" @click="emit('action')">
        <component :is="actionIcon" v-if="actionIcon" :size="16" weight="bold" />
        <span>{{ actionText }}</span>
      </button>
      <slot name="actions" />
    </div>
  </div>
</template>

<style scoped>
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  padding: var(--space-8) var(--space-4);
  text-align: center;
}
.empty-state__icon {
  color: var(--text-tertiary);
  margin-bottom: var(--space-2);
}
.empty-state__title {
  margin: 0;
  font-size: var(--fs-h3);
  line-height: var(--lh-h3);
  color: var(--text-secondary);
  font-weight: var(--fw-medium);
}
.empty-state__desc {
  margin: 0;
  max-width: 420px;
  font-size: var(--fs-body);
  color: var(--text-tertiary);
}
.empty-state__actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-top: var(--space-3);
}
.empty-state__btn {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: none;
  border-radius: var(--radius-md);
  background: var(--color-primary);
  color: var(--color-text-inverse);
  font-size: var(--fs-body);
  font-weight: var(--fw-medium);
  cursor: pointer;
  transition: background-color var(--transition-fast);
}
.empty-state__btn:hover {
  background: var(--color-primary-hover);
}
</style>
