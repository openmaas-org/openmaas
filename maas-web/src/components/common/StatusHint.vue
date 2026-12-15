<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * StatusHint 统一状态提示条：语义色调 + 图标 + 文案（长文本折叠/复制）+ 操作插槽。
 *
 * tone: neutral/info/warning/success/danger；颜色统一使用设计令牌。
 */
import { computed, ref } from 'vue'
import { PhInfo, PhCheckCircle, PhWarningCircle, PhWarning, PhSparkle, PhCopy } from '@phosphor-icons/vue'
import { copyText } from '@/utils/clipboard'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{
  tone: 'neutral' | 'info' | 'warning' | 'success' | 'danger'
  message?: string | null
  /** 超过该字符数折叠 */
  maxLength?: number
  /** 纯文字（无边框/背景/内边距） */
  plain?: boolean
}>(), { maxLength: 160, plain: false })

const toast = useToast()
const expanded = ref(false)
const isLong = computed(() => (props.message || '').length > props.maxLength)
const shown = computed(() => {
  const m = props.message || ''
  return expanded.value || !isLong.value ? m : m.slice(0, props.maxLength) + '…'
})
const icon = computed(() => ({
  neutral: PhInfo, info: PhInfo, warning: PhWarning, success: PhCheckCircle, danger: PhWarningCircle
}[props.tone] || PhSparkle))

async function copy(): Promise<void> {
  const ok = await copyText(props.message || '')
  if (ok) toast.success(tt('common.copied', '已复制'))
}
</script>

<template>
  <div v-if="message" class="status-hint" :class="[`tone-${tone}`, { 'is-plain': plain }]" role="status" aria-live="polite">
    <component :is="icon" class="status-hint__icon" :size="16" weight="fill" />
    <span class="status-hint__text">{{ shown }}</span>
    <button v-if="isLong" class="status-hint__btn" type="button" @click="expanded = !expanded">
      {{ expanded ? tt('common.collapse', '收起') : tt('common.expand', '展开') }}
    </button>
    <button v-if="isLong || tone === 'danger'" class="status-hint__btn" type="button" :title="tt('common.copy', '复制')" @click="copy">
      <PhCopy :size="13" />
    </button>
    <span v-if="$slots.action" class="status-hint__action"><slot name="action" /></span>
  </div>
</template>

<style scoped>
.status-hint {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--border);
  border-inline-start: 3px solid var(--color-neutral);
  border-radius: var(--radius-md);
  font-size: var(--fs-small);
  line-height: 1.5;
  color: var(--text-secondary);
}
.status-hint__icon { flex: none; margin-top: 2px; }
.status-hint__text { flex: 1; word-break: break-word; }
.status-hint__btn {
  flex: none;
  border: none;
  background: transparent;
  color: var(--color-primary);
  cursor: pointer;
  font-size: var(--fs-small);
  padding: 0 var(--space-1);
}
.status-hint__action { flex: none; }
.status-hint.tone-info { border-inline-start-color: var(--color-info, var(--color-primary)); }
.status-hint.tone-info .status-hint__icon { color: var(--color-info, var(--color-primary)); }
.status-hint.tone-warning { border-inline-start-color: var(--color-warning); }
.status-hint.tone-warning .status-hint__icon { color: var(--color-warning); }
.status-hint.tone-success { border-inline-start-color: var(--color-success); }
.status-hint.tone-success .status-hint__icon { color: var(--color-success); }
.status-hint.tone-danger { border-inline-start-color: var(--color-danger); }
.status-hint.tone-danger .status-hint__icon { color: var(--color-danger); }
.status-hint.tone-neutral { border-inline-start-color: var(--color-neutral); }
.status-hint.tone-neutral .status-hint__icon { color: var(--text-tertiary); }
.status-hint.is-plain {
  border: none;
  border-radius: 0;
  padding: 0;
  background: transparent;
}
.status-hint.is-plain.tone-danger .status-hint__text { color: var(--color-danger); }
.status-hint.is-plain.tone-danger .status-hint__icon { color: var(--color-danger); }
.status-hint.is-plain .status-hint__btn { color: var(--text-secondary); }
</style>
