<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * Modal 通用弹窗（可访问）——Esc 关闭、遮罩关闭、焦点管理、aria-modal。
 *
 * 用法：<Modal :visible="v" title="…" size="lg" @close="v=false">…</Modal>
 */
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { PhX } from '@phosphor-icons/vue'

const props = withDefaults(defineProps<{
  visible: boolean
  title?: string
  /** 尺寸：sm/md/lg */
  size?: 'sm' | 'md' | 'lg' | 'xl'
  /** 是否允许遮罩/Esc 关闭（默认 true；注意 Boolean 属性缺省会被归一为 false，故显式默认） */
  closable?: boolean
}>(), { size: 'md', closable: true })

const emit = defineEmits<{ (e: 'close'): void; (e: 'update:visible', value: boolean): void }>()

const root = ref<HTMLElement | null>(null)
let lastActive: HTMLElement | null = null

function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape' && props.closable !== false) requestClose()
  if (e.key === 'Tab' && root.value) {
    const focusables = root.value.querySelectorAll<HTMLElement>(
      'button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'
    )
    if (!focusables.length) return
    const first = focusables[0]
    const last = focusables[focusables.length - 1]
    if (e.shiftKey && document.activeElement === first) {
      e.preventDefault()
      last.focus()
    } else if (!e.shiftKey && document.activeElement === last) {
      e.preventDefault()
      first.focus()
    }
  }
}

function requestClose(): void {
  if (props.closable !== false) {
    emit('update:visible', false)
    emit('close')
  }
}

watch(
  () => props.visible,
  (open) => {
    if (open) {
      lastActive = document.activeElement as HTMLElement
      window.addEventListener('keydown', onKey)
      void nextTick(() => {
        const f = root.value?.querySelector<HTMLElement>(
          'button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'
        )
        f?.focus()
      })
    } else {
      window.removeEventListener('keydown', onKey)
      lastActive?.focus?.()
    }
  }
)

onBeforeUnmount(() => window.removeEventListener('keydown', onKey))
</script>

<template>
  <Teleport to="body">
    <Transition name="modal">
      <div v-if="visible" class="modal-overlay" @mousedown.self="requestClose">
        <div
          ref="root"
          class="modal"
          :class="`modal--${size || 'md'}`"
          role="dialog"
          aria-modal="true"
          :aria-label="title"
        >
          <header class="modal__header">
            <h3 class="modal__title">{{ title }}</h3>
            <button v-if="closable !== false" class="modal__close" type="button" aria-label="close" @click="requestClose">
              <PhX :size="16" weight="bold" />
            </button>
          </header>
          <div class="modal__body">
            <slot />
          </div>
          <footer v-if="$slots.footer" class="modal__footer">
            <slot name="footer" />
          </footer>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.modal-overlay {
  position: fixed;
  inset: 0;
  z-index: 1100;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--overlay);
}
.modal {
  width: 520px;
  max-width: calc(100vw - var(--space-8));
  max-height: calc(100vh - var(--space-8));
  display: flex;
  flex-direction: column;
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}
.modal--sm { width: 400px; }
.modal--lg { width: 760px; }
.modal--xl { width: min(1180px, calc(100vw - var(--space-8))); }
.modal__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--border);
}
.modal__title {
  margin: 0;
  font-size: var(--fs-h3);
  font-weight: var(--fw-semibold);
  color: var(--text-primary);
}
.modal__close {
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-sm);
}
.modal__close:hover { background: var(--bg-hover); }
.modal__body {
  padding: var(--space-5);
  overflow: auto;
}
.modal__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border);
}
.modal-enter-active,
.modal-leave-active { transition: opacity var(--transition-normal); }
.modal-enter-from,
.modal-leave-to { opacity: 0; }
@media (prefers-reduced-motion: reduce) {
  .modal-enter-active,
  .modal-leave-active { transition: none; }
}
</style>
