<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 刷新控件：自动刷新开关 + 间隔选择 + 上次刷新时间 + 手动刷新。 */
import { PhArrowClockwise } from '@phosphor-icons/vue'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  enabled: boolean
  interval: number
  lastAt?: number
  loading?: boolean
}>()
const emit = defineEmits<{
  (e: 'update:enabled', v: boolean): void
  (e: 'update:interval', v: number): void
  (e: 'refresh'): void
}>()

const OPTIONS = [5, 10, 30, 60]

/** 上次刷新本地时间。 */
function lastText(): string {
  if (!props.lastAt) return ''
  return tt('common.lastRefreshed', '上次刷新 {time}', { time: new Date(props.lastAt).toLocaleTimeString() })
}
</script>

<template>
  <label class="refresh-ctl__toggle">
    <input type="checkbox" :checked="enabled" @change="emit('update:enabled', ($event.target as HTMLInputElement).checked)">
    <span>{{ tt('common.autoRefresh', '自动刷新') }}</span>
  </label>
  <select class="select refresh-ctl__select" :value="interval" :title="tt('common.refreshInterval', '刷新间隔')"
    @change="emit('update:interval', Number(($event.target as HTMLSelectElement).value))">
    <option v-for="s in OPTIONS" :key="s" :value="s">{{ s }}s</option>
    <option :value="0">{{ tt('common.intervalOff', '关闭') }}</option>
  </select>
  <span v-if="lastText()" class="muted refresh-ctl__last">{{ lastText() }}</span>
  <button class="btn" type="button" :class="{ 'is-loading': loading }" :disabled="loading" @click="emit('refresh')">
    <PhArrowClockwise :size="15" />{{ tt('common.refresh', '刷新') }}
  </button>
</template>

<style scoped>
.refresh-ctl__toggle { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); color: var(--text-secondary); }
.refresh-ctl__select { height: 28px; }
.refresh-ctl__last { font-size: var(--fs-caption); }
.muted { color: var(--text-secondary); }
.refresh-ctl__toggle + .btn { margin-left: 4px; }
button.is-loading svg { animation: maas-spin 0.9s linear infinite; }
@keyframes maas-spin { from { transform: rotate(0); } to { transform: rotate(360deg); } }
</style>
