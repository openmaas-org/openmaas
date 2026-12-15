<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts" generic="T extends Record<string, any>">
/**
 * DataTable 数据表格 —— 对照规划文档 §2.2 表格、§2.0 四态、§8 组件清单
 *
 * 功能：排序（none→asc→desc→none）、多选（全选/半选）、固定列（左/右 sticky）、
 * 骨架屏（8 行）、空状态（可插槽覆盖）、斑马纹、hover 高亮、超长省略 tooltip、横向滚动。
 */
import { computed, isVNode, onBeforeUnmount, onMounted, ref, type FunctionalComponent, type VNode } from 'vue'
import { PhCaretDown, PhCaretUp, PhCaretUpDown } from '@phosphor-icons/vue'
import EmptyState from './EmptyState.vue'
import type { ColumnDef, SortOrder } from '@/types/ui'

const props = withDefaults(
  defineProps<{
    columns: ColumnDef<T>[]
    rows: T[]
    loading?: boolean
    selectable?: boolean
    rowKey?: string
    sortBy?: string
    sortOrder?: SortOrder
    selected?: Array<string | number>
    emptyTitle?: string
    emptyDescription?: string
    emptyActionText?: string
    /** 行附加 class（如离线高亮） */
    rowClass?: (row: T) => string
    /** 紧凑模式：减小单元格内边距 */
    dense?: boolean
    /** 复选框列宽 */
    selectWidth?: number
  }>(),
  {
    loading: false,
    selectable: false,
    rowKey: 'id',
    sortBy: '',
    sortOrder: null,
    selected: () => [],
    emptyTitle: '暂无数据',
    emptyDescription: '',
    emptyActionText: '',
    rowClass: undefined,
    dense: false,
    selectWidth: 44
  }
)

const emit = defineEmits<{
  (e: 'update:sortBy', key: string): void
  (e: 'update:sortOrder', order: SortOrder): void
  (e: 'update:selected', keys: Array<string | number>): void
  (e: 'row-click', row: T): void
  (e: 'empty-action'): void
}>()

const DEFAULT_COL_WIDTH = 150
const SKELETON_ROWS = 8
const selectionWidth = computed(() => Math.max(12, Math.min(64, props.selectWidth)))

/** 渲染字符串或 VNode 的单元格内容。 */
const CellNode: FunctionalComponent<{ content: string | VNode }> = (p) => p.content

/** 取行主键。 */
function keyOf(row: T): string | number {
  return row[props.rowKey] as string | number
}

/** 列宽数值（用于固定列偏移累计）。 */
function colWidth(col: ColumnDef<T>): number {
  return typeof col.width === 'number' ? col.width : DEFAULT_COL_WIDTH
}

/** 单元格原始值 → 展示内容。 */
function cellOf(col: ColumnDef<T>, row: T): string | VNode {
  const value = row[col.key]
  if (col.formatter) return col.formatter(value, row)
  if (value === null || value === undefined || value === '') return '—'
  return String(value)
}

/** 视口宽度（响应式隐藏列）。 */
const winWidth = ref(typeof window === 'undefined' ? 1920 : window.innerWidth)
function onResize(): void {
  winWidth.value = window.innerWidth
}

/** 当前可见列（按 hideBelow 过滤）。 */
const visibleColumns = computed(() =>
  props.columns.filter((col) => !col.hideBelow || winWidth.value >= col.hideBelow)
)

/** 预计算每行的展示内容（避免 formatter 重复执行）。 */
const viewRows = computed(() =>
  props.rows.map((row) => ({ row, cells: visibleColumns.value.map((col) => cellOf(col, row)) }))
)

interface LayoutCell {
  col: ColumnDef<T>
  leftPx?: number
  rightPx?: number
}

