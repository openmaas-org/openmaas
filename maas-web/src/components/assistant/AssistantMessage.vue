<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AssistantMessage 智伴消息气泡（助手消息走极简 Markdown）。
 */
import { computed } from 'vue'
import type { AssistantMessage } from '@/api/assistant'
import { renderMarkdown } from '@/utils/markdown'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ message: AssistantMessage }>()

const isAssistant = computed(() => props.message.role === 'assistant')
const html = computed(() => (isAssistant.value ? renderMarkdown(props.message.content) : ''))
const failed = computed(() => props.message.success === false)

/** 知识条目 slug → 页面路由（无对应页面返回空）。 */
function refUrl(slug: string): string {
  if (slug.startsWith('training')) return '/training'
  if (slug.startsWith('inference')) return '/inference'
  if (slug.startsWith('gpu')) return '/gpu'
  if (slug.startsWith('dataset')) return '/datasets'
  if (slug.startsWith('quota')) return '/admin/usage'
  return ''
}

/** 时间（HH:mm:ss 与毫秒分列，毫秒字号更小）。 */
const clock = computed(() => {
  const iso = props.message.createdAt
  if (!iso) return null
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return null
  const p2 = (n: number, w = 2): string => String(n).padStart(w, '0')
  return {
    hms: `${p2(d.getHours())}:${p2(d.getMinutes())}:${p2(d.getSeconds())}`,
    ms: p2(d.getMilliseconds(), 3)
  }
})
</script>

<template>
  <div class="msg" :class="`msg--${message.role}`">
    <div v-if="clock" class="msg__head">
      <span class="msg__time">{{ clock.hms }}<span class="msg__ms">.{{ clock.ms }}</span></span>
    </div>
    <div class="msg__bubble">
      <template v-if="failed">
        <p class="msg__error">⚠️ {{ message.errorMessage || tt('assistant.error', '调用失败') }}</p>
      </template>
      <template v-else-if="isAssistant">
        <div class="msg__md" v-html="html" />
        <div v-if="message.references?.length" class="msg__refs">
          <span class="msg__refs-label">{{ tt('assistant.references', '参考来源') }}：</span>
          <span v-for="(ref, i) in message.references" :key="ref.slug" class="msg__ref">
            <a v-if="refUrl(ref.slug)" :href="refUrl(ref.slug) || undefined" target="_blank" rel="noopener">{{ ref.title }}</a>
            <template v-else>{{ ref.title }}</template><template v-if="i < message.references.length - 1">、</template>
          </span>
        </div>
      </template>
      <template v-else>
        <p class="msg__text">{{ message.content }}</p>
      </template>
    </div>
    <div v-if="isAssistant && message.completionTokens" class="msg__meta">
      {{ tt('assistant.tokens', 'Tokens') }}: {{ message.promptTokens ?? 0 }} + {{ message.completionTokens }}
      · {{ message.latencyMs ?? 0 }} ms
    </div>
  </div>
</template>

<style scoped>
.msg {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-width: 92%;
}
.msg--user {
  align-self: flex-end;
  align-items: flex-end;
}
.msg__bubble {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  font-size: var(--fs-small);
  line-height: 1.5;
  word-break: break-word;
  overflow-wrap: anywhere;
}
.msg--user .msg__bubble {
  background: var(--color-primary);
  color: var(--color-text-inverse);
  border-color: var(--color-primary);
}
.msg__text {
  margin: 0;
  white-space: pre-wrap;
}
.msg__error {
  margin: 0;
  color: var(--color-danger);
}
.msg__meta {
  font-size: var(--fs-caption);
  color: var(--text-tertiary);
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
}
.msg__head {
  font-size: var(--fs-caption);
  color: var(--text-tertiary);
  line-height: 1.2;
}
.msg__time {
  font-variant-numeric: tabular-nums;
}
.msg__ms {
  font-size: 0.68em;
}
.msg__refs {
  margin-top: 6px;
  padding-top: 6px;
  border-top: 1px dashed var(--border);
  font-size: var(--fs-caption);
  color: var(--text-tertiary);
  line-height: 1.5;
}
.msg__refs a {
  color: var(--color-primary);
}
.msg__md :deep(p) {
  margin: 0 0 6px;
}
.msg__md :deep(p:last-child) {
  margin-bottom: 0;
}
.msg__md :deep(pre.md-code) {
  margin: 6px 0;
  padding: var(--space-2);
  background: var(--bg-page);
  border-radius: var(--radius-sm);
  overflow-x: auto;
}
.msg__md :deep(code.md-inline) {
  padding: 0 4px;
  background: var(--bg-hover);
  border-radius: var(--radius-sm);
}
.msg__md :deep(table.md-table) {
  border-collapse: collapse;
  margin: 6px 0;
}
.msg__md :deep(table.md-table th),
.msg__md :deep(table.md-table td) {
  border: 1px solid var(--border);
  padding: 2px 6px;
}
.msg__md :deep(ul),
.msg__md :deep(ol) {
  margin: 4px 0;
  padding-left: 18px;
}
</style>
