<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * ConfirmDialog 二次确认对话框 —— 对照规划文档 §3 流程 2/5、§2.0 确认机制
 *
 * 支持 Esc 关闭、Enter 确认、焦点锁定（Tab 循环）、打开时锁定 body 滚动。
 * 不可逆操作（删除/取消）传 danger=true，确认按钮为危险色。
 */
import { nextTick, ref, watch } from 'vue'
import { PhX } from '@phosphor-icons/vue'
import { tt } from '@/utils/i18nText'

const props = withDefaults(
  defineProps<{
    visible: boolean
    title: string
    message: string
    confirmText?: string
    cancelText?: string
    danger?: boolean
  }>(),
  { confirmText: '', cancelText: '', danger: false }
)

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'confirm'): void
  (e: 'cancel'): void
}>()

const dialog = ref<HTMLElement | null>(null)
const confirmBtn = ref<HTMLElement | null>(null)
let lastActive: HTMLElement | null = null

function close(): void {
  emit('update:visible', false)
  emit('cancel')
}

function confirm(): void {
  emit('confirm')
}

function focusables(): HTMLElement[] {
  if (!dialog.value) return []
  const selector = 'button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'
  return Array.from(dialog.value.querySelectorAll<HTMLElement>(selector)).filter(
    (el) => !el.hasAttribute('disabled')
  )
}

/** 键盘：Esc 关闭、Enter 确认、Tab 焦点循环。 */
function onKeydown(e: KeyboardEvent): void {
  if (e.key === 'Escape') {
    e.preventDefault()
    close()
    return
  }
  if (e.key === 'Enter') {
    // 焦点在按钮/输入上时交给元素原生行为，避免重复触发确认
    const el = document.activeElement
    if (el instanceof HTMLButtonElement || el instanceof HTMLInputElement) return
    e.preventDefault()
    confirm()
    return
  }
  if (e.key === 'Tab') {
    const items = focusables()
    if (items.length === 0) return
    const first = items[0]
    const last = items[items.length - 1]
    const active = document.activeElement as HTMLElement | null
    if (e.shiftKey && (active === first || !dialog.value?.contains(active))) {
      e.preventDefault()
      last.focus()
    } else if (!e.shiftKey && active === last) {
      e.preventDefault()
      first.focus()
    }
  }
}

watch(
  () => props.visible,
  async (open) => {
    if (open) {
      lastActive = document.activeElement as HTMLElement | null
      document.body.style.overflow = 'hidden'
      document.addEventListener('keydown', onKeydown)
      await nextTick()
      confirmBtn.value?.focus()
    } else {
      document.body.style.overflow = ''
      document.removeEventListener('keydown', onKeydown)
      lastActive?.focus()
    }
  }
)
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="close">
        <div
          ref="dialog"
          class="dialog"
          role="dialog"
          aria-modal="true"
          :aria-label="title"
        >
          <header class="dialog__header">
            <h3 class="dialog__title">{{ title }}</h3>
            <button class="dialog__close" type="button" aria-label="close" @click="close">
              <PhX :size="16" weight="bold" />
            </button>
          </header>
          <div class="dialog__body">
            <p class="dialog__message">{{ message }}</p>
          </div>
          <footer class="dialog__footer">
            <button type="button" class="btn btn--ghost" @click="close">
              {{ cancelText || tt('common.cancel', '取消') }}
            </button>
            <button
              type="button"
              ref="confirmBtn"
              class="btn"
              :class="danger ? 'btn--danger' : 'btn--primary'"
              @click="confirm"
            >
              {{ confirmText || tt('common.confirm', '确认') }}
            </button>
          </footer>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.dialog-overlay {
  position: fixed;
  inset: 0;
  z-index: 1300;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--overlay);
}
.dialog {
  width: 420px;
  max-width: calc(100vw - var(--space-8));
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}
.dialog__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--border);
}
.dialog__title {
  margin: 0;
  font-size: var(--fs-h3);
  line-height: var(--lh-h3);
  font-weight: var(--fw-semibold);
  color: var(--text-primary);
}
.dialog__close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
}
.dialog__close:hover {
  background: var(--bg-hover);
  color: var(--text-primary);
}
.dialog__body {
  padding: var(--space-5);
}
.dialog__message {
  margin: 0;
  font-size: var(--fs-body);
  line-height: var(--lh-body);
  color: var(--text-secondary);
  word-break: break-word;
}
.dialog__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border);
}
.btn {
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  font-size: var(--fs-body);
  font-weight: var(--fw-medium);
  cursor: pointer;
  transition: background-color var(--transition-fast), border-color var(--transition-fast);
}
.btn--ghost {
  background: var(--bg-surface);
  border-color: var(--border);
  color: var(--text-primary);
}
.btn--ghost:hover {
  border-color: var(--border-strong);
}
.btn--primary {
  background: var(--color-primary);
  color: var(--color-text-inverse);
}
.btn--primary:hover {
  background: var(--color-primary-hover);
}
.btn--danger {
  background: var(--color-danger);
  color: #ffffff;
}
.btn--danger:hover {
  filter: brightness(0.94);
}

.dialog-enter-active,
.dialog-leave-active {
  transition: opacity var(--transition-normal);
}
.dialog-enter-from,
.dialog-leave-to {
  opacity: 0;
}
</style>
