<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 通用日志面板：粘性自动滚动、级别/关键字过滤、复制/下载。 */
import { computed, nextTick, ref, watch } from 'vue'
import { PhArrowDown, PhDotsThree, PhDownloadSimple, PhMagnifyingGlass, PhPause } from '@phosphor-icons/vue'
import CopyButton from './CopyButton.vue'
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{
  lines: string[]
  title?: string
  height?: number
  loading?: boolean
  emptyText?: string
}>(), { height: 360, loading: false })

const box = ref<HTMLElement | null>(null)
const atBottom = ref(true)
const autoScroll = ref(true)
const level = ref<'ALL' | 'INFO' | 'WARN' | 'ERROR'>('ALL')
const keyword = ref('')
const MAX_LINES = 3000

/** 过滤后的日志（保留末尾 MAX_LINES 行）。 */
const filtered = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  const rows = props.lines.filter((l) => {
    if (level.value !== 'ALL' && !levelMatches(l)) return false
    if (kw && !l.toLowerCase().includes(kw)) return false
    return true
  })
  return rows.length > MAX_LINES ? rows.slice(rows.length - MAX_LINES) : rows
})

/** 简单级别匹配（无显式级别时按 ALL）。 */
function levelMatches(line: string): boolean {
  if (level.value === 'ALL') return true
  const lv = level.value
  if (lv === 'ERROR') return /\b(ERROR|FATAL)\b/.test(line)
  if (lv === 'WARN') return /\b(WARN|WARNING)\b/.test(line)
  return true
}

function onScroll(): void {
  const el = box.value
  if (!el) return
  atBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < 24
}

async function scrollToBottom(): Promise<void> {
  await nextTick()
  const el = box.value
  if (el) el.scrollTop = el.scrollHeight
  atBottom.value = true
}

watch(() => filtered.value.length, () => { if (autoScroll.value && atBottom.value) void scrollToBottom() })
watch(() => props.loading, (v) => { if (!v && autoScroll.value) void scrollToBottom() })

function onDownload(): void {
  const blob = new Blob([filtered.value.join('\n')], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `maas-log-${Date.now()}.txt`
  a.click()
  URL.revokeObjectURL(url)
}
</script>

<template>
  <div class="log-panel">
    <div class="log-toolbar">
      <span v-if="title" class="log-title">{{ title }}</span>
      <span class="spacer" />
      <select v-model="level" class="log-select" :aria-label="tt('images.logLevel', '级别')">
        <option value="ALL">{{ tt('common.all', '全部') }}</option>
        <option value="INFO">INFO</option>
        <option value="WARN">WARN</option>
        <option value="ERROR">ERROR</option>
      </select>
      <label class="log-search">
        <PhMagnifyingGlass :size="14" />
        <input v-model="keyword" type="text" :placeholder="tt('images.logSearchLogs', '搜索日志')">
      </label>
      <button class="log-btn" type="button" :title="tt('images.logAutoScroll', '自动滚动')"
        :class="{ 'is-on': autoScroll }" @click="autoScroll = !autoScroll; if (autoScroll) scrollToBottom()">
        <PhPause v-if="autoScroll" :size="14" /><PhDotsThree v-else :size="14" />
      </button>
      <CopyButton class="log-btn" :text="filtered.join('\n')" :title="tt('common.copy', '复制')" />
      <button class="log-btn" type="button" :title="tt('images.logDownload', '下载')" @click="onDownload"><PhDownloadSimple :size="14" /></button>
    </div>
    <div ref="box" class="log-window" :style="{ height: height + 'px' }" @scroll="onScroll">
      <p v-for="(l, i) in filtered" :key="i" class="log-line">{{ l }}</p>
      <p v-if="!filtered.length" class="log-empty">{{ loading ? tt('common.loading', '加载中...') : (emptyText || tt('images.logEmpty', '暂无日志')) }}</p>
    </div>
    <button v-if="!atBottom" class="log-back" type="button" @click="scrollToBottom">
      <PhArrowDown :size="14" />{{ tt('images.logBackToBottom', '回到底部') }}
    </button>
  </div>
</template>

<style scoped>
.log-panel { position: relative; }
.log-toolbar { display: flex; align-items: center; gap: var(--space-2); margin-bottom: var(--space-2); }
.log-title { font-weight: 600; }
.spacer { flex: 1; }
.log-select { height: 26px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); font-size: var(--fs-small); }
.log-search { display: flex; align-items: center; gap: 4px; border: 1px solid var(--border); border-radius: var(--radius-sm); padding: 0 6px; height: 26px; color: var(--text-secondary); }
.log-search input { border: none; outline: none; background: transparent; color: var(--text-primary); font-size: var(--fs-small); width: 140px; }
.log-btn { display: inline-flex; align-items: center; justify-content: center; width: 26px; height: 26px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-secondary); cursor: pointer; }
.log-btn.is-on { color: var(--color-primary); border-color: var(--color-primary); }
.log-window { overflow: auto; background: var(--bg-subtle, var(--bg-surface)); border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-2); font-family: var(--font-mono, monospace); font-size: var(--fs-small); }
.log-line { margin: 0; white-space: pre-wrap; word-break: break-all; }
.log-empty { margin: 0; color: var(--text-secondary); }
.log-back { position: absolute; right: var(--space-3); bottom: var(--space-3); display: inline-flex; align-items: center; gap: 4px; border: 1px solid var(--border); background: var(--bg-surface); color: var(--text-primary); border-radius: 999px; padding: 2px 10px; font-size: var(--fs-small); cursor: pointer; box-shadow: var(--shadow-sm, 0 1px 3px rgba(0,0,0,0.15)); }
</style>
