<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 只读代码框：等宽、格式化开关（默认选中）、折叠、复制。 */
import { computed, ref } from 'vue'
import CopyButton from './CopyButton.vue'
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{
  code?: string
  language?: 'json' | 'dockerfile' | 'text'
  canFormat?: boolean
  title?: string
  maxHeight?: number
}>(), { language: 'text', canFormat: true, maxHeight: 420 })

const formatOn = ref(true)
const open = ref(true)

const text = computed(() => {
  const raw = props.code || ''
  if (!props.canFormat || !formatOn.value) return raw
  if (props.language === 'json') {
    try { return JSON.stringify(JSON.parse(raw), null, 2) } catch { return raw }
  }
  if (props.language === 'dockerfile') {
    return raw.replace(/\r\n/g, '\n').replace(/\n{3,}/g, '\n\n').replace(/\s+$/, '') + '\n'
  }
  return raw
})
</script>

<template>
  <div class="code-viewer">
    <div class="cv__head">
      <span v-if="title" class="cv__title">{{ title }}</span>
      <label v-if="canFormat" class="cv__toggle">
        <input v-model="formatOn" type="checkbox">{{ tt('images.format', '格式化') }}
      </label>
      <button class="cv__toggle" type="button" @click="open = !open">
        {{ open ? tt('common.collapse', '折叠') : tt('common.expand', '展开') }}
      </button>
      <CopyButton :text="text" />
    </div>
    <pre v-show="open" class="cv__body" :style="{ maxHeight: maxHeight + 'px' }">{{ text || '—' }}</pre>
  </div>
</template>

<style scoped>
.code-viewer { border: 1px solid var(--border); border-radius: var(--radius-md); overflow: hidden; }
.cv__head { display: flex; align-items: center; gap: var(--space-3); padding: var(--space-1) var(--space-2); background: var(--bg-subtle, var(--bg-surface)); border-bottom: 1px solid var(--border); font-size: var(--fs-small); }
.cv__title { font-weight: var(--fw-medium); }
.cv__toggle { display: inline-flex; align-items: center; gap: 4px; color: var(--text-secondary); background: none; border: none; cursor: pointer; }
.cv__body { margin: 0; padding: var(--space-2); overflow: auto; white-space: pre-wrap; word-break: break-word; font-family: var(--font-mono, monospace); font-size: var(--fs-small); background: var(--bg-surface); }
</style>