/** 计算固定列偏移：左侧从选择列之后累计，右侧从末尾累计。 */
const layout = computed<LayoutCell[]>(() => {
  const cells: LayoutCell[] = visibleColumns.value.map((col) => ({ col }))
  let left = props.selectable ? selectionWidth.value : 0
  for (const cell of cells) {
    if (cell.col.fixed === 'left') {
      cell.leftPx = left
      left += colWidth(cell.col)
    }
  }
  let right = 0
  for (let i = cells.length - 1; i >= 0; i -= 1) {
    const cell = cells[i]
    if (cell.col.fixed === 'right') {
      cell.rightPx = right
      right += colWidth(cell.col)
    }
  }
  return cells
})

/** 表格最小宽度（列宽之和 + 内边距）；容器较窄时启用横向滚动，避免列被压缩截断。 */
const tableMinWidth = computed(() => {
  const padding = props.dense ? 12 : 24
  const sum = layout.value.reduce((s, cell) => s + colWidth(cell.col) + padding, 0)
  return `${sum + (props.selectable ? selectionWidth.value : 0)}px`
})

/** 列/单元格样式（宽度、固定定位、对齐）。 */
function cellStyle(cell: LayoutCell): Record<string, string> {
  const style: Record<string, string> = {}
  const { col } = cell
  if (col.width) style.width = typeof col.width === 'number' ? `${col.width}px` : col.width
  else style.width = `${DEFAULT_COL_WIDTH}px`
  if (col.minWidth) style.minWidth = `${col.minWidth}px`
  if (col.align) style.textAlign = col.align
  if (col.fixed === 'left') {
    style.position = 'sticky'
    style.left = `${cell.leftPx ?? 0}px`
    style.zIndex = '2'
  }
  if (col.fixed === 'right') {
    style.position = 'sticky'
    style.right = `${cell.rightPx ?? 0}px`
    style.zIndex = '2'
  }
  return style
}

/* ---------------- 选择 ---------------- */
const selectedSet = computed(() => new Set(props.selected.map(String)))
const allChecked = computed(
  () => props.rows.length > 0 && props.rows.every((r) => selectedSet.value.has(String(keyOf(r))))
)
const someChecked = computed(
  () => props.selected.length > 0 && !allChecked.value
)

function toggleRow(row: T): void {
  const key = keyOf(row)
  const next = props.selected.filter((k) => String(k) !== String(key))
  if (next.length === props.selected.length) next.push(key)
  emit('update:selected', next)
}

function toggleAll(): void {
  emit('update:selected', allChecked.value ? [] : props.rows.map((r) => keyOf(r)))
}

/* ---------------- 排序 ---------------- */
function cycleSort(col: ColumnDef<T>): void {
  if (!col.sortable) return
  if (props.sortBy !== col.key) {
    emit('update:sortBy', col.key)
    emit('update:sortOrder', 'asc')
    return
  }
  const next: SortOrder = props.sortOrder === 'asc' ? 'desc' : props.sortOrder === 'desc' ? null : 'asc'
  emit('update:sortOrder', next)
  if (next === null) emit('update:sortBy', '')
}

function sortIcon(col: ColumnDef<T>) {
  if (!col.sortable) return null
  if (props.sortBy !== col.key || props.sortOrder === null) return PhCaretUpDown
  return props.sortOrder === 'asc' ? PhCaretUp : PhCaretDown
}

/* ---------------- 超长省略 tooltip ---------------- */
const tip = ref<{ show: boolean; x: number; y: number; text: string }>({
  show: false,
  x: 0,
  y: 0,
  text: ''
})

function onCellEnter(e: MouseEvent): void {
  const el = e.currentTarget as HTMLElement
  if (el.scrollWidth > el.clientWidth) {
    tip.value = { show: true, x: e.clientX + 12, y: e.clientY + 16, text: el.textContent ?? '' }
  }
}

function onCellLeave(): void {
  tip.value.show = false
}

onMounted(() => window.addEventListener('resize', onResize))
onBeforeUnmount(() => window.removeEventListener('resize', onResize))
</script>

