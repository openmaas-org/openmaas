<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AssistantPanel 智伴会话面板：历史列表 + 消息区 + 输入区。
 */
import { computed, nextTick, ref, watch } from 'vue'
import { PhPaperPlaneRight, PhStop, PhTrash } from '@phosphor-icons/vue'
import { useAssistantStore } from '@/stores/assistant'
import { useLocale } from '@/composables/useLocale'
import AssistantMessage from './AssistantMessage.vue'
import { pagePrompts } from './guidance'
import { tt } from '@/utils/i18nText'

defineProps<{ historyOpen: boolean }>()

const store = useAssistantStore()
const { formatDate } = useLocale()
const input = ref('')
const scroller = ref<HTMLElement | null>(null)

/** 当前页一句话引导提示词（点击直接提问）。 */
const prompts = computed(() => pagePrompts(store.context))

watch(
  () => store.messages.length,
  async () => {
    await nextTick()
    if (scroller.value) scroller.value.scrollTop = scroller.value.scrollHeight
  }
)

watch(
  () => store.activeId,
  async () => {
    await nextTick()
    if (scroller.value) scroller.value.scrollTop = scroller.value.scrollHeight
  }
)

function submit(): void {
  const text = input.value
  input.value = ''
  void store.send(text)
}

function onKeydown(e: KeyboardEvent): void {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    submit()
  }
}
</script>

<template>
  <div class="panel">
    <aside v-if="historyOpen" class="panel__history">
      <p v-if="store.loadingConversations" class="muted">{{ tt('common.loading', '加载中...') }}</p>
      <p v-else-if="store.conversations.length === 0" class="muted">{{ tt('assistant.empty', '暂无会话') }}</p>
      <button
        v-for="c in store.conversations"
        :key="c.id"
        class="history-item"
        :class="{ 'is-active': c.id === store.activeId }"
        type="button"
        @click="store.selectConversation(c.id)"
      >
        <span class="history-item__title">{{ c.title }}</span>
        <span class="history-item__time">{{ c.lastMessageAt ? formatDate(c.lastMessageAt) : '' }}</span>
        <span
          class="history-item__del"
          role="button"
          :title="tt('assistant.delete', '删除')"
          @click.stop="store.removeConversation(c.id)"
        >
          <PhTrash :size="13" />
        </span>
      </button>
    </aside>

    <div v-if="prompts.length" class="panel__prompts">
      <button v-for="(p, i) in prompts" :key="i" class="prompt-chip" type="button" :disabled="store.sending" @click="store.send(p)">
        {{ p }}
      </button>
    </div>

    <div ref="scroller" class="panel__messages">
      <p v-if="store.messages.length === 0" class="panel__placeholder">
        {{ tt('assistant.greeting', '你好，我是智伴。有什么可以帮你？') }}
      </p>
      <AssistantMessage v-for="m in store.messages" :key="m.id" :message="m" />
    </div>

    <p v-if="store.error" class="panel__error">{{ store.error }}</p>

    <div class="panel__input">
      <textarea
        v-model="input"
        class="panel__textarea"
        rows="2"
        :placeholder="tt('assistant.inputPlaceholder', '输入消息，Enter 发送 / Shift+Enter 换行')"
        :disabled="store.sending"
        @keydown="onKeydown"
      />
      <button
        v-if="store.sending"
        class="panel__send panel__send--stop"
        type="button"
        :title="tt('assistant.stop', '停止')"
        @click="store.stop()"
      >
        <PhStop :size="16" weight="fill" />
      </button>
      <button
        v-else
        class="panel__send"
        type="button"
        :disabled="!input.trim()"
        :title="tt('assistant.send', '发送')"
        @click="submit"
      >
        <PhPaperPlaneRight :size="16" weight="fill" />
      </button>
    </div>
  </div>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
}
.panel__history {
  max-height: 160px;
  overflow-y: auto;
  border-bottom: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  padding: var(--space-1) 0;
}
.history-item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-1) var(--space-3);
  border: none;
  background: transparent;
  color: var(--text-primary);
  cursor: pointer;
  text-align: left;
  font-size: var(--fs-small);
}
.history-item:hover,
.history-item.is-active {
  background: var(--bg-hover);
}
.history-item__title {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.history-item__time {
  color: var(--text-tertiary);
  font-size: var(--fs-caption);
}
.history-item__del {
  color: var(--text-tertiary);
  display: inline-flex;
}
.history-item__del:hover {
  color: var(--color-danger);
}
.panel__messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
}
.panel__placeholder {
  margin: auto;
  color: var(--text-tertiary);
  font-size: var(--fs-small);
  text-align: center;
}
.panel__prompts {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--border);
  max-height: 150px;
  overflow-y: auto;
}
.prompt-chip {
  text-align: start;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--color-primary);
  font-size: var(--fs-caption);
  padding: var(--space-1) var(--space-2);
  cursor: pointer;
}
.prompt-chip:hover {
  border-color: var(--color-primary);
  background: var(--color-primary-soft);
}
.prompt-chip:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.panel__guidance {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--border);
  background: var(--color-primary-soft);
  font-size: var(--fs-caption);
  color: var(--text-primary);
}
.panel__guidance-text {
  flex: 1;
}
.panel__guidance-ask {
  border: 1px solid var(--color-primary);
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--color-primary);
  font-size: var(--fs-caption);
  padding: 0 var(--space-1);
  cursor: pointer;
  white-space: nowrap;
}
.panel__guidance-close {
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
  font-size: 14px;
  line-height: 1;
}
.panel__error {
  margin: 0;
  padding: 0 var(--space-3) var(--space-1);
  color: var(--color-danger);
  font-size: var(--fs-caption);
}
.panel__input {
  display: flex;
  align-items: flex-end;
  gap: var(--space-1);
  padding: var(--space-2);
  border-top: 1px solid var(--border);
}
.panel__textarea {
  flex: 1;
  resize: none;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  padding: var(--space-1) var(--space-2);
  font-size: var(--fs-small);
  font-family: inherit;
}
.panel__send {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border: none;
  border-radius: var(--radius-md);
  background: var(--color-primary);
  color: var(--color-text-inverse);
  cursor: pointer;
}
.panel__send--stop {
  background: var(--color-danger);
}
.panel__send:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.muted {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
  padding: var(--space-1) var(--space-3);
}
</style>
