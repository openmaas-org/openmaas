<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/**
 * FormDialog 统一表单对话框骨架。
 *
 * - 固定 header/footer，仅 body 滚动，展开高级选项时按钮不漂移；
 * - 统一 Esc 关闭、焦点循环、打开时锁定页面滚动、关闭后恢复焦点；
 * - 外层遮罩与 Teleport/Transition 由调用方保留，便于渐进迁移；
 * - body 插槽内部保留各页面自身的 `.dialog__body` 内边距，避免重置业务布局。
 */
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { PhX } from '@phosphor-icons/vue'
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{
  /** 标题 */
  title: string
  /** 副标题 */
  subtitle?: string
  /** 宽度（CSS 值） */
  width?: string
  /** 提交中：禁止关闭 */
  busy?: boolean
}>(), { subtitle: '', width: '560px', busy: false })

const emit = defineEmits<{ (e: 'close'): void }>()

const root = ref<HTMLElement | null>(null)
const body = ref<HTMLElement | null>(null)
const titleId = `dialog-title-${Math.random().toString(36).slice(2, 9)}`
let previousActive: HTMLElement | null = null

/** 页面滚动锁定计数（支持嵌套对话框）。 */
let scrollLockCount = 0
let previousOverflow = ''

function lockScroll(): void {
  if (scrollLockCount === 0) {
    previousOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
  }
  scrollLockCount += 1
}

function unlockScroll(): void {
  scrollLockCount = Math.max(0, scrollLockCount - 1)
  if (scrollLockCount === 0) {
    document.body.style.overflow = previousOverflow
  }
}

const FOCUSABLE = 'input:not([disabled]), select:not([disabled]), textarea:not([disabled]), button:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])'

/** 获取对话框内可聚焦元素。 */
function focusables(): HTMLElement[] {
  if (!root.value) return []
  return Array.from(root.value.querySelectorAll<HTMLElement>(FOCUSABLE))
    .filter((el) => el.offsetParent !== null)
}

/** 关闭（busy 时忽略）。 */
function requestClose(): void {
  if (!props.busy) emit('close')
}

function onKeydown(e: KeyboardEvent): void {
  if (e.key === 'Escape') {
    e.preventDefault()
    requestClose()
    return
  }
  if (e.key !== 'Tab') return
  const items = focusables()
  if (!items.length) {
    e.preventDefault()
    root.value?.focus()
    return
  }
  const first = items[0]
  const last = items[items.length - 1]
  if (e.shiftKey && document.activeElement === first) {
    e.preventDefault()
    last.focus()
  } else if (!e.shiftKey && document.activeElement === last) {
    e.preventDefault()
    first.focus()
  }
}

onMounted(async () => {
  previousActive = document.activeElement as HTMLElement | null
  lockScroll()
  window.addEventListener('keydown', onKeydown)
  await nextTick()
  const first = body.value?.querySelector<HTMLElement>(FOCUSABLE)
  ;(first || root.value)?.focus()
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  unlockScroll()
  if (previousActive?.isConnected) previousActive.focus()
})
</script>

<template>
  <section
    ref="root"
    class="dialog-shell"
    :style="{ width }"
    role="dialog"
    aria-modal="true"
    :aria-labelledby="titleId"
    tabindex="-1"
  >
    <header class="dialog-shell__header">
      <div class="dialog-shell__titles">
        <h3 :id="titleId" class="dialog-shell__title">{{ title }}</h3>
        <p v-if="subtitle" class="dialog-shell__subtitle">{{ subtitle }}</p>
        <slot name="header-extra" />
      </div>
      <button class="dialog-shell__close" type="button" :disabled="busy" :aria-label="tt('common.close', '关闭')" @click="requestClose">
        <PhX :size="16" weight="bold" />
      </button>
    </header>
    <div ref="body" class="dialog-shell__body">
      <slot />
    </div>
    <footer v-if="$slots.footer" class="dialog-shell__footer">
      <slot name="footer" />
    </footer>
  </section>
</template>

<style scoped>
.dialog-shell {
  display: flex;
  flex-direction: column;
  max-width: calc(100vw - var(--space-8));
  max-height: calc(100dvh - var(--space-8));
  overflow: hidden;
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}
.dialog-shell:focus { outline: none; }
.dialog-shell__header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  flex: none;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--border);
}
.dialog-shell__titles { min-width: 0; }
.dialog-shell__title {
  margin: 0;
  font-size: var(--fs-h3);
  font-weight: var(--fw-semibold);
  color: var(--text-primary);
}
.dialog-shell__subtitle {
  margin: 2px 0 0;
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.dialog-shell__close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 28px;
  height: 28px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
}
.dialog-shell__close:hover:not(:disabled) { background: var(--bg-hover); color: var(--text-primary); }
.dialog-shell__close:disabled { opacity: 0.5; cursor: not-allowed; }
.dialog-shell__body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
}
.dialog-shell__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-3);
  flex: none;
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border);
  background: var(--bg-elevated);
}
</style>
