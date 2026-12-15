<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 聊天输入 Markdown 工具栏：插入常用语法与预览切换。 */
import { PhCode, PhEye, PhLink, PhListBullets, PhPencilSimple, PhQuotes, PhTextB, PhTextItalic } from '@phosphor-icons/vue'
import { tt } from '@/utils/i18nText'

export type MarkdownAction = 'bold' | 'italic' | 'code' | 'quote' | 'list' | 'link'

defineProps<{
  preview: boolean
}>()

const emit = defineEmits<{
  insert: [action: MarkdownAction]
  togglePreview: []
}>()

const actions: Array<{ action: MarkdownAction; label: string }> = [
  { action: 'bold', label: tt('chatToolbar.bold', '粗体') },
  { action: 'italic', label: tt('chatToolbar.italic', '斜体') },
  { action: 'code', label: tt('chatToolbar.code', '行内代码') },
  { action: 'quote', label: tt('chatToolbar.quote', '引用') },
  { action: 'list', label: tt('chatToolbar.list', '列表') },
  { action: 'link', label: tt('chatToolbar.link', '链接') }
]
</script>

<template>
  <div class="md-toolbar" role="toolbar" :aria-label="tt('chatToolbar.aria', 'Markdown 工具栏')">
    <button
      v-for="item in actions"
      :key="item.action"
      class="md-tool"
      type="button"
      :title="item.label"
      :aria-label="item.label"
      @click="emit('insert', item.action)"
    >
      <PhTextB v-if="item.action === 'bold'" :size="15" weight="bold" />
      <PhTextItalic v-else-if="item.action === 'italic'" :size="15" />
      <PhCode v-else-if="item.action === 'code'" :size="15" />
      <PhQuotes v-else-if="item.action === 'quote'" :size="15" />
      <PhListBullets v-else-if="item.action === 'list'" :size="15" />
      <PhLink v-else :size="15" />
    </button>
    <span class="md-toolbar__spacer" />
    <button
      class="md-tool md-tool--preview"
      type="button"
      :class="{ active: preview }"
      :title="preview ? tt('chatToolbar.continueEdit', '继续编辑') : tt('chatToolbar.preview', '预览')"
      :aria-pressed="preview"
      @click="emit('togglePreview')"
    >
      <PhPencilSimple v-if="preview" :size="14" />
      <PhEye v-else :size="14" />
      {{ preview ? tt('chatToolbar.edit', '编辑') : tt('chatToolbar.preview', '预览') }}
    </button>
  </div>
</template>

<style scoped>
.md-toolbar {
  display: flex;
  align-items: center;
  gap: 2px;
  min-height: 26px;
}
.md-tool {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  height: 26px;
  min-width: 26px;
  padding: 0 5px;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 11px;
  cursor: pointer;
}
.md-tool:hover { background: var(--bg-hover); color: var(--text-primary); }
.md-tool.active { background: var(--color-primary-soft); color: var(--color-primary); }
.md-toolbar__spacer { flex: 1; }
.md-tool--preview { padding: 0 8px; }
</style>
