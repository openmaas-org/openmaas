<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * InfoHint 参数/指标说明 ⓘ
 *
 * 一级：一句话解释（text）
 * 二级：点击/悬停展示 作用 + 推荐范围（detail）
 * 三级：「了解更多」链接（link）
 *
 * 气泡经 Teleport 挂到 body 且 position: fixed，避免被表格/卡片 overflow 裁剪；
 * 打开时按触发器位置定位并做视口边界收敛，滚动/缩放时实时跟随。
 */
import { nextTick, onBeforeUnmount, ref } from 'vue'

const props = withDefaults(
  defineProps<{
    text: string
    detail?: string
    link?: string
    linkText?: string
    /** 气泡方向 */
    placement?: 'top' | 'bottom'
  }>(),
  { detail: '', link: '', linkText: '', placement: 'top' }
)

const open = ref(false)
const root = ref<HTMLElement | null>(null)
const pop = ref<HTMLElement | null>(null)
const pos = ref<{ top: number; left: number }>({ top: 0, left: 0 })
let hideTimer: number | undefined

/** 按触发器与气泡尺寸计算 fixed 坐标，并收敛到视口内。 */
async function reposition(): Promise<void> {
  const el = root.value
  if (!el) return
  const rect = el.getBoundingClientRect()
  await nextTick()
  const width = pop.value?.offsetWidth ?? 240
  const height = pop.value?.offsetHeight ?? 80
  const margin = 8
  const vw = window.innerWidth
  let left = rect.left + rect.width / 2 - width / 2
  left = Math.max(margin, Math.min(left, vw - width - margin))
  let top = props.placement === 'bottom' ? rect.bottom + 6 : rect.top - height - 6
  if (top < margin) {
    top = rect.bottom + 6
  }
  pos.value = { top, left }
}

function show(): void {
  window.clearTimeout(hideTimer)
  open.value = true
  void reposition()
}

function scheduleHide(): void {
  window.clearTimeout(hideTimer)
  hideTimer = window.setTimeout(() => { open.value = false }, 120)
}

function toggle(): void {
  if (open.value) {
    open.value = false
  } else {
    show()
  }
}

function onDocClick(e: MouseEvent): void {
  const target = e.target as Node
  if (open.value && root.value && !root.value.contains(target)
    && pop.value && !pop.value.contains(target)) {
    open.value = false
  }
}

function onReflow(): void {
  if (open.value) void reposition()
}

document.addEventListener('click', onDocClick)
window.addEventListener('scroll', onReflow, true)
window.addEventListener('resize', onReflow)
onBeforeUnmount(() => {
  document.removeEventListener('click', onDocClick)
  window.removeEventListener('scroll', onReflow, true)
  window.removeEventListener('resize', onReflow)
  window.clearTimeout(hideTimer)
})
</script>

<template>
  <span ref="root" class="info-hint" @mouseenter="show" @mouseleave="scheduleHide">
    <button class="info-hint__icon" type="button" :aria-label="text" @click.stop="toggle">i</button>
    <Teleport to="body">
      <Transition name="hint">
        <span v-if="open" ref="pop" class="info-hint__popover"
          :style="{ top: `${pos.top}px`, left: `${pos.left}px` }"
          @mouseenter="show" @mouseleave="scheduleHide">
          <span class="info-hint__text">{{ text }}</span>
          <span v-if="detail" class="info-hint__detail">{{ detail }}</span>
          <a v-if="link" class="info-hint__link" :href="link" target="_blank" rel="noopener noreferrer">
            {{ linkText || '了解更多' }} →
          </a>
        </span>
      </Transition>
    </Teleport>
  </span>
</template>

<style scoped>
.info-hint {
  position: relative;
  display: inline-flex;
  align-items: center;
  vertical-align: middle;
}
.info-hint__icon {
  width: 14px;
  height: 14px;
  margin-left: 4px;
  border-radius: 50%;
  border: 1px solid var(--border);
  background: var(--bg-surface);
  color: var(--text-tertiary);
  font-size: 10px;
  line-height: 1;
  font-style: italic;
  cursor: help;
  padding: 0;
}
.info-hint__icon:hover {
  border-color: var(--color-primary);
  color: var(--color-primary);
}
/* Teleport 到 body：fixed 定位，不受表格 overflow 影响 */
.info-hint__popover {
  position: fixed;
  z-index: 9999;
  width: 240px;
  max-width: calc(100vw - 16px);
  padding: var(--space-2) var(--space-3);
  display: flex;
  flex-direction: column;
  gap: 4px;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-elevated);
  box-shadow: var(--shadow-lg);
  font-size: var(--fs-small);
  color: var(--text-secondary);
  white-space: normal;
  text-align: left;
  font-weight: normal;
}
.info-hint__text {
  color: var(--text-primary);
}
.info-hint__detail {
  color: var(--text-secondary);
  word-break: break-all;
}
.info-hint__link {
  color: var(--color-primary);
  text-decoration: none;
}
.hint-enter-active,
.hint-leave-active {
  transition: opacity 0.12s ease;
}
.hint-enter-from,
.hint-leave-to {
  opacity: 0;
}
</style>