<template>
  <div class="data-table" :class="{ 'is-refreshing': loading && rows.length > 0, 'is-dense': dense }">
    <div v-if="loading && rows.length === 0" class="data-table__scroll">
      <table class="data-table__table" :style="{ minWidth: tableMinWidth }">
        <thead>
          <tr>
            <th v-if="selectable" class="is-fixed-left" :style="{ width: selectionWidth + 'px' }"></th>
            <th v-for="cell in layout" :key="cell.col.key" :style="cellStyle(cell)">
              {{ cell.col.label }}
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in SKELETON_ROWS" :key="row" class="skeleton-row">
            <td v-if="selectable" class="is-fixed-left"></td>
            <td v-for="cell in layout" :key="cell.col.key" :style="cellStyle(cell)">
              <span class="skeleton-bar" />
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <div v-else-if="rows.length === 0" class="data-table__empty">
      <slot name="empty">
        <EmptyState
          :title="emptyTitle"
          :description="emptyDescription"
          :action-text="emptyActionText"
          @action="emit('empty-action')"
        />
      </slot>
    </div>

    <div v-else class="data-table__scroll">
      <table class="data-table__table" :style="{ minWidth: tableMinWidth }">
        <thead>
          <tr>
            <th v-if="selectable" class="is-fixed-left" :style="{ width: selectionWidth + 'px' }">
              <input
                type="checkbox"
                :checked="allChecked"
                :indeterminate.prop="someChecked"
                @change="toggleAll"
              />
            </th>
            <th
              v-for="cell in layout"
              :key="cell.col.key"
              :class="{
                'is-sortable': cell.col.sortable,
                'is-fixed': cell.col.fixed,
                [`align-${cell.col.align || 'left'}`]: true
              }"
              :style="cellStyle(cell)"
              @click="cycleSort(cell.col)"
            >
              <span class="th-inner">
                <slot :name="`header-${cell.col.key}`" :column="cell.col">{{ cell.col.label }}</slot>
                <component
                  :is="sortIcon(cell.col)"
                  v-if="sortIcon(cell.col)"
                  :size="12"
                  weight="bold"
                  class="th-sort"
                />
              </span>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="vr in viewRows"
            :key="String(keyOf(vr.row))"
            class="data-table__row"
            :class="rowClass ? rowClass(vr.row) : ''"
            @click="emit('row-click', vr.row)"
          >
            <td v-if="selectable" class="is-fixed is-fixed-left" @click.stop>
              <input
                type="checkbox"
                :checked="selectedSet.has(String(keyOf(vr.row)))"
                @change="toggleRow(vr.row)"
              />
            </td>
            <td
              v-for="(cell, ci) in layout"
              :key="cell.col.key"
              :class="{
                'is-fixed': cell.col.fixed,
                'is-fixed-left': cell.col.fixed === 'left',
                'is-fixed-right': cell.col.fixed === 'right',
                [`align-${cell.col.align || 'left'}`]: true
              }"
              :style="cellStyle(cell)"
            >
              <slot :name="`cell-${cell.col.key}`" :row="vr.row" :value="vr.row[cell.col.key]">
                <CellNode v-if="isVNode(vr.cells[ci])" :content="vr.cells[ci]" />
                <span v-else class="cell-text" @mouseenter="onCellEnter" @mouseleave="onCellLeave">
                  {{ vr.cells[ci] }}
                </span>
              </slot>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <Teleport to="body">
      <div
        v-if="tip.show"
        class="data-table__tip"
        :style="{ left: tip.x + 'px', top: tip.y + 'px' }"
      >
        {{ tip.text }}
      </div>
    </Teleport>
  </div>
</template>

