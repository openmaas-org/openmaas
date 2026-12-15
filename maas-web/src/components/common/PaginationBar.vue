<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * PaginationBar 分页栏 —— 对照规划文档 §2 列表分页、§8 组件清单
 *
 * 左侧“共 N 条”，右侧首页/上一页/页码/下一页/末页 + 跳转 + 每页条数。
 */
import { computed, ref, watch } from 'vue'
import {
  PhCaretDoubleLeft,
  PhCaretDoubleRight,
  PhCaretLeft,
  PhCaretRight
} from '@phosphor-icons/vue'
import { tt } from '@/utils/i18nText'

const props = withDefaults(
  defineProps<{
    total: number
    page: number
    size: number
    sizes?: number[]
  }>(),
  { sizes: () => [10, 20, 50, 100] }
)

const emit = defineEmits<{
  (e: 'update:page', value: number): void
  (e: 'update:size', value: number): void
}>()

const jump = ref(String(props.page))

watch(
  () => props.page,
  (v) => {
    jump.value = String(v)
  }
)

const pageCount = computed(() => Math.max(1, Math.ceil(props.total / props.size)))

/** 页码窗口：首页、当前邻近页、末页，中间以省略号衔接。 */
const pages = computed<Array<number | '...'>>(() => {
  const count = pageCount.value
  const cur = props.page
  if (count <= 7) return Array.from({ length: count }, (_, i) => i + 1)
  const result: Array<number | '...'> = [1]
  const start = Math.max(2, cur - 1)
  const end = Math.min(count - 1, cur + 1)
  if (start > 2) result.push('...')
  for (let i = start; i <= end; i += 1) result.push(i)
  if (end < count - 1) result.push('...')
  result.push(count)
  return result
})

function go(target: number): void {
  const next = Math.min(Math.max(1, target), pageCount.value)
  if (next !== props.page) emit('update:page', next)
}

function onSizeChange(e: Event): void {
  emit('update:size', Number((e.target as HTMLSelectElement).value))
}

function onJump(): void {
  const parsed = Number(jump.value)
  if (Number.isFinite(parsed)) go(parsed)
  else jump.value = String(props.page)
}
</script>

<template>
  <div class="pagination">
    <span class="pagination__total">{{ tt('common.total', '共 {n} 条', { n: total }) }}</span>
    <div class="pagination__controls">
      <button class="pg-btn" :disabled="page <= 1" aria-label="first" @click="go(1)">
        <PhCaretDoubleLeft :size="14" weight="bold" />
      </button>
      <button class="pg-btn" :disabled="page <= 1" aria-label="prev" @click="go(page - 1)">
        <PhCaretLeft :size="14" weight="bold" />
      </button>
      <template v-for="(p, i) in pages" :key="`${p}-${i}`">
        <span v-if="p === '...'" class="pg-ellipsis">…</span>
        <button v-else class="pg-btn" :class="{ 'is-active': p === page }" @click="go(p as number)">
          {{ p }}
        </button>
      </template>
      <button
        class="pg-btn"
        :disabled="page >= pageCount"
        aria-label="next"
        @click="go(page + 1)"
      >
        <PhCaretRight :size="14" weight="bold" />
      </button>
      <button
        class="pg-btn"
        :disabled="page >= pageCount"
        aria-label="last"
        @click="go(pageCount)"
      >
        <PhCaretDoubleRight :size="14" weight="bold" />
      </button>

      <span class="pagination__jump">
        {{ tt('common.jumpTo', '跳至') }}
        <input v-model="jump" class="pagination__jump-input" type="text" @keyup.enter="onJump" />
        {{ tt('common.page', '页') }}
      </span>

      <select class="pagination__size" :value="size" @change="onSizeChange">
        <option v-for="s in sizes" :key="s" :value="s">
          {{ tt('common.perPage', '{n} 条/页', { n: s }) }}
        </option>
      </select>
    </div>
  </div>
</template>

<style scoped>
.pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-3) 0 0;
  flex-wrap: wrap;
}
.pagination__total {
  color: var(--text-secondary);
  font-size: var(--fs-body);
}
.pagination__controls {
  display: flex;
  align-items: center;
  gap: var(--space-1);
}
.pg-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 30px;
  height: 30px;
  padding: 0 var(--space-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-body);
  cursor: pointer;
  transition: border-color var(--transition-fast), background-color var(--transition-fast),
    color var(--transition-fast);
}
.pg-btn:hover:not(:disabled) {
  border-color: var(--color-primary);
  color: var(--color-primary);
}
.pg-btn.is-active {
  border-color: var(--color-primary);
  background: var(--color-primary);
  color: var(--color-text-inverse);
}
.pg-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.pg-ellipsis {
  padding: 0 var(--space-1);
  color: var(--text-tertiary);
}
.pagination__jump {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  margin-inline-start: var(--space-3);
  color: var(--text-secondary);
  font-size: var(--fs-body);
}
.pagination__jump-input {
  width: 48px;
  height: 30px;
  padding: 0 var(--space-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-primary);
  text-align: center;
}
.pagination__size {
  height: 30px;
  padding: 0 var(--space-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-body);
  cursor: pointer;
}
</style>
