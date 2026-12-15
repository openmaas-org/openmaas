<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 推理聊天全局宿主：路由 query.chat 驱动 FloatingPanel，关闭/最小化不丢会话。 */
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhChatCircleDots } from '@phosphor-icons/vue'
import { FloatingPanel } from '@/components/common'
import { tt } from '@/utils/i18nText'
import InferenceChatView from './InferenceChatView.vue'

const route = useRoute()
const router = useRouter()
const minimized = ref(false)

/** 当前聊天端点。 */
const chatId = computed(() => (typeof route.query.chat === 'string' ? route.query.chat : ''))
const visible = computed(() => !!chatId.value)

watch(chatId, (value) => {
  if (value) minimized.value = false
})

/** 切换端点时保持列表作为背景，避免详情页停留在旧端点。 */
function changeEndpoint(id: string): void {
  void router.replace({ path: '/inference', query: { chat: id } })
}

/** 关闭只移除 query，不跳离当前背景页。 */
function close(): void {
  const query = { ...route.query }
  delete query.chat
  void router.replace({ query })
}
</script>

<template>
  <FloatingPanel
    :visible="visible"
    :minimized="minimized"
    :title="tt('inference.chatTitle', '推理对话')"
    :width="760"
    :height="640"
    storage-key="inference-chat"
    @close="close"
    @minimize="minimized = true"
  >
    <InferenceChatView
      v-if="visible"
      console
      :endpoint-id="chatId"
      @change-endpoint="changeEndpoint"
      @close="close"
    />
  </FloatingPanel>

  <button
    v-if="visible && minimized"
    class="chat-pill"
    type="button"
    @click="minimized = false"
  >
    <PhChatCircleDots :size="18" />
    <span>{{ tt('inference.chatTitle', '推理对话') }}</span>
    <span class="chat-pill__hint">{{ chatId }}</span>
  </button>
</template>

<style scoped>
.chat-pill {
  position: fixed;
  right: var(--space-5);
  bottom: var(--space-5);
  z-index: 1201;
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  padding: 10px 14px;
  border: 1px solid var(--border);
  border-radius: 999px;
  background: var(--bg-surface);
  color: var(--text-primary);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.2);
  cursor: pointer;
}
.chat-pill:hover {
  border-color: var(--color-primary);
  color: var(--color-primary);
}
.chat-pill__hint {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
  font-family: var(--font-mono);
}
</style>
