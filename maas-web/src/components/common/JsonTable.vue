<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * JsonTable 通用 JSON 渲染：对象→键值表；对象数组→表格；嵌套→可展开。
 */
import { computed } from 'vue'

const props = defineProps<{ data: unknown }>()

function isObj(v: unknown): v is Record<string, unknown> {
  return !!v && typeof v === 'object' && !Array.isArray(v)
}
function cell(v: unknown): string {
  if (v == null) return '-'
  if (typeof v === 'object') return JSON.stringify(v)
  return String(v)
}
function pretty(v: unknown): string {
  try { return JSON.stringify(v, null, 2) } catch { return String(v) }
}

const arrayData = computed<unknown[] | null>(() => (Array.isArray(props.data) ? props.data : null))
const objectData = computed<Record<string, unknown> | null>(() => (isObj(props.data) ? props.data : null))

/** 对象数组的列并集。 */
const columns = computed<string[]>(() => {
  const arr = arrayData.value
  if (!arr || !arr.length || !isObj(arr[0])) return []
  const cols: string[] = []
  for (const row of arr) {
    if (isObj(row)) for (const k of Object.keys(row)) if (!cols.includes(k)) cols.push(k)
  }
  return cols
})
</script>

<template>
  <div class="json">
    <!-- 对象 → 键值表 -->
    <table v-if="objectData" class="json__kv">
      <tbody>
        <tr v-for="(v, k) in objectData" :key="k">
          <th>{{ k }}</th>
          <td>
            <details v-if="v && typeof v === 'object'">
              <summary>{{ Array.isArray(v) ? `[${v.length}]` : '{…}' }}</summary>
              <pre>{{ pretty(v) }}</pre>
            </details>
            <span v-else>{{ cell(v) }}</span>
          </td>
        </tr>
      </tbody>
    </table>
    <!-- 对象数组 → 表格 -->
    <table v-else-if="arrayData && columns.length" class="json__tbl">
      <thead><tr><th v-for="c in columns" :key="c">{{ c }}</th></tr></thead>
      <tbody>
        <tr v-for="(row, i) in arrayData" :key="i">
          <td v-for="c in columns" :key="c">{{ cell((row as Record<string, unknown>)[c]) }}</td>
        </tr>
      </tbody>
    </table>
    <!-- 数组/标量 -->
    <pre v-else class="json__raw">{{ pretty(data) }}</pre>
  </div>
</template>

<style scoped>
.json { overflow: auto; }
.json__kv, .json__tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.json__kv th { text-align: start; color: var(--text-tertiary); font-weight: var(--fw-medium); padding: 4px var(--space-2); border-bottom: 1px dashed var(--border); white-space: nowrap; vertical-align: top; }
.json__kv td { padding: 4px var(--space-2); border-bottom: 1px dashed var(--border); word-break: break-word; }
.json__tbl th { text-align: start; padding: 4px var(--space-2); background: var(--bg-header, var(--bg-muted)); border-bottom: 1px solid var(--border); white-space: nowrap; }
.json__tbl td { padding: 4px var(--space-2); border-bottom: 1px dashed var(--border); max-width: 320px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.json__tbl tbody tr:nth-child(even) { background: var(--bg-row-hover, transparent); }
.json__raw { margin: 0; font-size: var(--fs-mono); white-space: pre-wrap; }
details summary { cursor: pointer; color: var(--color-primary); }
details pre { margin: var(--space-1) 0 0; font-size: var(--fs-mono); background: var(--bg-muted); padding: var(--space-2); border-radius: var(--radius-sm); white-space: pre-wrap; }
</style>