<style scoped>
.data-table {
  width: 100%;
}
/* 已有数据时的手动刷新：保留数据、轻微降透明度提示刷新中（避免骨架闪烁） */
.data-table.is-refreshing .data-table__scroll {
  opacity: 0.72;
  transition: opacity 0.15s ease;
  pointer-events: none;
}
.data-table__scroll {
  width: 100%;
  overflow-x: auto;
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  box-shadow: var(--shadow-sm);
}
.data-table__table {
  width: 100%;
  border-collapse: separate;
  border-spacing: 0;
  table-layout: fixed;
}
.data-table__table th,
.data-table__table td {
  height: var(--row-height);
  padding: 0 var(--space-3);
  text-align: start;
  font-size: var(--fs-body);
  color: var(--text-primary);
  border-bottom: 1px solid var(--border);
  background: inherit;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.data-table__table thead th {
  position: sticky;
  top: 0;
  z-index: 1;
  background: var(--bg-header);
  color: var(--text-secondary);
  font-weight: var(--fw-semibold, 600);
  letter-spacing: 0.01em;
  user-select: none;
}
.align-center {
  text-align: center;
}
.align-right {
  text-align: end;
}
.is-sortable {
  cursor: pointer;
}
.th-inner {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
}
.th-sort {
  color: var(--text-tertiary);
}

/* 固定列（毛玻璃：半透明 + 模糊 + 投影分隔，滚动时浮于内容之上不干扰阅读） */
.is-fixed {
  position: sticky;
  z-index: 2;
  backdrop-filter: blur(8px);
  -webkit-backdrop-filter: blur(8px);
}
.is-fixed-left {
  inset-inline-start: 0;
  box-shadow: 2px 0 6px -3px rgba(0, 0, 0, 0.18);
}
.is-fixed-right {
  box-shadow: -2px 0 6px -3px rgba(0, 0, 0, 0.18);
}
/* 高优先级覆盖 `.data-table__table td { background: inherit }` */
.data-table__table td.is-fixed,
.data-table__table th.is-fixed {
  background: color-mix(in srgb, var(--bg-surface) 88%, transparent);
}
.data-table__table thead th.is-fixed {
  background: var(--bg-header);
  backdrop-filter: none;
  -webkit-backdrop-filter: none;
}

/* 斑马纹 */
.data-table__row:nth-child(even),
.data-table__row:nth-child(even) .is-fixed {
  background: var(--bg-muted);
}
.data-table__table .data-table__row:nth-child(even) td.is-fixed {
  background: color-mix(in srgb, var(--bg-muted) 88%, transparent);
}
/* hover 高亮 */
.data-table__row:hover,
.data-table__row:hover .is-fixed {
  background: var(--bg-row-hover, var(--bg-hover));
}
.data-table__table .data-table__row:hover td.is-fixed {
  background: color-mix(in srgb, var(--bg-row-hover, var(--bg-hover)) 90%, transparent);
}
.data-table.is-dense .data-table__table th,
.data-table.is-dense .data-table__table td {
  padding-inline: 6px;
}
.data-table__row {
  transition: background-color var(--transition-fast);
}

.cell-text {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.data-table__table td input[type='checkbox'] {
  width: 16px;
  height: 16px;
  cursor: pointer;
  accent-color: var(--color-primary);
}

/* 骨架屏 */
.skeleton-row td {
  background: var(--bg-surface);
}
.skeleton-bar {
  display: block;
  height: 12px;
  border-radius: var(--radius-sm);
  background: linear-gradient(90deg, var(--bg-skeleton) 25%, var(--bg-hover) 37%, var(--bg-skeleton) 63%);
  background-size: 400% 100%;
  animation: skeleton-shimmer 1.2s ease-in-out infinite;
}
@keyframes skeleton-shimmer {
  0% {
    background-position: 100% 50%;
  }
  100% {
    background-position: 0 50%;
  }
}
@media (prefers-reduced-motion: reduce) {
  .skeleton-bar {
    animation: none;
  }
}

.data-table__empty {
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
}

/* tooltip */
.data-table__tip {
  position: fixed;
  z-index: 9998;
  max-width: 360px;
  padding: var(--space-1) var(--space-2);
  border-radius: var(--radius-sm);
  background: var(--text-primary);
  color: var(--bg-surface);
  font-size: var(--fs-small);
  line-height: var(--lh-small);
  pointer-events: none;
  box-shadow: var(--shadow-md);
}
</style>
