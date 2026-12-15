<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 轻量气泡提示（自研，无第三方）：hover/聚焦显示说明文本。 */
import { PhInfo } from '@phosphor-icons/vue'

defineProps<{ text: string }>()
</script>

<template>
  <span class="hint" tabindex="0">
    <PhInfo :size="13" />
    <span class="hint__bubble">{{ text }}</span>
  </span>
</template>

<style scoped>
.hint { position: relative; display: inline-flex; align-items: center; color: var(--text-tertiary); cursor: help; vertical-align: middle; }
.hint__bubble {
  position: absolute; bottom: 140%; left: 50%; transform: translateX(-50%);
  min-width: 220px; max-width: 360px; width: max-content;
  padding: 6px 8px; border-radius: 6px; font-size: 11px; line-height: 1.5; font-weight: 400;
  color: #fff; background: rgba(17, 24, 39, 0.92);
  opacity: 0; visibility: hidden; transition: opacity .12s ease; z-index: 20; white-space: normal;
}
.hint:hover .hint__bubble, .hint:focus .hint__bubble { opacity: 1; visibility: visible; }
</style>
