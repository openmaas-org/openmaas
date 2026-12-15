<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 一次性 API Key 展示弹窗：只显示一次，确认已保存后才允许关闭。 */
import { ref, watch } from 'vue'
import { CopyButton, Modal } from '@/components/common'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  visible: boolean
  apiKey: string
  endpointName?: string
}>()

const emit = defineEmits<{ (e: 'close'): void }>()

const acknowledged = ref(false)

watch(
  () => props.visible,
  (open) => {
    if (open) acknowledged.value = false
  }
)
</script>

<template>
  <Modal
    :visible="visible"
    :title="tt('inference.apiKeyCreatedTitle', 'API Key 已创建')"
    size="md"
    :closable="false"
  >
    <p class="hint">{{ tt('inference.apiKeyCreatedHint', '请立即保存。关闭后将无法再次查看完整 Key。') }}</p>
    <p v-if="endpointName" class="endpoint">{{ endpointName }}</p>
    <div class="key-row">
      <code class="key">{{ apiKey }}</code>
      <CopyButton :text="apiKey" :title="tt('inference.apiKeyCopy', '复制 Key')" />
    </div>
    <p class="warning">{{ tt('inference.apiKeyOnceWarning', '仅显示一次') }}</p>

    <template #footer>
      <label class="ack">
        <input v-model="acknowledged" type="checkbox" />
        <span>{{ tt('inference.apiKeySaved', '我已保存') }}</span>
      </label>
      <button class="btn btn--primary" type="button" :disabled="!acknowledged" @click="emit('close')">
        {{ tt('common.confirm', '确定') }}
      </button>
    </template>
  </Modal>
</template>

<style scoped>
.hint {
  margin: 0 0 var(--space-2);
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.6;
}
.endpoint {
  margin: 0 0 var(--space-2);
  color: var(--text-secondary);
  font-size: 12px;
}
.key-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-subtle);
}
.key {
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
  font-family: var(--font-mono);
  font-size: 13px;
  color: var(--text-primary);
}
.warning {
  margin: var(--space-2) 0 0;
  color: var(--warning);
  font-size: 12px;
}
.ack {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  margin-right: auto;
  color: var(--text-secondary);
  font-size: 13px;
  cursor: pointer;
}
</style>
