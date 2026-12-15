<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 通用图标复制按钮：统一复制交互与样式。 */
import { PhCopy } from '@phosphor-icons/vue'
import { copyText } from '@/utils/clipboard'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ text?: string; title?: string }>()
const toast = useToast()

async function onClick(): Promise<void> {
  if (!props.text) return
  const ok = await copyText(props.text)
  if (ok) toast.success(tt('common.copied', '已复制'))
  else toast.error(tt('common.copyFailed', '复制失败'))
}
</script>

<template>
  <button class="copy-btn" type="button" :title="title || tt('common.copy', '复制')" @click="onClick">
    <PhCopy :size="14" />
  </button>
</template>

<style scoped>
.copy-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
}
.copy-btn:hover { background: var(--bg-row-hover); color: var(--text-primary); }
</style>
