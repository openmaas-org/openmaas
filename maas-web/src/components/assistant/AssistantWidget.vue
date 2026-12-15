<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AssistantWidget 智伴悬浮助手：悬浮球 + 面板 + 拖拽/吸附/快捷键。
 *
 * Ctrl+Shift+H 展开/收起；最小化后显示未读红点；面板毛玻璃半透明。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  PhClockCounterClockwise,
  PhCopy,
  PhDownloadSimple,
  PhGear,
  PhMinus,
  PhPlus,
  PhRobot,
  PhX
} from '@phosphor-icons/vue'
import { useAssistantStore } from '@/stores/assistant'
import { useToast } from '@/composables/useToast'
import { copyText } from '@/utils/clipboard'
import { downloadMarkdown, exportFilename, toMarkdown } from './exportMarkdown'
import { useAssistantDrag } from './useAssistantDrag'
import AssistantPanel from './AssistantPanel.vue'
import AssistantSettings from './AssistantSettings.vue'
import { tt } from '@/utils/i18nText'

const store = useAssistantStore()
const toast = useToast()
const historyOpen = ref(false)
const settingsOpen = ref(false)

const panelSize = computed(() => (store.visible
  ? { width: 360, height: 600 }
  : { width: 48, height: 48 }))

const { pos, moved, onPointerDown, clampToViewport } = useAssistantDrag(
  () => panelSize.value,
  store.position,
  (p) => store.savePos(p)
)

// 面板比悬浮球大：展开后夹取到视口内，避免超出屏幕
watch(
  () => store.visible,
  async (visible) => {
    if (visible) {
      await nextTick()
      clampToViewport(panelSize.value)
      store.savePos({ ...pos.value })
    }
  }
)

const canExport = computed(() => store.messages.length > 0)

/** 复制整段会话为 Markdown。 */
async function copyConversation(): Promise<void> {
  const md = toMarkdown(store.activeConversation ?? null, store.messages)
  if (!md) {
    toast.error(tt('assistant.exportEmpty', '暂无可导出内容'))
    return
  }
  const ok = await copyText(md)
  if (ok) toast.success(tt('assistant.copied', '已复制'))
  else toast.error(tt('assistant.error', '调用失败'))
}

/** 下载会话为 Markdown 文件。 */
function exportConversation(): void {
  const md = toMarkdown(store.activeConversation ?? null, store.messages)
  if (!md) {
    toast.error(tt('assistant.exportEmpty', '暂无可导出内容'))
    return
  }
  downloadMarkdown(exportFilename(store.activeConversation ?? null), md)
  toast.success(tt('assistant.exported', '已导出'))
}

function onBallClick(): void {
  if (moved.value) return
  store.open()
}

function onKeydown(e: KeyboardEvent): void {
  if (e.ctrlKey && e.shiftKey && (e.key === 'H' || e.key === 'h')) {
    e.preventDefault()
    store.toggle()
  }
}

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  if (!store.position) {
    clampToViewport(panelSize.value)
    store.savePos({ ...pos.value })
  }
})
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <div class="assistant" :style="{ left: `${pos.left}px`, top: `${pos.top}px` }">
    <!-- 悬浮球（未展开） -->
    <button
      v-if="!store.visible"
      class="assistant__ball"
      type="button"
      :title="tt('assistant.open', '智伴（Ctrl+Shift+H）')"
      @pointerdown="onPointerDown"
      @click="onBallClick"
    >
      <PhRobot :size="24" weight="duotone" />
      <span v-if="store.unread > 0" class="assistant__badge">{{ store.unread > 99 ? '99+' : store.unread }}</span>
    </button>

    <!-- 展开面板 -->
    <section v-else class="assistant__panel">
      <header class="assistant__header" @pointerdown="onPointerDown">
        <PhRobot :size="16" weight="duotone" />
        <span class="assistant__title">{{ tt('assistant.title', '智伴') }}</span>
        <button
          v-if="canExport"
          class="assistant__icon"
          type="button"
          :title="tt('assistant.copy', '复制')"
          @click="copyConversation()"
        >
          <PhCopy :size="15" />
        </button>
        <button
          v-if="canExport"
          class="assistant__icon"
          type="button"
          :title="tt('assistant.export', '导出')"
          @click="exportConversation()"
        >
          <PhDownloadSimple :size="15" />
        </button>
        <button class="assistant__icon" type="button" :title="tt('assistant.newChat', '新会话')" @click="store.newConversation()">
          <PhPlus :size="15" />
        </button>
        <button
          class="assistant__icon"
          type="button"
          :title="tt('assistant.history', '历史会话')"
          :class="{ 'is-active': historyOpen }"
          @click="historyOpen = !historyOpen"
        >
          <PhClockCounterClockwise :size="15" />
        </button>
        <button
          class="assistant__icon"
          type="button"
          :title="tt('assistant.settings.title', '模型配置')"
          :class="{ 'is-active': settingsOpen }"
          @click="settingsOpen = !settingsOpen"
        >
          <PhGear :size="15" />
        </button>
        <button class="assistant__icon" type="button" :title="tt('assistant.minimize', '最小化')" @click="store.close()">
          <PhMinus :size="15" />
        </button>
        <button class="assistant__icon" type="button" :title="tt('assistant.close', '关闭')" @click="store.close()">
          <PhX :size="15" />
        </button>
      </header>
      <AssistantSettings v-if="settingsOpen" @close="settingsOpen = false" @saved="settingsOpen = false" />
      <AssistantPanel :history-open="historyOpen" />
    </section>
  </div>
</template>

<style scoped>
.assistant {
  position: fixed;
  z-index: 2000;
}
.assistant__ball {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 48px;
  height: 48px;
  border: 1px solid var(--border);
  border-radius: 50%;
  background: color-mix(in srgb, var(--bg-elevated) 82%, transparent);
  backdrop-filter: blur(8px);
  color: var(--color-primary);
  cursor: grab;
  box-shadow: var(--shadow-lg);
  transition: opacity var(--transition-fast);
}
.assistant__ball:hover {
  opacity: 1;
  background: var(--bg-elevated);
}
.assistant__badge {
  position: absolute;
  top: -4px;
  right: -4px;
  min-width: 18px;
  height: 18px;
  padding: 0 4px;
  border-radius: 9px;
  background: var(--color-danger);
  color: #fff;
  font-size: 11px;
  line-height: 18px;
  text-align: center;
}
.assistant__panel {
  display: flex;
  flex-direction: column;
  width: 360px;
  height: 600px;
  max-height: calc(100vh - 32px);
  border: 1px solid var(--border);
  border-radius: 12px;
  background: color-mix(in srgb, var(--bg-elevated) 90%, transparent);
  backdrop-filter: blur(8px);
  box-shadow: var(--shadow-lg);
  overflow: hidden;
  opacity: 0.96;
  transition: opacity var(--transition-fast);
}
.assistant__panel:hover {
  opacity: 1;
}
.assistant__header {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--border);
  cursor: grab;
  color: var(--color-primary);
}
.assistant__title {
  flex: 1;
  font-size: var(--fs-small);
  font-weight: var(--fw-semibold);
  color: var(--text-primary);
}
.assistant__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
}
.assistant__icon:hover,
.assistant__icon.is-active {
  background: var(--bg-hover);
  color: var(--text-primary);
}
</style>
