<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * ToastHost 全局提示容器 —— 对照规划文档 §2.0 操作反馈
 *
 * 固定视口右上角，z-index 9999；从左滑入、自动滑出。
 * 需在应用根（App.vue）挂载一次。
 */
import { PhCheckCircle, PhInfo, PhWarningCircle, PhX } from '@phosphor-icons/vue'
import { useToast, type ToastType } from '@/composables/useToast'

const { toasts, remove } = useToast()

/** 类型 → 图标/颜色令牌。 */
function iconOf(type: ToastType) {
  if (type === 'success') return PhCheckCircle
  if (type === 'error') return PhWarningCircle
  return PhInfo
}
</script>

<template>
  <Teleport to="body">
    <div class="toast-host">
      <TransitionGroup name="toast">
        <div
          v-for="toast in toasts"
          :key="toast.id"
          class="toast"
          :class="`toast--${toast.type}`"
          role="status"
        >
          <component :is="iconOf(toast.type)" :size="18" weight="fill" class="toast__icon" />
          <span class="toast__message">{{ toast.message }}</span>
          <button class="toast__close" type="button" aria-label="close" @click="remove(toast.id)">
            <PhX :size="14" weight="bold" />
          </button>
        </div>
      </TransitionGroup>
    </div>
  </Teleport>
</template>

<style scoped>
.toast-host {
  position: fixed;
  top: var(--space-4);
  inset-inline-end: var(--space-4);
  z-index: 9999;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  pointer-events: none;
}
.toast {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 240px;
  max-width: 380px;
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-md);
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  box-shadow: var(--shadow-md);
  color: var(--text-primary);
  pointer-events: auto;
}
.toast__icon {
  flex: none;
}
.toast__message {
  flex: 1;
  font-size: var(--fs-body);
  word-break: break-word;
}
.toast__close {
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
  transition: background-color var(--transition-fast);
}
.toast__close:hover {
  background: var(--bg-hover);
  color: var(--text-primary);
}
/* 类型着色：图标 + 左侧色条 */
.toast--success {
  border-inline-start: 3px solid var(--color-success);
}
.toast--success .toast__icon {
  color: var(--color-success);
}
.toast--error {
  border-inline-start: 3px solid var(--color-danger);
}
.toast--error .toast__icon {
  color: var(--color-danger);
}
.toast--info {
  border-inline-start: 3px solid var(--color-info);
}
.toast--info .toast__icon {
  color: var(--color-info);
}

/* 滑入/滑出 */
.toast-enter-active,
.toast-leave-active {
  transition: transform var(--transition-normal), opacity var(--transition-normal);
}
.toast-enter-from,
.toast-leave-to {
  transform: translateX(16px);
  opacity: 0;
}
</style>
