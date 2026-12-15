<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 详情页上下翻页按钮（上一条/下一条）。 */
import { PhArrowDown, PhArrowLeft, PhArrowRight, PhArrowUp } from '@phosphor-icons/vue'
import { tt } from '@/utils/i18nText'

withDefaults(defineProps<{
  hasPrev?: boolean
  hasNext?: boolean
  position?: string
  /** 仅图标，隐藏“上一条/下一条”文字。 */
  iconOnly?: boolean
  /** 水平方向使用左右箭头；默认上下箭头。 */
  direction?: 'vertical' | 'horizontal'
}>(), { iconOnly: false, direction: 'vertical' })
defineEmits<{ (e: 'prev'): void; (e: 'next'): void }>()
</script>

<template>
  <div class="record-nav" :class="{ 'record-nav--icon': iconOnly, 'record-nav--horizontal': direction === 'horizontal' }">
    <button class="btn" type="button" :disabled="!hasPrev" :title="tt('images.navPrev', '上一条')" :aria-label="tt('images.navPrev', '上一条')" @click="$emit('prev')">
      <PhArrowLeft v-if="iconOnly && direction === 'horizontal'" :size="15" />
      <PhArrowUp v-else :size="15" />
      <span v-if="!iconOnly">{{ tt('images.navPrev', '上一条') }}</span>
    </button>
    <span v-if="position" class="record-nav__pos">{{ position }}</span>
    <button class="btn" type="button" :disabled="!hasNext" :title="tt('images.navNext', '下一条')" :aria-label="tt('images.navNext', '下一条')" @click="$emit('next')">
      <PhArrowRight v-if="iconOnly && direction === 'horizontal'" :size="15" />
      <PhArrowDown v-else :size="15" />
      <span v-if="!iconOnly">{{ tt('images.navNext', '下一条') }}</span>
    </button>
  </div>
</template>

<style scoped>
.record-nav { display: inline-flex; gap: var(--space-2); align-items: center; }
.record-nav__pos { min-width: 40px; color: var(--text-secondary); font-size: var(--fs-caption); text-align: center; }
.record-nav--icon .btn { display: inline-flex; align-items: center; justify-content: center; width: 26px; height: 24px; min-height: 0; padding: 0; border: 0; background: transparent; box-shadow: none; line-height: 1; }
.record-nav--icon .btn:not(:disabled):hover { background: var(--bg-hover); }
.record-nav--horizontal { gap: 4px; }
</style>
