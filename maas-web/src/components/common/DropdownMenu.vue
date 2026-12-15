<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * DropdownMenu 行操作「更多」菜单 —— 对照规划文档 §2.2 行操作（⋯ 收纳次要操作）
 *
 * 弹层 Teleport 到 body 并使用 fixed 定位，避免被表格单元格的 overflow:hidden 裁剪。
 */
import { nextTick, onBeforeUnmount, reactive, ref, type Component } from 'vue'

export interface DropdownItem {
  key: string
  label: string
  danger?: boolean
  icon?: Component
}

const props = defineProps<{ items: DropdownItem[] }>()
const emit = defineEmits<{ (e: 'select', key: string): void }>()

const open = ref(false)
const trigger = ref<HTMLElement | null>(null)
const panel = ref<HTMLElement | null>(null)
const pos = reactive({ top: 0, right: 0 })

function place(): void {
  const el = trigger.value
  if (!el) return
  const rect = el.getBoundingClientRect()
  const panelHeight = panel.value?.offsetHeight ?? 0
  const below = rect.bottom + 4
  // 空间不足时向上翻转，避免溢出视口底部
  pos.top = panelHeight && below + panelHeight > window.innerHeight - 8
    ? Math.max(8, rect.top - panelHeight - 4)
    : below
  pos.right = Math.max(8, window.innerWidth - rect.right)
}

function toggle(): void {
  open.value = !open.value
  if (open.value) {
    void nextTick(place)
    window.addEventListener('scroll', close, true)
    window.addEventListener('resize', place)
  } else {
    detach()
  }
}

function close(): void {
  open.value = false
  detach()
}

function detach(): void {
  window.removeEventListener('scroll', close, true)
  window.removeEventListener('resize', place)
}

function pick(key: string): void {
  close()
  trigger.value?.focus()
  emit('select', key)
}

/** 键盘打开并聚焦首项。 */
function openAndFocus(): void {
  if (!open.value) toggle()
  void nextTick(() => focusItem(0))
}

/** 聚焦第 idx 个菜单项。 */
function focusItem(idx: number): void {
  const lis = panel.value?.querySelectorAll<HTMLElement>('li')
  if (!lis || lis.length === 0) return
  const i = (idx + lis.length) % lis.length
  lis[i].focus()
}

/** 菜单键盘导航。 */
function onKeydown(e: KeyboardEvent): void {
  const lis = Array.from(panel.value?.querySelectorAll<HTMLElement>('li') ?? [])
  const current = lis.findIndex((el) => el === document.activeElement)
  if (e.key === 'ArrowDown') { e.preventDefault(); focusItem(current + 1) }
  else if (e.key === 'ArrowUp') { e.preventDefault(); focusItem(current - 1) }
  else if (e.key === 'Home') { e.preventDefault(); focusItem(0) }
  else if (e.key === 'End') { e.preventDefault(); focusItem(lis.length - 1) }
  else if (e.key === 'Escape') { e.preventDefault(); close(); trigger.value?.focus() }
  else if (e.key === 'Tab') { close() }
}

function onDocClick(e: MouseEvent): void {
  const target = e.target as Node
  if (trigger.value?.contains(target)) return
  if (panel.value?.contains(target)) return
  close()
}

document.addEventListener('mousedown', onDocClick)
onBeforeUnmount(() => {
  document.removeEventListener('mousedown', onDocClick)
  detach()
})

// props 仅用于模板渲染 items
void props
</script>

<template>
  <span class="dropdown">
    <button
      ref="trigger"
      class="dropdown__trigger"
      type="button"
      aria-label="more"
      aria-haspopup="menu"
      :aria-expanded="open"
      @click="toggle"
      @keydown.down.prevent="openAndFocus"
      @keydown.esc="close"
    >
      <slot name="trigger">⋯</slot>
    </button>
    <Teleport to="body">
      <ul
        v-if="open"
        ref="panel"
        class="dropdown__panel"
        role="menu"
        :style="{ top: pos.top + 'px', right: pos.right + 'px' }"
        @keydown="onKeydown"
      >
        <li
          v-for="item in items"
          :key="item.key"
          role="menuitem"
          tabindex="-1"
          class="dropdown__item"
          :class="{ 'is-danger': item.danger }"
          @click="pick(item.key)"
          @keydown.enter.prevent="pick(item.key)"
          @keydown.space.prevent="pick(item.key)"
        >
          <component :is="item.icon" v-if="item.icon" :size="14" class="dropdown__item-icon" />
          <span>{{ item.label }}</span>
        </li>
      </ul>
    </Teleport>
  </span>
</template>

<style scoped>
.dropdown {
  position: relative;
  display: inline-block;
}
.dropdown__trigger {
  border: none;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  border-radius: var(--radius-sm);
  width: 26px;
  height: 26px;
}
.dropdown__trigger:hover {
  background: var(--bg-hover);
  color: var(--text-primary);
}
.dropdown__item {
  display: flex;
  align-items: center;
  gap: 8px;
}
.dropdown__item-icon {
  flex: none;
  color: currentColor;
}
.dropdown__panel {
  position: fixed;
  z-index: 3000;
  min-width: 120px;
  margin: 0;
  padding: var(--space-1);
  list-style: none;
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-md);
}
.dropdown__panel li {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  font-size: var(--fs-body);
  color: var(--text-primary);
  cursor: pointer;
  white-space: nowrap;
}
.dropdown__panel li:hover {
  background: var(--bg-hover);
}
.dropdown__panel li.is-danger {
  color: var(--color-danger);
}
</style>
