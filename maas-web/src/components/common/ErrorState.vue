<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * ErrorState 错误状态 —— 对照规划文档 §2.0 错误状态
 *
 * 错误插画 + 标题 + 原因 + 重试按钮。列表页错误时可复用。
 */
import { PhArrowClockwise, PhWarningCircle } from '@phosphor-icons/vue'
import { tt } from '@/utils/i18nText'

const props = withDefaults(
  defineProps<{
    title?: string
    message?: string
    retryText?: string
  }>(),
  { title: '', message: '', retryText: '' }
)

const emit = defineEmits<{ (e: 'retry'): void }>()

const resolvedTitle = () => props.title || tt('common.loadFailed', '数据加载失败')
const resolvedMessage = () => props.message || tt('common.retryLater', '请稍后重试')
const resolvedRetry = () => props.retryText || tt('common.retry', '重试')
</script>

<template>
  <div class="error-state">
    <PhWarningCircle :size="64" weight="duotone" class="error-state__icon" />
    <p class="error-state__title">{{ resolvedTitle() }}</p>
    <p class="error-state__desc">{{ resolvedMessage() }}</p>
    <button type="button" class="error-state__btn" @click="emit('retry')">
      <PhArrowClockwise :size="16" weight="bold" />
      <span>{{ resolvedRetry() }}</span>
    </button>
  </div>
</template>

<style scoped>
.error-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  padding: var(--space-8) var(--space-4);
  text-align: center;
}
.error-state__icon {
  color: var(--color-danger);
  margin-bottom: var(--space-2);
}
.error-state__title {
  margin: 0;
  font-size: var(--fs-h3);
  line-height: var(--lh-h3);
  color: var(--text-secondary);
  font-weight: var(--fw-medium);
}
.error-state__desc {
  margin: 0;
  max-width: 420px;
  font-size: var(--fs-body);
  color: var(--text-tertiary);
}
.error-state__btn {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  height: var(--control-height);
  margin-top: var(--space-3);
  padding: 0 var(--space-4);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-body);
  font-weight: var(--fw-medium);
  cursor: pointer;
  transition: border-color var(--transition-fast), background-color var(--transition-fast);
}
.error-state__btn:hover {
  border-color: var(--color-primary);
  color: var(--color-primary);
}
</style>
